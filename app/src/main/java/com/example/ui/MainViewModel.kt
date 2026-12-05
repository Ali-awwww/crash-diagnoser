package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.CrashDatabase
import com.example.data.CrashEntity
import com.example.data.CrashExport
import com.example.data.CrashExportEntry
import com.example.data.DeviceInfo
import com.example.data.PreferencesManager
import com.example.data.UpdateChecker
import com.example.engine.DiagnosisEngine
import com.example.service.MonitorService
import com.example.service.MonitorStoppedTracker
import com.example.service.ScanStatusTracker
import com.example.service.ShizukuManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = CrashDatabase.getDatabase(application).crashDao()

    val allCrashes = dao.getAllCrashes()

    private val _isMonitoring = MutableStateFlow(false)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()

    private val _shizukuReady = MutableStateFlow(false)
    val shizukuReady: StateFlow<Boolean> = _shizukuReady.asStateFlow()

    private val _updateInfo = MutableStateFlow<UpdateChecker.UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateChecker.UpdateInfo?> = _updateInfo.asStateFlow()

    private val _manualCheckResult = MutableStateFlow<String?>(null)
    val manualCheckResult: StateFlow<String?> = _manualCheckResult.asStateFlow()

    // O1 (v1.0.7): a monotonically increasing sequence number bumped on
    // every manual-check result. SettingsScreen keys its LaunchedEffect
    // on this, not on the message text, so two fast taps with the same
    // outcome show two Toasts instead of StateFlow conflating the equal
    // values into one emission.
    private val _manualCheckSeq = MutableStateFlow(0L)
    val manualCheckSeq: StateFlow<Long> = _manualCheckSeq.asStateFlow()

    // 307 (v1.0.8): true while a MANUAL update check is in flight.
    // SettingsScreen disables its button and shows "جارٍ الفحص…"
    // while this is true, and checkManualUpdate() ignores taps while
    // a check is already running. The automatic check never touches
    // it — it runs at startup, before the user can see the button.
    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    // 355 (v1.0.9): the atomic guard for the manual check — see
    // ManualCheckGuard. The StateFlow above still drives the UI;
    // this decides, synchronously on the tap, whether the tap runs.
    private val manualCheckGuard = ManualCheckGuard()

    init {
        checkShizukuStatus()
        checkForUpdates(false)
    }

    fun checkShizukuStatus() {
        val ready = ShizukuManager.isShizukuReady()
        _shizukuReady.value = ready
    }

    fun startMonitoringForApp(context: Context, packageName: String) {
        if (_shizukuReady.value) {
            MonitorService.start(context, packageName)
            _isMonitoring.value = true
        }
    }

    fun stopMonitoring(context: Context) {
        MonitorService.stop(context)
        _isMonitoring.value = false
    }

    // 308 (v1.0.8): the scan now reports its outcome through
    // ScanStatusTracker (rendered under the button in AppLogsScreen).
    // 357 (v1.0.9): the count is rows whose detectedAt falls inside
    // the scan window (timestamp count, not list-size difference —
    // a deletion mid-scan no longer cancels a find). The service's
    // scan flush fires 1 s after the logcat read, and the read
    // itself takes a moment on a busy log, hence the ~4 s wait. A
    // second tap while a scan is running is ignored. Without
    // Shizuku the scan cannot run at all, so it reports Failed
    // immediately instead of silently doing nothing.
    // 436 (v1.0.10) — ADAPTIVE WAIT (the safe part): the 4 s wait
    // is still a fixed guess — there is NO scan-done signal in
    // the AIDL (see the note at the end of this function) — so a
    // slow first bind (pendingScan) or a busy 5-minute log can
    // still be flushing when the count runs, and "no crashes"
    // would be reported while the scan is still working. Now: if
    // the first count is 0, wait 2 s more and count AGAIN before
    // reporting — the service's 2-second sweep flushes anything
    // the parser still holds in that window, so a late batch gets
    // counted. A non-zero first count reports at once (no extra
    // wait when the scan already found something). The real fix —
    // a oneway onScanFinished in the AIDL, counted per scan token
    // — is parked: it touches both sides of the Shizuku binder
    // and cannot be verified without a device.
    fun scanLast5Mins(context: Context) {
        if (ScanStatusTracker.status.value is ScanStatusTracker.ScanStatus.Scanning) return
        viewModelScope.launch {
            if (!_shizukuReady.value) {
                ScanStatusTracker.reportFailed("تعذّر الفحص — Shizuku غير جاهز")
                return@launch
            }
            val scanStartedAt = System.currentTimeMillis()
            ScanStatusTracker.reportScanning()
            MonitorService.scanLast5Mins(context)
            delay(4000L)
            var found = ScanStatusTracker.countRecordedSince(
                allCrashes.first().map { it.detectedAt }, scanStartedAt
            )
            // 436: never report "no crashes" on a first count of 0
            // while the scan may still be flushing — recount once
            // after a further 2 s before concluding nothing.
            if (found == 0) {
                delay(2000L)
                found = ScanStatusTracker.countRecordedSince(
                    allCrashes.first().map { it.detectedAt }, scanStartedAt
                )
            }
            ScanStatusTracker.reportFinished(found)
        }
    }

    // 335 (v1.0.9): the service gave up reconnecting to Shizuku —
    // sync the flag with the real binding state instead of claiming
    // monitoring is still on. Called from MainActivity, which
    // bridges MonitorStoppedTracker (service side) to this ViewModel.
    fun markMonitoringStopped() {
        _isMonitoring.value = false
        MonitorStoppedTracker.reset()
    }

    fun clearAllCrashes() {
        viewModelScope.launch {
            dao.deleteAll()
        }
    }

    fun deleteCrash(id: Long) {
        viewModelScope.launch {
            dao.deleteById(id)
        }
    }

    private fun checkForUpdates(forceManual: Boolean) {
        viewModelScope.launch {
            // 307 (v1.0.8): the progress flag is set for manual checks
            // only, and cleared in `finally` so a failure cannot leave
            // the button disabled forever.
            if (forceManual) _isCheckingUpdate.value = true
            try {
            when (val result = UpdateChecker.checkForUpdate(getApplication(), forceManual)) {
                is UpdateChecker.UpdateCheckResult.UpdateAvailable -> {
                    // 340 (v1.0.9): "لا تذكّرني اليوم" is honoured
                    // for the AUTOMATIC check — if the user dismissed
                    // this version's banner today, no banner until
                    // tomorrow. A MANUAL check always shows the
                    // banner (the user explicitly asked) and still
                    // Toasts the result below.
                    val dismissedToday = !forceManual &&
                        UpdateChecker.isDismissedToday(
                            PreferencesManager.getUpdateDismissedDate(getApplication()),
                            LocalDate.now().toString()
                        )
                    if (!dismissedToday) {
                        _updateInfo.value = result.info
                    }
                    if (forceManual) {
                        postManualCheckResult("يوجد تحديث جديد: v${result.info.version}")
                    }
                }
                UpdateChecker.UpdateCheckResult.UpToDate -> {
                    _updateInfo.value = null
                    if (forceManual) {
                        postManualCheckResult("أنت على أحدث إصدار (v${BuildConfig.VERSION_NAME})")
                    }
                }
                UpdateChecker.UpdateCheckResult.Failed -> {
                    _updateInfo.value = null
                    if (forceManual) {
                        postManualCheckResult("تعذّر فحص التحديثات — تحقق من الشبكة وحاول مجدداً")
                    }
                }
                UpdateChecker.UpdateCheckResult.AlreadyCheckedToday -> {
                    // Automatic check only (forceManual never returns this):
                    // no banner, no message — exactly the old null behaviour.
                    _updateInfo.value = null
                }
            }
            } finally {
                // 355 (v1.0.9): release the atomic guard with the
                // progress flag, so a failure can never leave the
                // button dead — the next tap acquires it again.
                if (forceManual) {
                    _isCheckingUpdate.value = false
                    manualCheckGuard.release()
                }
            }
        }
    }

    fun checkManualUpdate() {
        // 307 (v1.0.8) + 355 (v1.0.9): ignore taps while a manual
        // check is already running. The old guard read the
        // StateFlow flag, which the launched coroutine set a frame
        // later — two taps in the same frame both read false and
        // both started a network check. The atomic compare-and-set
        // decides synchronously on the tap itself: exactly one tap
        // wins, the loser returns before any coroutine is launched.
        if (!manualCheckGuard.tryAcquire()) return
        checkForUpdates(true)
    }

    // P4 (v1.0.8): export all recorded crashes + device info as a
    // ZIP and share it. The ZIP is built on IO (CrashExport is pure),
    // written to the app's cache dir, and shared through a
    // FileProvider with a one-shot read grant — no new permission,
    // no file left in shared storage (cache files are the app's own
    // and the OS may reclaim them). Failures Toast instead of
    // crashing: a failed export must never lose the crash list.
    fun exportCrashesAsZip(context: Context, crashes: List<CrashEntity>) {
        viewModelScope.launch {
            try {
                val deviceInfo = DeviceInfo(
                    manufacturer = Build.MANUFACTURER ?: "unknown",
                    model = Build.MODEL ?: "unknown",
                    brand = Build.BRAND ?: "unknown",
                    androidRelease = Build.VERSION.RELEASE ?: "unknown",
                    sdkInt = Build.VERSION.SDK_INT,
                    appVersion = BuildConfig.VERSION_NAME,
                    appBuild = BuildConfig.VERSION_CODE
                )
                val entries = crashes.map { crash ->
                    CrashExportEntry(
                        packageName = crash.packageName,
                        appLabel = crash.appLabel,
                        detectedAt = crash.detectedAt,
                        signal = crash.signal,
                        exceptionType = crash.exceptionType,
                        exceptionMessage = crash.exceptionMessage,
                        diagnosisReason = DiagnosisEngine.diagnose(
                            crash.exceptionType, crash.exceptionMessage, crash.signal
                        ).reasonAr,
                        repeatCount = crash.repeatCount,
                        rawLog = crash.rawLog
                    )
                }
                val zipBytes = withContext(Dispatchers.IO) {
                    // 381 (v1.0.10): the redaction toggle governs
                    // every exit (435) — the ZIP is built redacted
                    // by default; the toggle lives in Settings.
                    CrashExport.buildExportZip(
                        entries, deviceInfo,
                        PreferencesManager.isExportRedactionEnabled(context)
                    )
                }
                val file = withContext(Dispatchers.IO) {
                    val newFile = File(context.cacheDir, "crash-diagnoser-export-${System.currentTimeMillis()}.zip").apply {
                        writeBytes(zipBytes)
                    }
                    // 446 (v1.0.10): old exports never deleted —
                    // prune everything but the 3 newest (the file
                    // just written is the newest, so the file being
                    // shared is never the one deleted).
                    CrashExport.pruneOldExports(context.cacheDir)
                    newFile
                }
                val uri = FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", file
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "سجل أعطال مشخّص الكراش")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "تصدير سجل الأعطال"))
            } catch (e: Exception) {
                Toast.makeText(context, "تعذّر إنشاء ملف التصدير", Toast.LENGTH_LONG).show()
            }
        }
    }

    // Sets the manual-check message and bumps the sequence so the UI
    // shows a Toast for this result even if the text equals the
    // previous one (O1). Only called from the forceManual branches
    // above, so the automatic check never touches the sequence.
    private fun postManualCheckResult(text: String) {
        _manualCheckResult.value = text
        _manualCheckSeq.value += 1
    }

    fun clearManualCheckResult() {
        _manualCheckResult.value = null
    }

    // 340 (v1.0.9): "لا تذكّرني اليوم" now means it — the
    // dismissal date is stored, and the automatic check suppresses
    // the banner until tomorrow (see checkForUpdates). The context
    // parameter stays for the call site; the date comes from the
    // device clock, not from the caller.
    fun dismissUpdateToday(context: Context) {
        PreferencesManager.setUpdateDismissedDate(
            context, LocalDate.now().toString()
        )
        _updateInfo.value = null
    }
}

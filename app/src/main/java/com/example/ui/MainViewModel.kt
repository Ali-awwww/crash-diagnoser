package com.example.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.CrashDatabase
import com.example.data.CrashEntity
import com.example.data.PreferencesManager
import com.example.data.UpdateChecker
import com.example.service.MonitorService
import com.example.service.ShizukuManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = CrashDatabase.getDatabase(application).crashDao()

    val allCrashes = dao.getAllCrashes()
    val latestCrash = dao.getLatestCrash()

    private val _isMonitoring = MutableStateFlow(false)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()

    private val _shizukuReady = MutableStateFlow(false)
    val shizukuReady: StateFlow<Boolean> = _shizukuReady.asStateFlow()

    private val _shizukuUid = MutableStateFlow(-1)
    val shizukuUid: StateFlow<Int> = _shizukuUid.asStateFlow()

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

    init {
        checkShizukuStatus()
        checkForUpdates(false)
    }

    fun checkShizukuStatus() {
        val ready = ShizukuManager.isShizukuReady()
        _shizukuReady.value = ready
        _shizukuUid.value = ShizukuManager.getUid()
    }

    fun startMonitoring(context: Context) {
        if (_shizukuReady.value) {
            MonitorService.start(context, null)
            _isMonitoring.value = true
        }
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

    fun scanLast5Mins(context: Context) {
        MonitorService.scanLast5Mins(context)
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
            when (val result = UpdateChecker.checkForUpdate(getApplication(), forceManual)) {
                is UpdateChecker.UpdateCheckResult.UpdateAvailable -> {
                    _updateInfo.value = result.info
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
        }
    }

    fun checkManualUpdate() {
        checkForUpdates(true)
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

    fun dismissUpdateToday(context: Context) {
        _updateInfo.value = null
    }
}

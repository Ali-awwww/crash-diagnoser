package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.data.CrashDatabase
import com.example.data.CrashEntity
import com.example.engine.DiagnosisEngine
import com.example.engine.LogcatParser
import com.example.service.ILogcatService
import com.example.service.ILogLinesCallback
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import rikka.shizuku.Shizuku

class MonitorService : Service() {
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    // 444 (v1.0.10): the parser's block timeout runs on the
    // MONOTONIC clock (elapsedRealtime) — a wall-clock jump can no
    // longer freeze a block forever or flush it early.
    private val parser = LogcatParser(nowMs = { android.os.SystemClock.elapsedRealtime() })
    // Serializes every access to the shared LogcatParser (D3): batches from
    // onLines, the scan flush and the onDestroy flush all go through this
    // one mutex, so two batches can never interleave lines inside feedLine
    // and corrupt its block state. The lock is held only while feeding /
    // flushing the parser — never across handleParsedCrash (DB + notify) —
    // so a slow write cannot stall the next batch, and onDestroy's
    // runBlocking flush cannot deadlock against a batch held in DB work.
    private val parserMutex = Mutex()
    // Serializes every DB write for parsed crashes (N4, v1.0.7):
    // handleParsedCrash runs outside parserMutex, so two batches could
    // otherwise interleave their writes and swap detectedAt order — and
    // two identical crashes could both miss each other in
    // findRecentByPackageAndType and insert duplicate rows instead of
    // one row with repeatCount 2. With this mutex the dedup check, the insert
    // (or increment) and the notification are one atomic unit, and
    // detectedAt is stamped inside the lock so list order follows
    // write order. Never held while parserMutex is held (and vice
    // versa — handleParsedCrash is only ever called after the parser
    // lock is released), so no lock-ordering cycle is possible.
    private val crashWriteMutex = Mutex()
    private var logcatService: ILogcatService? = null
    private var isBound = false
    private var retryCount = 0
    private val maxRetries = 3
    private var targetPackage: String? = null
    private var pendingScan = false
    // 352 (v1.0.9): the periodic timeout sweep (D4/P3) — see onCreate.
    private var timeoutCheckJob: Job? = null

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        Log.d(TAG, "Shizuku binder received")
        if (!isBound) {
            bindShizukuService()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        Log.w(TAG, "Shizuku binder dead")
        handleShizukuDisconnect()
    }

    private val callback = object : ILogLinesCallback.Stub() {
        override fun onLines(lines: List<String>) {
            LogActivityTracker.recordLogReceived()
            serviceScope.launch {
                // Parse the whole batch under the mutex, collect any
                // completed crashes, then handle them after releasing it.
                val parsedCrashes = parserMutex.withLock {
                    val found = mutableListOf<com.example.engine.ParsedCrash>()
                    for (line in lines) {
                        parser.feedLine(line)?.let { found.add(it) }
                    }
                    parser.checkTimeout()?.let { found.add(it) }
                    // F1 (v1.0.8): feedLine() returns at most one crash
                    // per call, so the queue can still hold a crash
                    // that arrived behind a fresh result in this batch
                    // — drain it now, in order, instead of waiting
                    // for the next batch (on a quiet stream the next
                    // batch might never come). drainQueued() never
                    // flushes an open block, so a trace still
                    // arriving is not split.
                    found.addAll(parser.drainQueued())
                    found
                }
                for (parsed in parsedCrashes) {
                    if (matchesTarget(parsed)) {
                        handleParsedCrash(parsed)
                    }
                }
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            logcatService = ILogcatService.Stub.asInterface(binder)
            isBound = true
            retryCount = 0
            try {
                if (targetPackage != null) {
                    logcatService?.setTargetPackage(targetPackage)
                }
                logcatService?.registerCallback(callback)
                logcatService?.startStreaming()
                Log.d(TAG, "LogcatUserService connected for package: $targetPackage")
                if (pendingScan) {
                    pendingScan = false
                    scanLast5Mins()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error starting logcat stream", e)
                attemptReconnect()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            logcatService = null
            isBound = false
            Log.w(TAG, "LogcatUserService disconnected")
            attemptReconnect()
        }
    }

    private fun attemptReconnect() {
        if (retryCount < maxRetries) {
            retryCount++
            serviceScope.launch {
                delay(2000L * retryCount)
                if (ShizukuManager.isShizukuReady()) {
                    ShizukuManager.bindLogcatService(this@MonitorService, connection)
                }
            }
        } else {
            // 335 (v1.0.9): reconnects exhausted — stop, but not
            // silently. Before this the service stopped and
            // `_isMonitoring` stayed true, so the UI kept saying
            // "المراقبة تعمل" for a dead service. The notification
            // is the user-visible half; MonitorStoppedTracker is
            // the in-app half (the ViewModel clears its flag from
            // it). This fires ONLY on the reconnect loop giving up
            // — not on a binder death (that is P2 / item 350, which
            // needs a design decision + a device and stays forbidden).
            showMonitoringStoppedNotification()
            MonitorStoppedTracker.reportStopped()
            stopSelf()
        }
    }

    private fun handleShizukuDisconnect() {
        isBound = false
        logcatService = null
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        startForeground(1, createMonitorNotification())
        Shizuku.addBinderReceivedListener(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        // 352 (v1.0.9): a crash that is the LAST thing in the log
        // used to sit unflushed in the parser forever on a quiet
        // stream — checkTimeout() only ran when a batch arrived
        // (D4), and drainQueued() only ran at the end of a batch
        // (F1). This 2-second sweep flushes a timed-out open block
        // (and anything queued behind it) even with no lines
        // arriving at all. It runs under parserMutex like every
        // other parser access, applies the target filter like the
        // live path, and is cancelled at the start of onDestroy so
        // it cannot deliver after the destroy flush.
        timeoutCheckJob = serviceScope.launch {
            while (isActive) {
                delay(2000L)
                val found = parserMutex.withLock {
                    val out = mutableListOf<com.example.engine.ParsedCrash>()
                    parser.checkTimeout()?.let { out.add(it) }
                    out.addAll(parser.drainQueued())
                    out
                }
                for (parsed in found) {
                    if (matchesTarget(parsed)) {
                        handleParsedCrash(parsed)
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 336 (v1.0.9) + F4 (v1.0.10): a target change resets the
        // parser — a half-open block for the old app must not absorb
        // the new app's lines, and a death queued for the old app
        // must not be delivered as the new target's.
        //
        // F4 FIX — the reset is now SYNCHRONOUS under the lock, in
        // this call, BEFORE anything below retargets the remote
        // service. v1.0.9 queued the reset as a coroutine behind
        // the mutex while `setTargetPackage` (local assignment AND
        // the remote call below) proceeded immediately — so a
        // new-target line arriving in the window was absorbed into
        // the old block and discarded by the late reset, and the
        // remote service was already filtering for the new target
        // while the parser still held the old block. tryLock first:
        // in the common case (no batch in flight) the reset is
        // synchronous on this call; if a batch holds the mutex,
        // runBlocking waits for it (the lock is held only for
        // parsing, never for DB work — bounded, milliseconds —
        // and onDestroy already runBlockings on this lock, so the
        // pattern is established). Ordering guarantee: the reset
        // completes before setTargetPackage below runs, so no
        // ordering now depends on coroutine scheduling or on
        // Mutex FIFO fairness (the fairness assumption is
        // documented here only as the reason the queued path used
        // to be *usually* right, not as something relied on).
        // A start with the SAME target (e.g. the scan intent,
        // which carries no target extra) does not reset — nothing
        // changed.
        val newTarget = intent?.getStringExtra("target_package")
        if (newTarget != null && newTarget != targetPackage) {
            targetPackage = newTarget
            if (parserMutex.tryLock()) {
                try {
                    parser.reset()
                } finally {
                    parserMutex.unlock()
                }
            } else {
                runBlocking { parserMutex.withLock { parser.reset() } }
            }
        } else if (newTarget != null) {
            targetPackage = newTarget
        }
        if (logcatService != null) {
            try {
                logcatService?.setTargetPackage(targetPackage)
            } catch (e: Exception) {
                Log.e(TAG, "Error setting target package", e)
            }
        } else {
            if (!ShizukuManager.peekLogcatService(this, connection)) {
                bindShizukuService()
            }
        }

        if (intent?.action == "ACTION_SCAN_LAST_5_MINS") {
            if (logcatService != null) {
                scanLast5Mins()
            } else {
                pendingScan = true
            }
        }
        return START_STICKY
    }

    private fun bindShizukuService() {
        if (ShizukuManager.isShizukuReady()) {
            ShizukuManager.bindLogcatService(this, connection)
        } else {
            attemptReconnect()
        }
    }

    private suspend fun handleParsedCrash(parsed: com.example.engine.ParsedCrash) {
        // 439 (v1.0.10): attribute an unknown-package row to the
        // current target in per-app mode — the remote filter only
        // passes the target's lines there, so the row IS the
        // target's crash (its "Process:" line was simply missed).
        // In global mode (no target) the row stays unknown, and
        // the signature hash (CrashSignature) keeps apps apart.
        val effectivePackage =
            if (com.example.data.CrashSignature.isUnknownPackage(parsed.packageName) &&
                !targetPackage.isNullOrEmpty()
            ) targetPackage!! else parsed.packageName
        val effective = if (effectivePackage == parsed.packageName) parsed
        else parsed.copy(packageName = effectivePackage)
        // 449(a) (v1.0.10): resolve the label BEFORE the write
        // mutex — a PackageManager IPC must not serialize every
        // crash write behind it. getAppLabel caches (below), so a
        // repeat costs no IPC at all.
        val appLabel = getAppLabel(effectivePackage)
        // N4: the whole write (dedup check + insert/increment +
        // notification) runs under the write mutex — see the field
        // comment. Mutex fairness queues concurrent batches in arrival
        // order: a batch cannot start parsing its successor until the
        // earlier batch released parserMutex, and the earlier batch
        // reaches this lock first.
        crashWriteMutex.withLock {
            handleParsedCrashLocked(effective, appLabel)
        }
    }

    // The target-package filter, in one place (v1.0.8): the live
    // callback, the scan flush and the onDestroy flush all use this
    // exact rule — a crash is recorded only when no target is set
    // (global mode) or its package equals the target exactly.
    // 439 (v1.0.10): an unknown-package row ALSO passes in per-app
    // mode — it arrived through the target filter (the remote side
    // only passes the target's lines there), so dropping it would
    // silently lose a real crash for a missing "Process:" line.
    // Its stored package is attributed to the target in
    // handleParsedCrash; the filter's job here is only to decide
    // whether the row belongs to this run at all.
    // D21 DECISION (v1.0.8, recorded in BUILD-1.0.8.md): the
    // onDestroy flush now applies this filter too — before, a
    // foreign-package crash found at shutdown was recorded even in
    // per-app mode, contradicting the live path. A foreign crash
    // found at destroy is DROPPED, exactly as on the live path: in
    // per-app mode the contract is "only this app's crashes", and the
    // shutdown path must not violate it. (The parser's own package
    // matching is exact everywhere already; the filter's substring
    // match was item 311, fixed in LogcatLineFilter.)
    private fun matchesTarget(parsed: com.example.engine.ParsedCrash): Boolean {
        return targetPackage == null || targetPackage!!.isEmpty() || parsed.packageName == targetPackage ||
            com.example.data.CrashSignature.isUnknownPackage(parsed.packageName)
    }

    private suspend fun handleParsedCrashLocked(
        parsed: com.example.engine.ParsedCrash,
        appLabel: String
    ) {
        val dao = CrashDatabase.getDatabase(applicationContext).crashDao()
        val now = System.currentTimeMillis()
        // 303 (v1.0.8) as refined by 339 (v1.0.9): the dedup window
        // is 24 hours now — see CrashDedup. A re-scan replays the
        // last 5 minutes of logcat, so a re-read crash (identical
        // signature) is recognised as the same row. The lookup
        // returns EVERY recent same-type row; the repeat is the one
        // whose signature (package + type + first two `at ` frames)
        // matches. A same-type row with a different signature is a
        // different crash and opens its own row.
        val recentWindow = com.example.data.CrashDedup.windowStart(now)
        val signature = com.example.data.CrashSignature.signature(
            parsed.packageName, parsed.exceptionType, parsed.rawLog
        )
        // 382 + 390 (v1.0.10): record the occurrence (insert AND
        // repeat — a repeat IS an occurrence) for the day / 7-day
        // counters, the "جديد" badge and the storm warning.
        com.example.data.PreferencesManager.recordCrashOccurrence(
            applicationContext, signature, com.example.BuildConfig.VERSION_CODE, now
        )
        val candidates = dao.findRecentByPackageAndType(
            parsed.packageName, parsed.exceptionType, recentWindow
        )
        val existing = candidates.firstOrNull {
            com.example.data.CrashSignature.signature(
                it.packageName, it.exceptionType, it.rawLog
            ) == signature
        }
        val diagnosis = DiagnosisEngine.diagnose(parsed.exceptionType, parsed.exceptionMessage, parsed.signal)
        // 383 (v1.0.10): the stored rawLog carries the pre-crash
        // context as a trailing section (the signature stops at
        // its marker, so grouping is unaffected).
        val storedRawLog = com.example.data.CrashMarkdown.withPreCrashLines(parsed.rawLog, parsed.preCrashLines)

        if (existing != null) {
            // 304 (v1.0.8): a repeat IS notified — the setting
            // promises "notify on every crash" (see CrashDedup for
            // the decision). The new count is existing + 1; the
            // notification re-uses the row's id, updating the one
            // notification in place instead of stacking.
            val newCount = com.example.data.CrashDedup.newRepeatCount(existing.repeatCount)
            // 338 (v1.0.9): the repeat keeps the LONGER rawLog —
            // the original evidence is never replaced by a shorter
            // re-read (see CrashDedup.keepRawLog).
            val keptRawLog = com.example.data.CrashDedup.keepRawLog(existing.rawLog, storedRawLog)
            dao.incrementRepeat(existing.id, now, keptRawLog)
            // v1.0.10 (`notified` wiring): mark the row notified
            // only when the notification was actually posted.
            if (showRepeatCrashNotification(appLabel, diagnosis.reasonAr, newCount, existing.id)) {
                dao.markNotified(existing.id)
            }
        } else {
            val entity = CrashEntity(
                packageName = parsed.packageName,
                appLabel = appLabel,
                detectedAt = now,
                signal = parsed.signal,
                exceptionType = parsed.exceptionType,
                exceptionMessage = parsed.exceptionMessage,
                diagnosisKey = diagnosis.key,
                confidence = diagnosis.confidence,
                repeatCount = 1,
                rawLog = storedRawLog,
                notified = false
            )
            val insertedId = dao.insertCrash(entity)
            dao.trimOldCrashes()
            if (showCrashNotification(appLabel, diagnosis.reasonAr, insertedId)) {
                dao.markNotified(insertedId)
            }
        }
    }

    // 449(a) (v1.0.10): app labels are cached (ConcurrentHashMap —
    // handleParsedCrash runs on several IO coroutines at once).
    // A label never changes for a package, so the cache needs no
    // eviction; the fallback is the package name itself.
    private val appLabelCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun getAppLabel(packageName: String): String {
        return appLabelCache.getOrPut(packageName) {
            try {
                val pm = packageManager
                val ai = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationLabel(ai).toString()
            } catch (e: Exception) {
                packageName
            }
        }
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        val lowChannel = NotificationChannel(CHANNEL_MONITOR, "مراقبة السجل", NotificationManager.IMPORTANCE_LOW)
        val highChannel = NotificationChannel(CHANNEL_CRASH, "أعطال التطبيقات", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) }
        manager.createNotificationChannel(lowChannel)
        manager.createNotificationChannel(highChannel)
    }

    private fun createMonitorNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_MONITOR)
            .setContentTitle("المراقبة تعمل")
            .setContentText("نراقب أعطال التطبيقات")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    // 335 (v1.0.9): the "monitoring stopped" notification — posted
    // once, when reconnects are exhausted. High importance: the user
    // must notice that crash monitoring is off, not discover it
    // later. Tapping it opens the app so monitoring can be restarted.
    // Fixed id (not a crash row id) so a repeat stop updates this one
    // notification instead of stacking.
    private fun showMonitoringStoppedNotification() {
        val intent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL_CRASH)
            .setContentTitle("توقفت المراقبة")
            .setContentText("تعذّر إعادة الاتصال بـ Shizuku بعد 3 محاولات — افتح التطبيق وأعد تشغيل المراقبة")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "تعذّر إعادة الاتصال بـ Shizuku بعد 3 محاولات — افتح التطبيق وأعد تشغيل المراقبة"
                )
            )
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        val manager = getSystemService(NotificationManager::class.java)
        // 443 (v1.0.10): the stopped notification is posted with a
        // TAG ("monitor_stopped"), so its id lives in a separate
        // namespace from the untagged crash notifications (which
        // use crashId.toInt()). v1.0.9 used the bare fixed id 9001,
        // and row ids grow forever (trimming keeps 100 rows but
        // never resets the sequence) — after 9,001 recorded
        // crashes a crash notification would have overwritten this
        // one. With the tag, no crash id can collide with it, and
        // a repeat stop still updates the one notification.
        manager.notify("monitor_stopped", MONITOR_STOPPED_NOTIFICATION_ID, notification)
    }

    // v1.0.10 (`notified` wiring): both crash-notification
    // functions return whether the notification was actually
    // posted, so the caller can mark the row notified — false
    // when the user turned crash notifications off.
    private fun showCrashNotification(appLabel: String, reason: String, crashId: Long): Boolean {
        val prefs = com.example.data.PreferencesManager.isNotifyCrashEnabled(this)
        if (!prefs) return false
        val intent = Intent(this, MainActivity::class.java).apply {
            action = "ACTION_CRASH_DETAIL"
            putExtra("CRASH_ID", crashId)
        }
        val pi = PendingIntent.getActivity(this, crashId.toInt(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, CHANNEL_CRASH)
            .setContentTitle("تعطّل $appLabel")
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(crashId.toInt(), notification)
        return true
    }

    // 304 (v1.0.8): the repeat notification. Same notification id
    // as the original crash (the row id), so it updates the existing
    // notification in place — a crash loop updates one notification,
    // it never stacks one per repeat. Honors the same setting as a
    // first crash: with notifications off, repeats stay silent too.
    private fun showRepeatCrashNotification(appLabel: String, reason: String, repeatCount: Int, crashId: Long): Boolean {
        val prefs = com.example.data.PreferencesManager.isNotifyCrashEnabled(this)
        if (!prefs) return false
        val intent = Intent(this, MainActivity::class.java).apply {
            action = "ACTION_CRASH_DETAIL"
            putExtra("CRASH_ID", crashId)
        }
        val pi = PendingIntent.getActivity(this, crashId.toInt(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, CHANNEL_CRASH)
            .setContentTitle(com.example.data.CrashDedup.repeatTitle(appLabel))
            .setContentText(com.example.data.CrashDedup.repeatText(repeatCount, reason))
            .setStyle(NotificationCompat.BigTextStyle().bigText(com.example.data.CrashDedup.repeatText(repeatCount, reason)))
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(crashId.toInt(), notification)
        return true
    }

    private fun scanLast5Mins() {
        try {
            logcatService?.scanLast5Mins()
            serviceScope.launch {
                delay(1000L)
                // F1 (v1.0.8): drain EVERYTHING the parser holds, not
                // one flush() — the destroy/scan paths no longer
                // depend on the single-item assumption (see the
                // flushAll note in LogcatParser). The target filter
                // applies here as on the live path.
                val pending = parserMutex.withLock { parser.flushAll() }
                for (crash in pending) {
                    if (matchesTarget(crash)) {
                        handleParsedCrash(crash)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error invoking scanLast5Mins", e)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        // 352 (v1.0.9): stop the timeout sweep first — it must not
        // deliver a crash after the destroy flush below.
        // F3 (v1.0.10) — VERIFIED, no behavior change (parked
        // hardening, per the v1.0.10 triage): cancel() is async,
        // so a sweep cycle that already extracted crashes from the
        // parser CAN still deliver them after this cancel. That is
        // harmless by construction: extraction REMOVES crashes
        // from the parser (flushAll / drainQueued), so the destroy
        // flush below cannot re-issue them — no duplication — and
        // a crash recorded moments after stop is a real crash
        // worth recording. Awaiting the sweep (cancel + join)
        // would buy nothing except a main-thread block in
        // onDestroy, so it is documented here, not built.
        timeoutCheckJob?.cancel()
        timeoutCheckJob = null
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        // Flush under the same mutex: a batch being parsed concurrently
        // must finish first, so onDestroy cannot steal a half-fed block.
        // The lock is only held for the flush itself, never for the DB
        // write in handleParsedCrash (see the field comment).
        // F1 + D21 (v1.0.8): drain EVERYTHING queued (flushAll), and
        // apply the target-package filter like the live path — a
        // foreign-package crash found at destroy is dropped, not
        // recorded (see matchesTarget for the decision record).
        val pending = runBlocking { parserMutex.withLock { parser.flushAll() } }
        runBlocking {
            for (crash in pending) {
                if (matchesTarget(crash)) {
                    handleParsedCrash(crash)
                }
            }
        }
        try {
            if (isBound) {
                logcatService?.unregisterCallback(callback)
                logcatService?.stopStreaming()
                logcatService?.destroy()
                ShizukuManager.unbindLogcatService(this, connection)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error destroying monitor service", e)
        }
        serviceJob.cancel()
    }

    companion object {
        private const val TAG = "MonitorService"
        private const val CHANNEL_MONITOR = "monitor_channel"
        private const val CHANNEL_CRASH = "crash_channel"
        // 335 (v1.0.9): id for the monitoring-stopped notice. The
        // value itself (9001) no longer needs to dodge crash ids:
        // since v1.0.10 (443) the notice is posted with the
        // "monitor_stopped" TAG, a separate namespace from the
        // untagged crash notifications.
        private const val MONITOR_STOPPED_NOTIFICATION_ID = 9001

        fun start(context: Context, targetPackage: String? = null) {
            val intent = Intent(context, MonitorService::class.java).apply {
                if (targetPackage != null) putExtra("target_package", targetPackage)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, MonitorService::class.java)
            context.stopService(intent)
        }

        fun scanLast5Mins(context: Context) {
            val intent = Intent(context, MonitorService::class.java).apply {
                action = "ACTION_SCAN_LAST_5_MINS"
            }
            context.startService(intent)
        }
    }
}

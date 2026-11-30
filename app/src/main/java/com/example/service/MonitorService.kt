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
import rikka.shizuku.Shizuku

class MonitorService : Service() {
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private val parser = LogcatParser()
    private var logcatService: ILogcatService? = null
    private var isBound = false
    private var retryCount = 0
    private val maxRetries = 3
    private var targetPackage: String? = null
    private var pendingScan = false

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
                for (line in lines) {
                    val parsed = parser.feedLine(line)
                    if (parsed != null) {
                        if (targetPackage == null || targetPackage!!.isEmpty() || parsed.packageName == targetPackage) {
                            handleParsedCrash(parsed)
                        }
                    }
                }
                val timedOut = parser.checkTimeout()
                if (timedOut != null) {
                    if (targetPackage == null || targetPackage!!.isEmpty() || timedOut.packageName == targetPackage) {
                        handleParsedCrash(timedOut)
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
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra("target_package")?.let { targetPackage = it }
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
        val dao = CrashDatabase.getDatabase(applicationContext).crashDao()
        val now = System.currentTimeMillis()
        val recentWindow = now - 10000

        val existing = dao.findRecentSimilar(parsed.packageName, parsed.exceptionType, recentWindow)
        val diagnosis = DiagnosisEngine.diagnose(parsed.exceptionType, parsed.exceptionMessage, parsed.signal)
        val appLabel = getAppLabel(parsed.packageName)

        if (existing != null) {
            dao.incrementRepeat(existing.id, now, parsed.rawLog)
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
                rawLog = parsed.rawLog,
                notified = false
            )
            val insertedId = dao.insertCrash(entity)
            dao.trimOldCrashes()
            showCrashNotification(appLabel, diagnosis.reasonAr, insertedId)
        }
    }

    private fun getAppLabel(packageName: String): String {
        return try {
            val pm = packageManager
            val ai = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(ai).toString()
        } catch (e: Exception) {
            packageName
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

    private fun showCrashNotification(appLabel: String, reason: String, crashId: Long) {
        val prefs = com.example.data.PreferencesManager.isNotifyCrashEnabled(this)
        if (!prefs) return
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
    }

    private fun scanLast5Mins() {
        try {
            logcatService?.scanLast5Mins()
            serviceScope.launch {
                delay(1000L)
                val pending = parser.flush()
                if (pending != null) {
                    if (targetPackage == null || targetPackage!!.isEmpty() || pending.packageName == targetPackage) {
                        handleParsedCrash(pending)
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
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        val pending = parser.flush()
        if (pending != null) {
            runBlocking {
                handleParsedCrash(pending)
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

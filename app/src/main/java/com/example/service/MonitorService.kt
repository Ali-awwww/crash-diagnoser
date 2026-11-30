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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MonitorService : Service() {
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private val parser = LogcatParser()
    private var logcatService: ILogcatService? = null
    private var isBound = false

    private val callback = object : ILogLinesCallback.Stub() {
        override fun onLines(lines: List<String>) {
            serviceScope.launch {
                for (line in lines) {
                    val parsed = parser.feedLine(line)
                    if (parsed != null) {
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
            try {
                logcatService?.registerCallback(callback)
                logcatService?.startStreaming()
                Log.d(TAG, "LogcatUserService connected and streaming started")
            } catch (e: Exception) {
                Log.e(TAG, "Error starting logcat stream", e)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            logcatService = null
            isBound = false
            Log.w(TAG, "LogcatUserService disconnected")
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        startForeground(1, createMonitorNotification())
        bindShizukuService()
    }

    private fun bindShizukuService() {
        if (ShizukuManager.isShizukuReady()) {
            ShizukuManager.bindLogcatService(this, connection)
        } else {
            Log.w(TAG, "Shizuku not ready during bind")
        }
    }

    private suspend fun handleParsedCrash(parsed: com.example.engine.ParsedCrash) {
        val dao = CrashDatabase.getDatabase(applicationContext).crashDao()
        val now = System.currentTimeMillis()
        val recentWindow = now - 10000 // 10 seconds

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

        val lowChannel = NotificationChannel(
            CHANNEL_MONITOR,
            "مراقبة السجل",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "إشعار دائم أثناء عمل مراقب الأعطال"
        }

        val highChannel = NotificationChannel(
            CHANNEL_CRASH,
            "أعطال التطبيقات",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "تنبيهات فورية عند وقوع كراش في أي تطبيق"
            enableVibration(true)
        }

        manager.createNotificationChannel(lowChannel)
        manager.createNotificationChannel(highChannel)
    }

    private fun createMonitorNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)

        return NotificationCompat.Builder(this, CHANNEL_MONITOR)
            .setContentTitle("المراقبة تعمل")
            .setContentText("نراقب أعطال التطبيقات لحظة وقوعها")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    private fun showCrashNotification(appLabel: String, reason: String, crashId: Long) {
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "ACTION_SCAN_LAST_5_MINS") {
            scanLast5Mins()
        }
        return START_STICKY
    }

    private fun scanLast5Mins() {
        serviceScope.launch {
            try {
                val process = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "threadtime", "-t", "5m"))
                val reader = java.io.BufferedReader(java.io.InputStreamReader(process.inputStream))
                var line: String?
                val localParser = LogcatParser()
                while (reader.readLine().also { line = it } != null) {
                    val parsed = localParser.feedLine(line ?: "")
                    if (parsed != null) {
                        handleScannedCrash(parsed)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error scanning last 5 mins", e)
            }
        }
    }

    private suspend fun handleScannedCrash(parsed: com.example.engine.ParsedCrash) {
        val dao = CrashDatabase.getDatabase(applicationContext).crashDao()
        val now = System.currentTimeMillis()
        val sinceTime = now - 300000
        val existing = dao.findRecentSimilar(parsed.packageName, parsed.exceptionType, sinceTime)
        if (existing == null) {
            val diagnosis = DiagnosisEngine.diagnose(parsed.exceptionType, parsed.exceptionMessage, parsed.signal)
            val appLabel = getAppLabel(parsed.packageName)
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
                notified = true
            )
            dao.insertCrash(entity)
            dao.trimOldCrashes()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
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

        fun start(context: Context) {
            val intent = Intent(context, MonitorService::class.java)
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

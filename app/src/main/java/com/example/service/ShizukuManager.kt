package com.example.service

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.util.Log
import com.example.service.ILogcatService
import rikka.shizuku.Shizuku
import rikka.shizuku.Shizuku.UserServiceArgs

object ShizukuManager {
    private const val TAG = "ShizukuManager"

    // 309 (v1.0.8): the permission request code, named once instead
    // of a bare 1001 at the call site — MainActivity's result
    // listener matches on this same constant.
    const val PERMISSION_REQUEST_CODE = 1001

    fun isShizukuReady(): Boolean {
        return try {
            if (!Shizuku.pingBinder()) return false
            if (Shizuku.isPreV11()) return false
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) {
            false
        }
    }

    fun getUid(): Int {
        return try {
            if (Shizuku.pingBinder()) Shizuku.getUid() else -1
        } catch (e: Exception) {
            -1
        }
    }

    fun requestPermission(requestCode: Int) {
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                    Shizuku.requestPermission(requestCode)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error requesting Shizuku permission", e)
        }
    }

    fun peekLogcatService(context: Context, connection: ServiceConnection): Boolean {
        return try {
            val args = UserServiceArgs(ComponentName(context, LogcatUserService::class.java))
                .processNameSuffix("logcat_service")
            Shizuku.peekUserService(args, connection) != null
        } catch (e: Exception) {
            false
        }
    }

    fun bindLogcatService(context: Context, connection: ServiceConnection) {
        try {
            val args = UserServiceArgs(ComponentName(context, LogcatUserService::class.java))
                .daemon(true)
                .processNameSuffix("logcat_service")
                .version(1)
            Shizuku.bindUserService(args, connection)
        } catch (e: Exception) {
            Log.e(TAG, "Error binding Shizuku user service", e)
        }
    }

    fun unbindLogcatService(context: Context, connection: ServiceConnection) {
        try {
            val args = UserServiceArgs(ComponentName(context, LogcatUserService::class.java))
                .processNameSuffix("logcat_service")
            Shizuku.unbindUserService(args, connection, true)
        } catch (e: Exception) {
            Log.e(TAG, "Error unbinding Shizuku user service", e)
        }
    }
}

package com.example.data

import android.content.Context

object PreferencesManager {
    private const val PREFS_NAME = "app_settings"
    private const val KEY_NOTIFY_CRASH = "notify_crash"
    private const val KEY_LAST_CHECK_DATE = "last_check_date"
    // 340 (v1.0.9): the date (yyyy-MM-dd) the user last tapped
    // "لا تذكّرني اليوم" on the update banner.
    private const val KEY_UPDATE_DISMISSED_DATE = "update_dismissed_date"
    // 344 (v1.0.9): whether the notification permission has ever
    // been asked for (granted or denied — the question itself counts,
    // so a denial is not re-asked at every launch).
    private const val KEY_NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"

    fun isNotifyCrashEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_NOTIFY_CRASH, true)
    }

    fun setNotifyCrashEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_NOTIFY_CRASH, enabled).apply()
    }

    fun getLastCheckDate(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LAST_CHECK_DATE, "") ?: ""
    }

    fun setLastCheckDate(context: Context, date: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LAST_CHECK_DATE, date).apply()
    }

    fun getUpdateDismissedDate(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_UPDATE_DISMISSED_DATE, "") ?: ""
    }

    fun setUpdateDismissedDate(context: Context, date: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_UPDATE_DISMISSED_DATE, date).apply()
    }

    fun isNotificationPermissionAsked(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, false)
    }

    fun setNotificationPermissionAsked(context: Context, asked: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, asked).apply()
    }
}

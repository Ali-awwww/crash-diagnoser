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
    // 381 (v1.0.10): redact secrets from the export ZIP before it is
    // shared — default ON; the user can turn it off in Settings.
    private const val KEY_EXPORT_REDACTION_ENABLED = "export_redaction_enabled"
    // 382 + 390 (v1.0.10): per-signature occurrence records, as one
    // string in the CrashGroupStats format
    // ("signature|firstBuild|t1,t2,..." per line). Written by the
    // service on every crash event, read by the crash list for the
    // day / 7-day counters, the "جديد" badge and the storm warning.
    private const val KEY_CRASH_OCCURRENCES = "crash_occurrences"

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

    fun isExportRedactionEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_EXPORT_REDACTION_ENABLED, true)
    }

    fun setExportRedactionEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_EXPORT_REDACTION_ENABLED, enabled).apply()
    }

    fun getCrashOccurrences(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_CRASH_OCCURRENCES, "") ?: ""
    }

    // 382 + 390: record one occurrence of [signature] (build
    // [build], at [now]) — parse / record / serialize through the
    // pure CrashGroupStats, so the pruning rules live in one place.
    fun recordCrashOccurrence(context: Context, signature: String, build: Int, now: Long) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val updated = CrashGroupStats.record(
            CrashGroupStats.parse(getCrashOccurrences(context)), signature, build, now
        )
        prefs.edit().putString(KEY_CRASH_OCCURRENCES, CrashGroupStats.serialize(updated)).apply()
    }
}

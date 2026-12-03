package com.example.ui.screens

/**
 * Relative-time label («الآن» / «قبل N دقيقة/ساعة/يوم»).
 * Restored in v1.0.5: this package-level function used to live in the
 * deleted HomeScreen.kt, but AppLogsScreen.kt and CrashesScreen.kt
 * still call it.
 */
fun getRelativeTime(timestamp: Long): String {
    val diff = System.currentTimeMillis() - timestamp
    val mins = diff / 60000
    if (mins < 1) return "الآن"
    if (mins < 60) return "قبل $mins دقيقة"
    val hours = mins / 60
    if (hours < 24) return "قبل $hours ساعة"
    val days = hours / 24
    return "قبل $days يوم"
}

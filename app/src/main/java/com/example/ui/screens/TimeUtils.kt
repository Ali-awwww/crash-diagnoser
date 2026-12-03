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
    if (mins < 60) return "قبل ${arabicCount(mins, "دقيقة", "دقيقتان", "دقائق")}"
    val hours = mins / 60
    if (hours < 24) return "قبل ${arabicCount(hours, "ساعة", "ساعتان", "ساعات")}"
    val days = hours / 24
    return "قبل ${arabicCount(days, "يوم", "يومان", "أيام")}"
}

/**
 * Arabic count agreement: 1 → singular («1 دقيقة»), 2 → dual with no
 * numeral («دقيقتان»), 3–10 → plural («5 دقائق»), 11+ → singular
 * («15 دقيقة»).
 */
private fun arabicCount(n: Long, singular: String, dual: String, plural: String): String =
    when (n) {
        1L -> "1 $singular"
        2L -> dual
        in 3L..10L -> "$n $plural"
        else -> "$n $singular"
    }

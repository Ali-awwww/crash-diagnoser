package com.example.data

/**
 * Text search over the crash log (item 341, v1.0.9) — pure Kotlin
 * over strings, no Android, no Room, so it is unit-testable on the
 * plain JVM. [com.example.ui.screens.CrashesScreen] maps each
 * [com.example.data.CrashEntity] to a [CrashSearchItem] and filters
 * with [filter]; the mapping itself is trivial field copies.
 *
 * One query matches any of the visible fields — app label, package
 * name, exception type, exception message — case-insensitively
 * (Arabic has no case, so this only helps Latin package/type text).
 * 447 (v1.0.10): the raw log matches too — a class name that only
 * appears inside the stack trace, or a word that only appears in
 * the raw log, now finds its crash. A blank query returns the list
 * unchanged.
 */
data class CrashSearchItem(
    val packageName: String,
    val appLabel: String,
    val exceptionType: String,
    val exceptionMessage: String,
    // 447: the stored rawLog (with its pre-crash section, if any).
    // Default "" keeps older call sites compiling; the screen
    // always passes the real log.
    val rawLog: String = ""
)

object CrashSearch {
    fun filter(items: List<CrashSearchItem>, query: String): List<CrashSearchItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return items
        return items.filter { item ->
            item.packageName.lowercase().contains(q) ||
                item.appLabel.lowercase().contains(q) ||
                item.exceptionType.lowercase().contains(q) ||
                item.exceptionMessage.lowercase().contains(q) ||
                item.rawLog.lowercase().contains(q)
        }
    }
}

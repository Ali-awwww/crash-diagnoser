package com.example.data

/**
 * Text search over the crash log (item 341, v1.0.9) — pure Kotlin
 * over strings, no Android, no Room, so it is unit-testable on the
 * plain JVM. [com.example.ui.screens.CrashesScreen] maps each
 * [com.example.data.CrashEntity] to a [CrashSearchItem] and filters
 * with [filter]; the mapping itself is trivial field copies.
 *
 * One query matches any of the four visible fields — app label,
 * package name, exception type, exception message — case-insensitively
 * (Arabic has no case, so this only helps Latin package/type text).
 * A blank query returns the list unchanged.
 */
data class CrashSearchItem(
    val packageName: String,
    val appLabel: String,
    val exceptionType: String,
    val exceptionMessage: String
)

object CrashSearch {
    fun filter(items: List<CrashSearchItem>, query: String): List<CrashSearchItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return items
        return items.filter { item ->
            item.packageName.lowercase().contains(q) ||
                item.appLabel.lowercase().contains(q) ||
                item.exceptionType.lowercase().contains(q) ||
                item.exceptionMessage.lowercase().contains(q)
        }
    }
}

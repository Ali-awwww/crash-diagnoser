package com.example.ui

import com.example.engine.PackageNames

/**
 * Validation + suggestions for a manually typed package name (item
 * 306, v1.0.8) — pure Kotlin over strings, no Android, so it is
 * unit-testable on the plain JVM. [com.example.ui.screens.AppSelectionScreen]
 * applies it: a malformed name is refused with an error, a
 * well-formed but not-installed name is refused too (the installed
 * check itself lives in the screen, via PackageManager — this file
 * only judges shape and ranks suggestions).
 *
 * Format rule: the shared [PackageNames.isPackageLike] — two or more
 * dot-separated segments, each starting with a letter. Suggestions
 * rank prefix matches first ("com.exa…" → com.example.app), then
 * substring matches, alphabetically within each group, capped at 5
 * so the list stays a suggestion, not a second app list. Matching is
 * case-insensitive for typing comfort (package names are
 * case-sensitive, but a user typing "Com.Example" means the
 * lowercase package); the returned strings are the real installed
 * names, never the typed case.
 */
object PackageNameValidator {
    fun isValidFormat(packageName: String): Boolean =
        PackageNames.isPackageLike(packageName)

    fun suggestions(input: String, installed: List<String>, max: Int = 5): List<String> {
        val query = input.trim()
        if (query.isEmpty()) return emptyList()
        val lower = query.lowercase()
        val prefix = installed.filter { it.lowercase().startsWith(lower) }.sorted()
        val contains = installed.filter {
            !it.lowercase().startsWith(lower) && it.lowercase().contains(lower)
        }.sorted()
        return (prefix + contains).take(max)
    }
}

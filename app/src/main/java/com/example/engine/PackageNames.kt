package com.example.engine

/**
 * The shape of an Android package name, shared by the parser and the
 * UI so the rule is written once (v1.0.8):
 * - [LogcatParser] (item 305) accepts a native-crash process name as
 *   the package only when it is package-shaped;
 * - [com.example.ui.PackageNameValidator] (item 306) validates a
 *   manually typed package with the same rule.
 *
 * A package name is two or more dot-separated segments; every segment
 * starts with a letter and contains only letters, digits and
 * underscores. A single segment ("com") is not accepted: real app
 * packages always have at least one dot, and accepting a bare word
 * would let a process name such as "surfaceflinger" pass as a
 * package. Note the rule is about SHAPE only — whether the package
 * is installed is a separate check (PackageManager), not done here.
 */
object PackageNames {
    private val PACKAGE_REGEX =
        Regex("""[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+""")

    fun isPackageLike(name: String): Boolean = PACKAGE_REGEX.matches(name.trim())
}

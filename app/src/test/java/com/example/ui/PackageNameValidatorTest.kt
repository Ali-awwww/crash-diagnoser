package com.example.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [PackageNameValidator] (item 306) — the
 * shape rule is shared with the parser ([com.example.engine.PackageNames]),
 * so these tests pin it for the manual-entry path too.
 */
class PackageNameValidatorTest {

    @Test
    fun `ordinary packages are valid`() {
        assertTrue(PackageNameValidator.isValidFormat("com.example.app"))
        assertTrue(PackageNameValidator.isValidFormat("com.example.app.debug"))
        assertTrue(PackageNameValidator.isValidFormat("org.mozilla.firefox"))
        assertTrue(PackageNameValidator.isValidFormat("com.example.app2"))
    }

    @Test
    fun `leading and trailing spaces are trimmed`() {
        assertTrue(PackageNameValidator.isValidFormat("  com.example.app  "))
    }

    @Test
    fun `single segment is invalid`() {
        // A bare word is a process name, not a package — and it is
        // exactly what the native fallback (item 305) refuses too.
        assertFalse(PackageNameValidator.isValidFormat("com"))
        assertFalse(PackageNameValidator.isValidFormat("surfaceflinger"))
    }

    @Test
    fun `malformed names are invalid`() {
        assertFalse(PackageNameValidator.isValidFormat(""))
        assertFalse(PackageNameValidator.isValidFormat("   "))
        assertFalse(PackageNameValidator.isValidFormat("com..example"))
        assertFalse(PackageNameValidator.isValidFormat("com.example."))
        assertFalse(PackageNameValidator.isValidFormat(".com.example"))
        assertFalse(PackageNameValidator.isValidFormat("1com.example.app"))
        assertFalse(PackageNameValidator.isValidFormat("com.example.2app"))
        assertFalse(PackageNameValidator.isValidFormat("com.example-app"))
        assertFalse(PackageNameValidator.isValidFormat("com.exmaple.app!"))
    }

    @Test
    fun `suggestions rank prefix matches first`() {
        val installed = listOf(
            "com.other.app",
            "com.example.app",
            "com.example.app.debug",
            "org.example.tool"
        )
        // "com.exa" is a prefix of the two com.example packages only
        // ("org.example.tool" does not contain "com.exa").
        assertEquals(
            listOf("com.example.app", "com.example.app.debug"),
            PackageNameValidator.suggestions("com.exa", installed)
        )
        // "example" is a substring of three of them, none a prefix —
        // the contains group, alphabetically.
        assertEquals(
            listOf("com.example.app", "com.example.app.debug", "org.example.tool"),
            PackageNameValidator.suggestions("example", installed)
        )
    }

    @Test
    fun `suggestions are capped at five`() {
        val installed = (1..8).map { "com.example.app$it" }
        assertEquals(5, PackageNameValidator.suggestions("com.example", installed).size)
    }

    @Test
    fun `suggestions are empty for blank input`() {
        assertTrue(PackageNameValidator.suggestions("", listOf("com.example.app")).isEmpty())
        assertTrue(PackageNameValidator.suggestions("   ", listOf("com.example.app")).isEmpty())
    }

    @Test
    fun `suggestions match case-insensitively but return real names`() {
        val installed = listOf("com.example.app")
        assertEquals(
            listOf("com.example.app"),
            PackageNameValidator.suggestions("COM.EXAMPLE", installed)
        )
    }
}

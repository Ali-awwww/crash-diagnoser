package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [CrashMarkdown] (items 383 + 392,
 * v1.0.10) — the per-crash Markdown share, the pre-crash section
 * round-trip, and the filtered-list Markdown.
 */
class CrashMarkdownTest {

    private fun entry(rawLog: String = "FATAL EXCEPTION: main\njava.lang.RuntimeException: boom") =
        CrashExportEntry(
            packageName = "com.example.app",
            appLabel = "Example",
            detectedAt = 1_700_000_000_000L,
            signal = "FATAL_EXC",
            exceptionType = "java.lang.RuntimeException",
            exceptionMessage = "boom",
            diagnosisReason = "خلل داخل التطبيق",
            repeatCount = 1,
            rawLog = rawLog
        )

    @Test
    fun `buildMarkdown contains app time diagnosis trace`() {
        val md = CrashMarkdown.buildMarkdown(entry())
        assertTrue(md.contains("Example"))
        assertTrue(md.contains("com.example.app"))
        assertTrue(md.contains("خلل داخل التطبيق"))
        assertTrue(md.contains("java.lang.RuntimeException"))
        assertTrue(md.contains("```"))
        assertTrue(md.contains("FATAL EXCEPTION: main"))
    }

    @Test
    fun `buildMarkdown with pre-crash lines shows them after the marker`() {
        val withPre = CrashMarkdown.withPreCrashLines(
            entry().rawLog,
            listOf(
                "12-03 10:00:00.000  1234  1234 I App: before one",
                "12-03 10:00:01.000  1234  1234 I App: before two"
            )
        )
        val md = CrashMarkdown.buildMarkdown(entry(withPre))
        // The marker itself is storage-only: the Markdown renders
        // the pre-crash lines under their own heading instead.
        assertTrue(md.contains("## سطور قبل الكراش"))
        assertFalse(md.contains(CrashMarkdown.PRE_CRASH_MARKER))
        assertTrue(md.contains("before one"))
        assertTrue(md.contains("before two"))
        // The pre-crash lines live in their own section, after the
        // trace block — never before it.
        assertTrue(md.indexOf("## التتبع") < md.indexOf("## سطور قبل الكراش"))
    }

    @Test
    fun `buildMarkdown without pre-crash lines says so`() {
        val md = CrashMarkdown.buildMarkdown(entry())
        assertTrue(md.contains("لا توجد سطور محفوظة قبل الكراش."))
        assertFalse(md.contains(CrashMarkdown.PRE_CRASH_MARKER))
    }

    @Test
    fun `extractPreCrashLines round trips with withPreCrashLines`() {
        val lines = listOf("line one", "line two")
        val stored = CrashMarkdown.withPreCrashLines("TRACE", lines)
        assertEquals(lines, CrashMarkdown.extractPreCrashLines(stored))
        assertEquals("TRACE", CrashMarkdown.tracePart(stored))
    }

    @Test
    fun `extractPreCrashLines on a plain trace is empty`() {
        assertTrue(CrashMarkdown.extractPreCrashLines("TRACE").isEmpty())
        assertEquals("TRACE", CrashMarkdown.tracePart("TRACE"))
    }

    @Test
    fun `buildFilteredMarkdown lists every filtered entry`() {
        val md = CrashMarkdown.buildFilteredMarkdown(
            listOf(
                entry(),
                entry().copy(packageName = "com.bbb.app", appLabel = "BBB")
            )
        )
        assertTrue(md.contains("# سجل الكراشات المصفّى (2)"))
        assertTrue(md.contains("Example"))
        assertTrue(md.contains("BBB"))
    }

    @Test
    fun `buildFilteredMarkdown of an empty list says so`() {
        assertTrue(
            CrashMarkdown.buildFilteredMarkdown(emptyList())
                .contains("لا توجد كراشات مطابقة.")
        )
    }

    @Test
    fun `B1 filtered markdown through redactIfEnabled redacts a token`() {
        // The exact expression CrashesScreen.copyFiltered and
        // saveFiltered now use: the filtered Markdown run through
        // the shared toggle-gated entry point. The B1 probe proved
        // the OLD expression (buildFilteredMarkdown alone) leaks
        // the token straight to the clipboard / .md file; this
        // test pins the fixed expression.
        val secret = entry("GET https://api.example.com/?token=SECRET_TOKEN_123")
        val redacted = SecretRedactor.redactIfEnabled(
            CrashMarkdown.buildFilteredMarkdown(listOf(secret)), true
        )
        assertTrue(redacted.contains("token=<redacted-token>"))
        assertFalse(redacted.contains("SECRET_TOKEN_123"))
        // Toggle OFF shares raw, exactly as the user chose.
        val raw = SecretRedactor.redactIfEnabled(
            CrashMarkdown.buildFilteredMarkdown(listOf(secret)), false
        )
        assertTrue(raw.contains("token=SECRET_TOKEN_123"))
        assertFalse(raw.contains("<redacted-token>"))
    }
}

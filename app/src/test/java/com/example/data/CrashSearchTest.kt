package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [CrashSearch] (item 341) — one query matches
 * the app label, package, exception type or message, case-insensitively.
 */
class CrashSearchTest {

    private val items = listOf(
        CrashSearchItem("com.example.app", "واتساب", "java.lang.NullPointerException", "nothing here"),
        CrashSearchItem("com.other.tool", "أداة", "java.lang.IllegalStateException", "cannot open file"),
        CrashSearchItem("com.example.chat", "محادثة", "java.lang.RuntimeException", "boom")
    )

    @Test
    fun `blank query returns everything`() {
        assertEquals(items, CrashSearch.filter(items, ""))
        assertEquals(items, CrashSearch.filter(items, "   "))
    }

    @Test
    fun `query matches package and type`() {
        assertEquals(
            listOf(items[0], items[2]),
            CrashSearch.filter(items, "com.example")
        )
        assertEquals(
            listOf(items[1]),
            CrashSearch.filter(items, "IllegalState")
        )
    }

    @Test
    fun `query matches label and message`() {
        assertEquals(listOf(items[0]), CrashSearch.filter(items, "واتساب"))
        assertEquals(listOf(items[1]), CrashSearch.filter(items, "cannot open"))
        assertEquals(listOf(items[2]), CrashSearch.filter(items, "boom"))
    }

    @Test
    fun `matching is case-insensitive`() {
        assertEquals(listOf(items[0]), CrashSearch.filter(items, "NULLPOINTER"))
        assertEquals(listOf(items[0], items[2]), CrashSearch.filter(items, "COM.EXAMPLE"))
    }

    @Test
    fun `no match returns empty`() {
        assertTrue(CrashSearch.filter(items, "zzz-no-such-crash").isEmpty())
    }

    // ---- v1.0.10: 447 — search also covers the raw log ----

    @Test
    fun `447 query matches a class that only appears in the rawLog`() {
        val withLog = listOf(
            CrashSearchItem(
                "com.example.app", "واتساب", "java.lang.NullPointerException", "nothing here",
                "FATAL EXCEPTION: main\nat com.hidden.DeepClass.crash(DeepClass.java:7)"
            ),
            CrashSearchItem(
                "com.other.tool", "أداة", "java.lang.IllegalStateException", "cannot open file",
                "some other log"
            )
        )
        assertEquals(listOf(withLog[0]), CrashSearch.filter(withLog, "DeepClass"))
        assertEquals(listOf(withLog[0]), CrashSearch.filter(withLog, "deepclass"))
        // And a rawLog-only word does not match the other item.
        assertTrue(CrashSearch.filter(withLog, "DeepClass").size == 1)
    }
}

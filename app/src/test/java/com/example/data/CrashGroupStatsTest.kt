package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [CrashGroupStats] (items 382 + 390,
 * v1.0.10) — parse/serialize round-trip, record/prune, day and
 * 7-day counts, the "جديد" badge rule and the storm threshold.
 */
class CrashGroupStatsTest {

    private val now = 1_700_000_000_000L
    private val sig = "com.example.app|java.lang.NullPointerException|com.example.app.Main.onCreate(Main.java)"

    @Test
    fun `parse and serialize round trip`() {
        val serialized = "$sig|11|${now},${now - 1000},${now - 2000}"
        val parsed = CrashGroupStats.parse(serialized)
        assertEquals(1, parsed.size)
        assertEquals(sig, parsed[0].signature)
        assertEquals(11, parsed[0].firstBuild)
        assertEquals(listOf(now, now - 1000, now - 2000), parsed[0].times)
        assertEquals(serialized, CrashGroupStats.serialize(parsed))
    }

    @Test
    fun `parse skips corrupt lines`() {
        val serialized = "garbage line\n$sig|11|$now\nno-pipes-here|xx"
        val parsed = CrashGroupStats.parse(serialized)
        assertEquals(1, parsed.size)
        assertEquals(sig, parsed[0].signature)
    }

    @Test
    fun `parse of empty string is empty`() {
        assertTrue(CrashGroupStats.parse("").isEmpty())
        assertTrue(CrashGroupStats.parse("   ").isEmpty())
    }

    @Test
    fun `record opens a new line with firstBuild`() {
        val out = CrashGroupStats.record(emptyList(), sig, 11, now)
        assertEquals(1, out.size)
        assertEquals(sig, out[0].signature)
        assertEquals(11, out[0].firstBuild)
        assertEquals(listOf(now), out[0].times)
    }

    @Test
    fun `record prepends a repeat and keeps firstBuild`() {
        val first = CrashGroupStats.record(emptyList(), sig, 11, now - 1000)
        val second = CrashGroupStats.record(first, sig, 12, now)
        assertEquals(1, second.size)
        // A repeat in a newer build does NOT rewrite firstBuild —
        // "new" means first seen in the current build.
        assertEquals(11, second[0].firstBuild)
        assertEquals(listOf(now, now - 1000), second[0].times)
    }

    @Test
    fun `record prunes times older than seven days`() {
        val old = now - CrashGroupStats.KEEP_WINDOW_MS - 1000
        val existing = listOf(
            CrashGroupStats.Occurrence(sig, 11, listOf(now - 1000, old))
        )
        val out = CrashGroupStats.record(existing, sig, 11, now)
        assertEquals(listOf(now, now - 1000), out[0].times)
    }

    @Test
    fun `countSince counts today and last seven days`() {
        val dayStart = now - 3_600_000L // one hour ago
        val weekStart = now - CrashGroupStats.KEEP_WINDOW_MS
        val times = listOf(now, now - 1_000, dayStart - 1, weekStart + 1, weekStart - 1)
        assertEquals(2, CrashGroupStats.countSince(times, dayStart))
        assertEquals(4, CrashGroupStats.countSince(times, weekStart))
    }

    @Test
    fun `isNew only when first seen in the current build`() {
        val current = CrashGroupStats.Occurrence(sig, 11, listOf(now))
        val older = CrashGroupStats.Occurrence(sig, 10, listOf(now))
        assertTrue(CrashGroupStats.isNew(current, 11))
        assertFalse(CrashGroupStats.isNew(older, 11))
        assertFalse(CrashGroupStats.isNew(null, 11))
    }

    @Test
    fun `storm needs five occurrences in sixty seconds`() {
        val stormy = listOf(now, now - 10_000, now - 20_000, now - 30_000, now - 40_000)
        assertTrue(CrashGroupStats.isStorm(stormy, now))
        assertEquals(5, CrashGroupStats.stormCount(stormy, now))
        val four = stormy.dropLast(1)
        assertFalse(CrashGroupStats.isStorm(four, now))
    }

    @Test
    fun `storm boundary is sixty seconds exactly`() {
        val atBoundary = listOf(
            now, now - 10_000, now - 20_000, now - 30_000, now - 60_000
        )
        assertTrue(CrashGroupStats.isStorm(atBoundary, now))
        val justOutside = listOf(
            now, now - 10_000, now - 20_000, now - 30_000, now - 60_001
        )
        assertFalse(CrashGroupStats.isStorm(justOutside, now))
    }

    // ---- v1.0.11: N4 — firstBuild survives seven silent days ----

    @Test
    fun `N4 firstBuild survives eight silent days`() {
        // The defect N4 fixes: once all of a signature's times
        // aged past the 7-day window, the whole line — including
        // firstBuild — was dropped, so a repeat after 8 silent
        // days re-opened with firstBuild = current build and a
        // false "جديد" badge. The line is now retained with
        // empty times.
        val eightDays = 8L * 24 * 60 * 60 * 1000
        val first = CrashGroupStats.record(emptyList(), sig, 11, now)
        val otherSig = "com.other.app|java.lang.RuntimeException|com.other.App.run(App.java)"
        val after = CrashGroupStats.record(first, otherSig, 12, now + eightDays)
        assertEquals(2, after.size)
        val kept = after.first { it.signature == sig }
        assertEquals(11, kept.firstBuild)
        assertTrue(kept.times.isEmpty())
    }

    @Test
    fun `N4 empty times line round trips through parse and serialize`() {
        val parsed = CrashGroupStats.parse("$sig|11|")
        assertEquals(1, parsed.size)
        assertEquals(sig, parsed[0].signature)
        assertEquals(11, parsed[0].firstBuild)
        assertTrue(parsed[0].times.isEmpty())
        assertEquals("$sig|11|", CrashGroupStats.serialize(parsed))
    }

    @Test
    fun `N4 repeat after silence keeps the original firstBuild`() {
        val eightDays = 8L * 24 * 60 * 60 * 1000
        val first = CrashGroupStats.record(emptyList(), sig, 11, now)
        val otherSig = "com.other.app|java.lang.RuntimeException|com.other.App.run(App.java)"
        val silent = CrashGroupStats.record(first, otherSig, 12, now + eightDays)
        val repeat = CrashGroupStats.record(silent, sig, 12, now + eightDays + 1)
        val kept = repeat.first { it.signature == sig }
        assertEquals(11, kept.firstBuild)
        assertEquals(listOf(now + eightDays + 1), kept.times)
        assertFalse(CrashGroupStats.isNew(kept, 12))
    }
}

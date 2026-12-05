package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [CrashDedup] — the pure decision logic behind
 * items 303 (5-minute dedup window) and 304 (repeat notification).
 * The Room lookup itself ([CrashDao.findRecentByPackageAndType]) runs only in
 * CI / on device; what is pinned here is the window arithmetic and
 * the repeat texts the service uses, so a future window change fails
 * loudly instead of silently re-introducing duplicate rows.
 */
class CrashDedupTest {

    // 339 (v1.0.9): the window is 24 hours now, not 5 minutes —
    // the signature key (not the window) is what stops different
    // crashes of the same type from merging, so the long window is
    // safe. The 303 case still holds: a re-scan 2 minutes later is
    // far inside the window.
    @Test
    fun `window is twenty-four hours`() {
        assertEquals(24 * 60 * 60 * 1000L, CrashDedup.RECENT_WINDOW_MS)
    }

    @Test
    fun `crash inside the window is a repeat`() {
        val now = 1_000_000L
        // Same crash re-read by a re-scan 2 minutes later: the old
        // 10-second window missed it and inserted a duplicate row.
        assertTrue(CrashDedup.isRepeat(now - 2 * 60 * 1000L, now))
        // The same crash an hour later still merges (339) instead
        // of opening a new row as the 5-minute window did.
        assertTrue(CrashDedup.isRepeat(now - 60 * 60 * 1000L, now))
        // Just inside the boundary still counts.
        assertTrue(CrashDedup.isRepeat(now - CrashDedup.RECENT_WINDOW_MS, now))
    }

    @Test
    fun `crash outside the window is not a repeat`() {
        val now = 1_000_000L
        assertFalse(CrashDedup.isRepeat(now - CrashDedup.RECENT_WINDOW_MS - 1, now))
        assertFalse(CrashDedup.isRepeat(now - 25 * 60 * 60 * 1000L, now))
    }

    // ---- v1.0.9: 338 — the repeat keeps the longer rawLog ----

    @Test
    fun `keepRawLog keeps the longer log`() {
        assertEquals("longer log here", CrashDedup.keepRawLog("short", "longer log here"))
        assertEquals("longer log here", CrashDedup.keepRawLog("longer log here", "short"))
    }

    @Test
    fun `keepRawLog keeps the first on a tie`() {
        // A tie means the same crash re-read identically — the
        // original evidence stays.
        assertEquals("same length 1", CrashDedup.keepRawLog("same length 1", "same length 2"))
        assertEquals("", CrashDedup.keepRawLog("", ""))
    }

    // ---- v1.0.10: Q2 — trailing whitespace alone must not win ----

    @Test
    fun `keepRawLog ignores trailing whitespace when comparing`() {
        // "AAA " (4 chars) vs "AAA" (3) — the old length comparison
        // let the padded re-read win; after trimEnd() it is a tie,
        // so the first (original) stays.
        assertEquals("AAA", CrashDedup.keepRawLog("AAA", "AAA "))
        assertEquals("AAA ", CrashDedup.keepRawLog("AAA ", "AAA"))
    }

    @Test
    fun `keepRawLog still keeps the genuinely longer log`() {
        // Trailing whitespace is ignored, but real content still wins.
        assertEquals("AAAA", CrashDedup.keepRawLog("AAA ", "AAAA"))
        assertEquals("AAAA ", CrashDedup.keepRawLog("AAAA ", "AAA"))
    }

    @Test
    fun `new repeat count increments by one`() {
        assertEquals(2, CrashDedup.newRepeatCount(1))
        assertEquals(6, CrashDedup.newRepeatCount(5))
    }

    @Test
    fun `repeat notification names the app and the count`() {
        assertEquals("تعطّل واتساب مجدداً", CrashDedup.repeatTitle("واتساب"))
        val text = CrashDedup.repeatText(3, "نفدت ذاكرة الهاتف أثناء عمل التطبيق")
        assertTrue(text.contains("×3"))
        assertTrue(text.contains("نفدت ذاكرة الهاتف"))
    }
}

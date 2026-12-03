package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [CrashDedup] — the pure decision logic behind
 * items 303 (5-minute dedup window) and 304 (repeat notification).
 * The Room lookup itself ([CrashDao.findRecentSimilar]) runs only in
 * CI / on device; what is pinned here is the window arithmetic and
 * the repeat texts the service uses, so a future window change fails
 * loudly instead of silently re-introducing duplicate rows.
 */
class CrashDedupTest {

    @Test
    fun `window is five minutes`() {
        assertEquals(5 * 60 * 1000L, CrashDedup.RECENT_WINDOW_MS)
    }

    @Test
    fun `crash inside the window is a repeat`() {
        val now = 1_000_000L
        // Same crash re-read by a re-scan 2 minutes later: the old
        // 10-second window missed it and inserted a duplicate row.
        assertTrue(CrashDedup.isRepeat(now - 2 * 60 * 1000L, now))
        // Just inside the boundary still counts.
        assertTrue(CrashDedup.isRepeat(now - CrashDedup.RECENT_WINDOW_MS, now))
    }

    @Test
    fun `crash outside the window is not a repeat`() {
        val now = 1_000_000L
        assertFalse(CrashDedup.isRepeat(now - CrashDedup.RECENT_WINDOW_MS - 1, now))
        assertFalse(CrashDedup.isRepeat(now - 6 * 60 * 1000L, now))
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

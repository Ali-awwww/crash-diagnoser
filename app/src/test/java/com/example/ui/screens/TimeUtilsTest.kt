package com.example.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plain JUnit test for [getRelativeTime] — the function reads only
 * `System.currentTimeMillis()` and uses no Android API, so it runs on the
 * host JVM with no Robolectric.
 *
 * Stability note: each timestamp is computed relative to «now» just before
 * the call, so the elapsed time inside the function is a few milliseconds
 * at most — far below the one-minute bucket width. A case can only flip
 * buckets if the test thread stalled for ~a full minute between the two
 * `currentTimeMillis()` reads, which would mean a broken test host, not a
 * broken function. Boundary inputs (exactly 60 minutes, exactly 24 hours)
 * are deliberately NOT tested here: the added milliseconds push them over
 * the boundary by design, so they would assert the wrong bucket.
 */
class TimeUtilsTest {

    private fun minutesAgo(n: Long) = System.currentTimeMillis() - n * 60_000L
    private fun hoursAgo(n: Long) = System.currentTimeMillis() - n * 3_600_000L
    private fun daysAgo(n: Long) = System.currentTimeMillis() - n * 86_400_000L

    @Test
    fun justNow_returnsNow() {
        assertEquals("الآن", getRelativeTime(System.currentTimeMillis()))
    }

    @Test
    fun minutes_singularDualPluralAndElevenPlus() {
        assertEquals("قبل 1 دقيقة", getRelativeTime(minutesAgo(1)))
        assertEquals("قبل دقيقتان", getRelativeTime(minutesAgo(2)))
        assertEquals("قبل 3 دقائق", getRelativeTime(minutesAgo(3)))
        assertEquals("قبل 5 دقائق", getRelativeTime(minutesAgo(5)))
        assertEquals("قبل 10 دقائق", getRelativeTime(minutesAgo(10)))
        assertEquals("قبل 11 دقيقة", getRelativeTime(minutesAgo(11)))
        assertEquals("قبل 30 دقيقة", getRelativeTime(minutesAgo(30)))
    }

    @Test
    fun hours_singularDualPluralAndElevenPlus() {
        assertEquals("قبل 1 ساعة", getRelativeTime(hoursAgo(1)))
        assertEquals("قبل ساعتان", getRelativeTime(hoursAgo(2)))
        assertEquals("قبل 5 ساعات", getRelativeTime(hoursAgo(5)))
        assertEquals("قبل 10 ساعات", getRelativeTime(hoursAgo(10)))
        assertEquals("قبل 11 ساعة", getRelativeTime(hoursAgo(11)))
        assertEquals("قبل 23 ساعة", getRelativeTime(hoursAgo(23)))
    }

    @Test
    fun days_singularDualPluralAndElevenPlus() {
        assertEquals("قبل 1 يوم", getRelativeTime(daysAgo(1)))
        assertEquals("قبل يومان", getRelativeTime(daysAgo(2)))
        assertEquals("قبل 5 أيام", getRelativeTime(daysAgo(5)))
        assertEquals("قبل 10 أيام", getRelativeTime(daysAgo(10)))
        assertEquals("قبل 11 يوم", getRelativeTime(daysAgo(11)))
        assertEquals("قبل 40 يوم", getRelativeTime(daysAgo(40)))
    }
}

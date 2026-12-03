package com.example.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Plain-JUnit tests for [ManualCheckGuard] (item 355) — the atomic
 * compare-and-set behind the manual update check. The ViewModel
 * itself is Android (and the race only exists across threads), so
 * the guard is tested here the way the race actually happens: many
 * threads acquiring at once, and the release path.
 */
class ManualCheckGuardTest {

    @Test
    fun `first acquire wins and the second fails`() {
        val guard = ManualCheckGuard()
        assertTrue(guard.tryAcquire())
        assertTrue(guard.isHeld())
        assertFalse(guard.tryAcquire())
        assertFalse(guard.tryAcquire())
    }

    @Test
    fun `release lets the next tap through`() {
        val guard = ManualCheckGuard()
        assertTrue(guard.tryAcquire())
        guard.release()
        assertFalse(guard.isHeld())
        assertTrue(guard.tryAcquire())
    }

    @Test
    fun `release without acquire is harmless`() {
        val guard = ManualCheckGuard()
        guard.release()
        assertTrue(guard.tryAcquire())
    }

    @Test
    fun `exactly one winner among fifty concurrent taps`() {
        // The v1.0.8 bug, reproduced as a test: two taps in the same
        // frame both read the StateFlow flag as false. Here fifty
        // threads hammer the guard at once — exactly one may win.
        val guard = ManualCheckGuard()
        val threads = 50
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val winners = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(threads)
        repeat(threads) {
            pool.execute {
                start.await()
                if (guard.tryAcquire()) winners.incrementAndGet()
                done.countDown()
            }
        }
        start.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
        pool.shutdown()
        assertEquals(1, winners.get())
    }
}

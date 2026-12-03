package com.example.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [MonitorStoppedTracker] (item 335) — the
 * "monitoring stopped" signal the service reports when reconnects
 * are exhausted. The service's notification itself is Android and
 * is proven on device; what is pinned here is the flag the
 * ViewModel syncs `_isMonitoring` from.
 */
class MonitorStoppedTrackerTest {

    @Test
    fun `report then reset round-trips through the flow`() {
        MonitorStoppedTracker.reset()
        assertFalse(MonitorStoppedTracker.stopped.value)
        MonitorStoppedTracker.reportStopped()
        assertTrue(MonitorStoppedTracker.stopped.value)
        // Reporting twice stays stopped (idempotent — the service
        // reports once, but a second report must not toggle it).
        MonitorStoppedTracker.reportStopped()
        assertTrue(MonitorStoppedTracker.stopped.value)
        MonitorStoppedTracker.reset()
        assertFalse(MonitorStoppedTracker.stopped.value)
    }
}

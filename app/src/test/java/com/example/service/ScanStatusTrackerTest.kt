package com.example.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [ScanStatusTracker] (item 308) — the status
 * transitions and the Arabic text shown under the scan button. The
 * ViewModel's counting (snapshot before vs after the scan) is Android
 * (Room Flow) and is proven by CI / on device, not here.
 */
class ScanStatusTrackerTest {

    @Test
    fun `describe covers every status`() {
        assertEquals("", ScanStatusTracker.describe(ScanStatusTracker.ScanStatus.Idle))
        assertEquals(
            "جارٍ فحص آخر 5 دقائق…",
            ScanStatusTracker.describe(ScanStatusTracker.ScanStatus.Scanning)
        )
        assertEquals(
            "وجد الفحص 2 كراش جديد",
            ScanStatusTracker.describe(ScanStatusTracker.ScanStatus.Finished(2))
        )
        assertEquals(
            "لا توجد أعطال في آخر 5 دقائق",
            ScanStatusTracker.describe(ScanStatusTracker.ScanStatus.Finished(0))
        )
        assertEquals(
            "تعذّر الفحص — Shizuku غير جاهز",
            ScanStatusTracker.describe(ScanStatusTracker.ScanStatus.Failed("تعذّر الفحص — Shizuku غير جاهز"))
        )
    }

    @Test
    fun `transitions are visible through the flow`() {
        ScanStatusTracker.reset()
        assertTrue(ScanStatusTracker.status.value is ScanStatusTracker.ScanStatus.Idle)
        ScanStatusTracker.reportScanning()
        assertTrue(ScanStatusTracker.status.value is ScanStatusTracker.ScanStatus.Scanning)
        ScanStatusTracker.reportFinished(1)
        val finished = ScanStatusTracker.status.value
        assertTrue(finished is ScanStatusTracker.ScanStatus.Finished)
        assertEquals(1, (finished as ScanStatusTracker.ScanStatus.Finished).foundNew)
        ScanStatusTracker.reportFailed("x")
        assertTrue(ScanStatusTracker.status.value is ScanStatusTracker.ScanStatus.Failed)
        ScanStatusTracker.reset()
        assertTrue(ScanStatusTracker.status.value is ScanStatusTracker.ScanStatus.Idle)
    }

    // ---- v1.0.9: 357 — timestamp counting ----

    @Test
    fun `countRecordedSince counts rows at or after the instant`() {
        val since = 1_000_000L
        assertEquals(0, ScanStatusTracker.countRecordedSince(emptyList(), since))
        assertEquals(2, ScanStatusTracker.countRecordedSince(
            listOf(since - 1, since, since + 5000, since - 60_000), since
        ))
        // The boundary itself counts (detectedAt is stamped at insert,
        // so a row inserted exactly at the scan start belongs to it).
        assertEquals(1, ScanStatusTracker.countRecordedSince(listOf(since), since))
        assertEquals(0, ScanStatusTracker.countRecordedSince(listOf(since - 1), since))
    }

}

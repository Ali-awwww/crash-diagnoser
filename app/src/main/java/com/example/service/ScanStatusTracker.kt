package com.example.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Visible outcome of a "scan last 5 minutes" run (item 308, v1.0.8)
 * — the same pattern as [LogActivityTracker]: a process-wide object
 * holding a StateFlow the UI collects, so the service and the
 * ViewModel do not need a callback channel. [MainViewModel] reports
 * the transitions; [com.example.ui.screens.AppLogsScreen] renders
 * them under the scan button.
 *
 * Honest limit, stated openly: the "found N" count is the number of
 * crash rows whose `detectedAt` falls inside the scan window (357,
 * v1.0.9 — see [countRecordedSince]). A live crash arriving in that
 * same window is counted too — the count is "crashes recorded during
 * the scan", not a forensically exact "crashes found by the scan
 * alone". That is the observable outcome the user asked for (did the
 * scan find anything?), and the imprecision is one crash in a
 * 4-second window at most. What the timestamp count FIXED vs the
 * v1.0.8 size difference: deleting a crash mid-scan no longer
 * undercounts (a deletion used to cancel a find), and a row whose
 * insert lands just after the "after" snapshot is no longer missed.
 */
object ScanStatusTracker {
    sealed class ScanStatus {
        data object Idle : ScanStatus()
        data object Scanning : ScanStatus()
        data class Finished(val foundNew: Int) : ScanStatus()
        data class Failed(val message: String) : ScanStatus()
    }

    private val _status = MutableStateFlow<ScanStatus>(ScanStatus.Idle)
    val status: StateFlow<ScanStatus> = _status.asStateFlow()

    fun reportScanning() {
        _status.value = ScanStatus.Scanning
    }

    fun reportFinished(foundNew: Int) {
        _status.value = ScanStatus.Finished(foundNew)
    }

    fun reportFailed(message: String) {
        _status.value = ScanStatus.Failed(message)
    }

    fun reset() {
        _status.value = ScanStatus.Idle
    }

    /** 357 (v1.0.9): how many crashes were recorded at or after
     * [since] — the scan's start instant. Counting by `detectedAt`
     * (stamped at insert time) instead of by list-size difference:
     * a crash deleted mid-scan no longer cancels a crash found by
     * the scan, and the count is exact for the window rather than a
     * net size change. Pure, so it is unit-tested. The remaining
     * imprecision is documented on the class: a live crash arriving
     * inside the window is counted too. */
    fun countRecordedSince(detectedAtList: List<Long>, since: Long): Int =
        detectedAtList.count { it >= since }

    /** The one-line Arabic text shown under the scan button for a
     * finished / failed scan. Pure, so it is unit-tested. */
    fun describe(status: ScanStatus): String = when (status) {
        ScanStatus.Idle -> ""
        ScanStatus.Scanning -> "جارٍ فحص آخر 5 دقائق…"
        is ScanStatus.Finished -> if (status.foundNew > 0) {
            "وجد الفحص ${status.foundNew} كراش جديد"
        } else {
            "لا توجد أعطال في آخر 5 دقائق"
        }
        is ScanStatus.Failed -> status.message
    }
}

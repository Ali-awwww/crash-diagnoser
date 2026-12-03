package com.example.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Monitoring stopped" signal (item 335, v1.0.9) — the same pattern
 * as [ScanStatusTracker]: a process-wide object holding a StateFlow
 * the UI collects, so the service and the ViewModel do not need a
 * callback channel. [MonitorService] reports it when reconnecting
 * to Shizuku is exhausted (3 attempts); [com.example.ui.MainViewModel]
 * clears its `_isMonitoring` flag from it, and [com.example.MainActivity]
 * is the bridge between the two.
 *
 * This is deliberately NOT the P2 silent-Shizuku-death detector
 * (item 350, forbidden without a device): it fires only on the one
 * event the service itself observes — its own reconnect loop giving
 * up — not on a binder death it cannot distinguish from a transient
 * one. The stopped notification the service posts at the same moment
 * is the user-visible half; this tracker is the in-app half, so the
 * "المراقبة نشطة" line in AppLogsScreen stops lying the moment the
 * service gives up.
 */
object MonitorStoppedTracker {
    private val _stopped = MutableStateFlow(false)
    val stopped: StateFlow<Boolean> = _stopped.asStateFlow()

    fun reportStopped() {
        _stopped.value = true
    }

    fun reset() {
        _stopped.value = false
    }
}

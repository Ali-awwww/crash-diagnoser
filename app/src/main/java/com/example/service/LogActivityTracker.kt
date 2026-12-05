package com.example.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object LogActivityTracker {
    private val _lastLogTime = MutableStateFlow(0L)
    val lastLogTime: StateFlow<Long> = _lastLogTime.asStateFlow()

    // 444 (v1.0.10): monotonic clock (elapsedRealtime) — the
    // liveness dot compares this against the same clock in
    // AppLogsScreen, so a wall-clock jump can no longer freeze the
    // dot green or grey it falsely. Display timestamps elsewhere
    // stay wall-clock.
    fun recordLogReceived() {
        _lastLogTime.value = android.os.SystemClock.elapsedRealtime()
    }
}

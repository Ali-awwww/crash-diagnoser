package com.example.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object LogActivityTracker {
    private val _lastLogTime = MutableStateFlow(0L)
    val lastLogTime: StateFlow<Long> = _lastLogTime.asStateFlow()

    fun recordLogReceived() {
        _lastLogTime.value = System.currentTimeMillis()
    }
}

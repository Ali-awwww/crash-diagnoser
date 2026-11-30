package com.example.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CrashDatabase
import com.example.data.CrashEntity
import com.example.data.UpdateChecker
import com.example.service.MonitorService
import com.example.service.ShizukuManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = CrashDatabase.getDatabase(application).crashDao()

    val allCrashes = dao.getAllCrashes()
    val latestCrash = dao.getLatestCrash()

    private val _isMonitoring = MutableStateFlow(true)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()

    private val _shizukuReady = MutableStateFlow(false)
    val shizukuReady: StateFlow<Boolean> = _shizukuReady.asStateFlow()

    private val _shizukuUid = MutableStateFlow(-1)
    val shizukuUid: StateFlow<Int> = _shizukuUid.asStateFlow()

    private val _updateInfo = MutableStateFlow<UpdateChecker.UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateChecker.UpdateInfo?> = _updateInfo.asStateFlow()

    init {
        checkShizukuStatus()
        checkForUpdates()
    }

    fun checkShizukuStatus() {
        val ready = ShizukuManager.isShizukuReady()
        _shizukuReady.value = ready
        _shizukuUid.value = ShizukuManager.getUid()
    }

    fun startMonitoring(context: Context) {
        if (_shizukuReady.value) {
            MonitorService.start(context)
            _isMonitoring.value = true
        }
    }

    fun stopMonitoring(context: Context) {
        MonitorService.stop(context)
        _isMonitoring.value = false
    }

    fun scanLast5Mins(context: Context) {
        MonitorService.scanLast5Mins(context)
    }

    fun clearAllCrashes() {
        viewModelScope.launch {
            dao.deleteAll()
        }
    }

    fun deleteCrash(id: Long) {
        viewModelScope.launch {
            dao.deleteById(id)
        }
    }

    private fun checkForUpdates() {
        viewModelScope.launch {
            val update = UpdateChecker.checkForUpdate(getApplication())
            _updateInfo.value = update
        }
    }

    fun dismissUpdateToday(context: Context) {
        UpdateChecker.dismissToday(context)
        _updateInfo.value = null
    }
}

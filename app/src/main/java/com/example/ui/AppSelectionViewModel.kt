package com.example.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ui.screens.AppInfoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * State for the app-selection screen (item 342, v1.0.9). The
 * installed-app list, the search query and the manual package field
 * live here, not in the screen's `remember`s, so they survive a
 * return to the tab and a configuration change instead of resetting
 * to empty — and the list is loaded ONCE (guarded by [loaded]),
 * not re-read at every return.
 *
 * The PackageManager read runs on Dispatchers.IO, not the main
 * thread: the old screen did `getInstalledApplications` + icon loads
 * inside a `LaunchedEffect` on the main thread at every composition
 * return, which stalled the UI on a phone with many apps. Only the
 * StateFlow publications touch the main thread (StateFlow is
 * thread-safe). The system-package rule is unchanged from v1.0.8
 * (item 306): the displayed list hides system apps, but the
 * existence check ([allInstalledPackages]) includes them, so a
 * system package typed by hand is not wrongly refused.
 */
class AppSelectionViewModel(application: Application) : AndroidViewModel(application) {
    private val _appsList = MutableStateFlow<List<AppInfoItem>>(emptyList())
    val appsList: StateFlow<List<AppInfoItem>> = _appsList.asStateFlow()

    private val _allInstalledPackages = MutableStateFlow<Set<String>>(emptySet())
    val allInstalledPackages: StateFlow<Set<String>> = _allInstalledPackages.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    // 442 (v1.0.10): the load error, or null when the load worked
    // (or has not run yet). Shown on the screen with a retry
    // button — before this a failure left the spinner forever.
    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _manualPackage = MutableStateFlow("")
    val manualPackage: StateFlow<String> = _manualPackage.asStateFlow()

    private var loaded = false

    fun loadApps() {
        if (loaded) return
        loaded = true
        viewModelScope.launch {
            _isLoading.value = true
            _loadError.value = null
            try {
                val pm = getApplication<Application>().packageManager
                val installed = withContext(Dispatchers.IO) {
                    pm.getInstalledApplications(PackageManager.GET_META_DATA)
                }
                _allInstalledPackages.value = installed.map { it.packageName }.toSet()
                val list = withContext(Dispatchers.IO) {
                    installed
                        .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                        .map { ai ->
                            AppInfoItem(
                                appName = pm.getApplicationLabel(ai).toString(),
                                packageName = ai.packageName,
                                icon = try { pm.getApplicationIcon(ai) } catch (e: Exception) { null }
                            )
                        }.sortedBy { it.appName }
                }
                _appsList.value = list
                _loadError.value = null
            } catch (e: Exception) {
                // 442 (v1.0.10): a load failure used to leave the
                // spinner forever — `loaded` was set before the
                // launch, so every later loadApps() returned early
                // and the screen never recovered without killing
                // the process. Now the spinner stops, the screen
                // shows the error with a retry button, and `loaded`
                // is reset so the retry actually runs.
                _loadError.value = "تعذّر تحميل قائمة التطبيقات — تحقق من الأذونات وحاول مجدداً"
                loaded = false
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setManualPackage(pkg: String) {
        _manualPackage.value = pkg
    }
}

package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.CrashDatabase
import com.example.data.CrashEntity
import com.example.data.PreferencesManager
import com.example.service.MonitorStoppedTracker
import com.example.service.ShizukuManager
import com.example.ui.MainViewModel
import com.example.ui.screens.*
import com.example.ui.theme.*
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    // 344 (v1.0.9): the result is recorded, not ignored — the
    // question counts whether it is granted or denied, so a denial
    // is not re-asked at every launch (the banner takes over).
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        PreferencesManager.setNotificationPermissionAsked(applicationContext, true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            CrashDiagnoserTheme {
                val viewModel: MainViewModel = viewModel()
                val shizukuReady by viewModel.shizukuReady.collectAsState()
                val isMonitoring by viewModel.isMonitoring.collectAsState()
                val allCrashes by viewModel.allCrashes.collectAsState(initial = emptyList())
                val updateInfo by viewModel.updateInfo.collectAsState()
                val manualCheckResult by viewModel.manualCheckResult.collectAsState()
                val manualCheckSeq by viewModel.manualCheckSeq.collectAsState()
                // 307 (v1.0.8): manual update-check progress.
                val isCheckingUpdate by viewModel.isCheckingUpdate.collectAsState()
                // 335 (v1.0.9): the service gave up reconnecting —
                // the bridge to viewModel.markMonitoringStopped().
                val monitoringStopped by MonitorStoppedTracker.stopped.collectAsState()
                LaunchedEffect(monitoringStopped) {
                    if (monitoringStopped) viewModel.markMonitoringStopped()
                }

                // 309 (v1.0.8): the Shizuku permission result listener
                // — before this, the 1001 request had NO result
                // handler anywhere in the tree, and a grant was only
                // noticed on the next ON_RESUME via checkShizukuStatus.
                // Now a grant refreshes the state the moment it
                // arrives (the prompt screen disappears without
                // waiting for a resume), and a denial Toasts why
                // monitoring cannot work. Registered for the lifetime
                // of this composition; the request code is the named
                // constant shared with ShizukuPromptScreen.
                val shizukuPermissionListener = remember {
                    Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
                        if (requestCode == ShizukuManager.PERMISSION_REQUEST_CODE) {
                            viewModel.checkShizukuStatus()
                            if (grantResult != PackageManager.PERMISSION_GRANTED) {
                                android.widget.Toast.makeText(
                                    applicationContext,
                                    "تم رفض إذن Shizuku — لن تعمل المراقبة بدونه",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }
                DisposableEffect(shizukuPermissionListener) {
                    Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
                    onDispose {
                        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
                    }
                }

                var currentTab by remember { mutableStateOf(0) }
                var selectedAppPkg by remember { mutableStateOf<String?>(null) }
                var selectedAppLabel by remember { mutableStateOf("") }
                var selectedCrashId by remember { mutableStateOf<Long?>(null) }
                val context = LocalContext.current
                var selectedCrashObj by remember { mutableStateOf<CrashEntity?>(null) }

                // 344 (v1.0.9): ask ONCE, with an explanation first.
                // Before this the permission was requested at every
                // launch and the result ignored, so a user who denied
                // it was nagged forever. Now the question is asked at
                // most once ever (granted or denied — asking counts);
                // after a denial the banner below (with "فتح
                // الإعدادات") is the only reminder. Pre-Android-13
                // devices need no runtime permission at all.
                var showNotifRationale by remember { mutableStateOf(false) }
                val needsNotifAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                    !PreferencesManager.isNotificationPermissionAsked(context)
                LaunchedEffect(needsNotifAsk) {
                    if (needsNotifAsk) showNotifRationale = true
                }
                if (showNotifRationale) {
                    AlertDialog(
                        onDismissRequest = {
                            PreferencesManager.setNotificationPermissionAsked(context, true)
                            showNotifRationale = false
                        },
                        title = { Text("الإشعارات") },
                        text = { Text("نرسل إشعاراً عند كل كراش — بدون هذا الإذن لن تصلك تنبيهات الأعطال، وستبقى لافتة التذكير في الأعلى.") },
                        confirmButton = {
                            TextButton(onClick = {
                                showNotifRationale = false
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }) { Text("السماح بالإشعارات", color = CyberPrimary) }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                PreferencesManager.setNotificationPermissionAsked(context, true)
                                showNotifRationale = false
                            }) { Text("ليس الآن") }
                        }
                    )
                }

                DisposableEffect(Unit) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            viewModel.checkShizukuStatus()
                        }
                    }
                    val lifecycle = (context as ComponentActivity).lifecycle
                    lifecycle.addObserver(observer)
                    onDispose {
                        lifecycle.removeObserver(observer)
                    }
                }

                LaunchedEffect(shizukuReady, selectedAppPkg) {
                    if (shizukuReady && selectedAppPkg != null) {
                        viewModel.startMonitoringForApp(context, selectedAppPkg!!)
                        viewModel.scanLast5Mins(context)
                    }
                }

                LaunchedEffect(intent) {
                    val action = intent?.action
                    val crashId = intent?.getLongExtra("CRASH_ID", -1L) ?: -1L
                    if (action == "ACTION_CRASH_DETAIL" && crashId != -1L) {
                        val db = CrashDatabase.getDatabase(context)
                        val crash = db.crashDao().getCrashById(crashId)
                        if (crash != null) {
                            selectedCrashObj = crash
                        }
                    }
                }

                LaunchedEffect(selectedCrashId) {
                    if (selectedCrashId != null) {
                        val db = CrashDatabase.getDatabase(context)
                        selectedCrashObj = db.crashDao().getCrashById(selectedCrashId!!)
                    }
                }

                val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                } else {
                    true
                }

                if (!shizukuReady) {
                    ShizukuPromptScreen(
                        onCheckAgain = {
                            viewModel.checkShizukuStatus()
                        }
                    )
                } else {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        bottomBar = {
                            if (selectedCrashObj == null && selectedAppPkg == null) {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ) {
                                    NavigationBarItem(
                                        selected = currentTab == 0,
                                        onClick = { currentTab = 0 },
                                        icon = { Icon(Icons.Default.Apps, contentDescription = "التطبيقات") },
                                        label = { Text("التطبيقات") }
                                    )
                                    NavigationBarItem(
                                        selected = currentTab == 1,
                                        onClick = { currentTab = 1 },
                                        icon = { Icon(Icons.Default.BugReport, contentDescription = "السجل العام") },
                                        label = { Text("السجل العام") }
                                    )
                                    NavigationBarItem(
                                        selected = currentTab == 2,
                                        onClick = { currentTab = 2 },
                                        icon = { Icon(Icons.Default.Settings, contentDescription = "الإعدادات") },
                                        label = { Text("الإعدادات") }
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
                            if (!notificationsGranted) {
                                Surface(
                                    color = CyberError.copy(alpha = 0.2f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "الإشعارات مغلقة — لن تصلك تنبيهات الكراش",
                                            color = CyberError,
                                            fontSize = 13.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = {
                                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                data = Uri.fromParts("package", context.packageName, null)
                                            }
                                            context.startActivity(intent)
                                        }) {
                                            Text("فتح الإعدادات", color = CyberPrimary)
                                        }
                                    }
                                }
                            }

                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                if (selectedCrashObj != null) {
                                    CrashDetailScreen(
                                        crash = selectedCrashObj!!,
                                        onDelete = {
                                            viewModel.deleteCrash(selectedCrashObj!!.id)
                                            selectedCrashObj = null
                                            selectedCrashId = null
                                        },
                                        onBack = {
                                            selectedCrashObj = null
                                            selectedCrashId = null
                                        }
                                    )
                                } else if (selectedAppPkg != null) {
                                    AppLogsScreen(
                                        packageName = selectedAppPkg!!,
                                        appLabel = selectedAppLabel,
                                        crashes = allCrashes,
                                        isMonitoring = isMonitoring,
                                        onToggleMonitoring = {
                                            if (isMonitoring) viewModel.stopMonitoring(context)
                                            else viewModel.startMonitoringForApp(context, selectedAppPkg!!)
                                        },
                                        onScanLast5Mins = { viewModel.scanLast5Mins(context) },
                                        onCrashClick = { id -> selectedCrashId = id },
                                        onBack = {
                                            viewModel.stopMonitoring(context)
                                            selectedAppPkg = null
                                        }
                                    )
                                } else {
                                    when (currentTab) {
                                        0 -> AppSelectionScreen(
                                            updateInfo = updateInfo,
                                            onDismissUpdate = { viewModel.dismissUpdateToday(context) },
                                            onAppSelected = { pkg, label ->
                                                selectedAppPkg = pkg
                                                selectedAppLabel = label
                                            }
                                        )
                                        1 -> CrashesScreen(
                                            crashes = allCrashes,
                                            onCrashClick = { id -> selectedCrashId = id },
                                            // P4 (v1.0.8): ZIP export of
                                            // the whole log + device info.
                                            onExportZip = { viewModel.exportCrashesAsZip(context, allCrashes) }
                                        )
                                        2 -> SettingsScreen(
                                            onClearCrashes = { viewModel.clearAllCrashes() },
                                            onCheckManualUpdate = { viewModel.checkManualUpdate() },
                                            manualCheckResult = manualCheckResult,
                                            manualCheckSeq = manualCheckSeq,
                                            onClearManualCheckResult = { viewModel.clearManualCheckResult() },
                                            isCheckingUpdate = isCheckingUpdate
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

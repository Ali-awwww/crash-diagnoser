package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CrashEntity
import com.example.engine.DiagnosisEngine
import com.example.service.LogActivityTracker
import com.example.service.ScanStatusTracker
import com.example.ui.theme.*
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppLogsScreen(
    packageName: String,
    appLabel: String,
    crashes: List<CrashEntity>,
    isMonitoring: Boolean,
    onToggleMonitoring: () -> Unit,
    onScanLast5Mins: () -> Unit,
    onCrashClick: (Long) -> Unit,
    onBack: () -> Unit
) {
    val appCrashes = crashes.filter { it.packageName == packageName }
    val lastLogTime by LogActivityTracker.lastLogTime.collectAsState()
    // 308 (v1.0.8): the outcome of the last "scan last 5 minutes"
    // run — scanning / found N / none / failed — rendered under the
    // button so success, emptiness and failure are distinguishable.
    val scanStatus by ScanStatusTracker.status.collectAsState()
    var currentTime by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L)
            currentTime = System.currentTimeMillis()
        }
    }

    val isReceivingLogs = isMonitoring && (currentTime - lastLogTime < 10000)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(text = appLabel, color = CyberTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(text = packageName, color = CyberTextSecondary, fontSize = 11.sp)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = CyberPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CyberSurface)
            )
        },
        containerColor = CyberBg
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = CyberSurface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(
                                            color = if (isReceivingLogs) CyberSuccess else CyberTextSecondary,
                                            shape = RoundedCornerShape(50)
                                        )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isReceivingLogs) "تصل السجلات" else "لا تصل سجلات",
                                    color = if (isReceivingLogs) CyberSuccess else CyberTextSecondary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (isMonitoring) "المراقبة نشطة لهذا التطبيق" else "المراقبة متوقفة",
                                color = CyberTextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Button(
                            onClick = onToggleMonitoring,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isMonitoring) CyberError else CyberPrimary
                            ),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = if (isMonitoring) "إيقاف" else "تشغيل",
                                color = if (isMonitoring) CyberTextPrimary else CyberSurface,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onScanLast5Mins,
                        // 308 (v1.0.8): no second scan while one is
                        // running — the ViewModel ignores it too, but
                        // the disabled button says so on screen.
                        enabled = scanStatus !is ScanStatusTracker.ScanStatus.Scanning,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("فحص آخر 5 دقائق", color = CyberPrimary)
                    }
                    // 308 (v1.0.8): the scan's result, in words.
                    // Before this the button had no reaction at all:
                    // success, emptiness and failure looked identical.
                    when (val status = scanStatus) {
                        is ScanStatusTracker.ScanStatus.Scanning -> {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    color = CyberPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "جارٍ فحص آخر 5 دقائق…",
                                    color = CyberTextSecondary,
                                    fontSize = 13.sp
                                )
                            }
                        }
                        is ScanStatusTracker.ScanStatus.Finished -> {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = ScanStatusTracker.describe(status),
                                color = CyberTextSecondary,
                                fontSize = 13.sp
                            )
                        }
                        is ScanStatusTracker.ScanStatus.Failed -> {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = ScanStatusTracker.describe(status),
                                color = CyberError,
                                fontSize = 13.sp
                            )
                        }
                        else -> {}
                    }
                }
            }

            Text(
                text = "سجل أعطال التطبيق (${appCrashes.size})",
                color = CyberTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            if (appCrashes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "لا توجد أعطال مسجلة لهذا التطبيق حتى الآن.",
                        color = CyberTextSecondary,
                        fontSize = 14.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(appCrashes, key = { it.id }) { crash ->
                        val diagnosis = DiagnosisEngine.diagnose(crash.exceptionType, crash.exceptionMessage, crash.signal)
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onCrashClick(crash.id) },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = CyberSurface)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = crash.exceptionType,
                                        color = CyberError,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        text = getRelativeTime(crash.detectedAt),
                                        color = CyberTextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = diagnosis.reasonAr,
                                    color = CyberTextPrimary,
                                    fontSize = 14.sp,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

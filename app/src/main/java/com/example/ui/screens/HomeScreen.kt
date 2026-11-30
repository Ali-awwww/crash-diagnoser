package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CrashEntity
import com.example.data.UpdateChecker
import com.example.ui.components.UpdateBanner
import com.example.ui.theme.*

@Composable
fun HomeScreen(
    isMonitoring: Boolean,
    shizukuUid: Int,
    latestCrash: CrashEntity?,
    updateInfo: UpdateChecker.UpdateInfo?,
    onToggleMonitoring: () -> Unit,
    onScanLast5Mins: () -> Unit,
    onCrashClick: (Long) -> Unit,
    onDismissUpdate: () -> Unit
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (updateInfo != null) {
            UpdateBanner(updateInfo = updateInfo, onDismiss = onDismissUpdate)
        }

        // Status Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CyberSurface)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(
                                color = if (isMonitoring) CyberSuccess else CyberTextSecondary,
                                shape = RoundedCornerShape(50)
                            )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isMonitoring) "المراقبة تعمل" else "المراقبة متوقفة",
                        color = if (isMonitoring) CyberSuccess else CyberTextSecondary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                val uidText = when (shizukuUid) {
                    0 -> "يعمل بصلاحية Root"
                    2000 -> "يعمل بصلاحية ADB"
                    else -> "الصلاحية نشطة (UID: $shizukuUid)"
                }
                Text(
                    text = uidText,
                    color = CyberTextSecondary,
                    fontSize = 14.sp
                )
            }
        }

        // Action Buttons
        Button(
            onClick = onToggleMonitoring,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isMonitoring) CyberError else CyberPrimary
            )
        ) {
            Text(
                text = if (isMonitoring) "إيقاف المراقبة" else "بدء المراقبة",
                color = if (isMonitoring) CyberTextPrimary else CyberSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        OutlinedButton(
            onClick = onScanLast5Mins,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(
                text = "افحص آخر 5 دقائق",
                color = CyberPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // Latest Crash Card
        Text(
            text = "آخر كراش",
            color = CyberTextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )

        if (latestCrash != null) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onCrashClick(latestCrash.id) },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CyberSurface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = latestCrash.appLabel,
                            color = CyberPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = getRelativeTime(latestCrash.detectedAt),
                            color = CyberTextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = latestCrash.exceptionType,
                        color = CyberError,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val reason = com.example.engine.DiagnosisEngine.diagnose(latestCrash.exceptionType, latestCrash.exceptionMessage, latestCrash.signal).reasonAr
                    Text(
                        text = reason,
                        color = CyberTextPrimary,
                        fontSize = 14.sp
                    )
                }
            }
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CyberSurface)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "لم يُرصد أي كراش بعد",
                        color = CyberTextSecondary,
                        fontSize = 14.sp
                    )
                }
            }
        }

        // Our Apps Banner Button
        OutlinedButton(
            onClick = {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://apps-showcase.pages.dev"))
                context.startActivity(intent)
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                text = "تطبيقاتنا في المعرض",
                color = CyberSecondary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

fun getRelativeTime(timestamp: Long): String {
    val diff = System.currentTimeMillis() - timestamp
    val mins = diff / 60000
    if (mins < 1) return "الآن"
    if (mins < 60) return "قبل $mins دقيقة"
    val hours = mins / 60
    if (hours < 24) return "قبل $hours ساعة"
    val days = hours / 24
    return "قبل $days يوم"
}

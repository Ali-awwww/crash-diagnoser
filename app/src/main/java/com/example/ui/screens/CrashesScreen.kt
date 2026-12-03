package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CrashEntity
import com.example.engine.DiagnosisEngine
import com.example.ui.theme.*

@Composable
fun CrashesScreen(
    crashes: List<CrashEntity>,
    onCrashClick: (Long) -> Unit,
    // P4 (v1.0.8): export the whole log as a ZIP with device info.
    // Defaults to a no-op so existing callers/tests keep compiling.
    onExportZip: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "سجل الكراشات",
                color = CyberTextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            // P4 (v1.0.8): one tap exports every recorded crash plus
            // device info as a ZIP for the share sheet. Shown only
            // when there is something to export.
            if (crashes.isNotEmpty()) {
                OutlinedButton(
                    onClick = onExportZip,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("تصدير ZIP", color = CyberPrimary)
                }
            }
        }

        if (crashes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "لا كراشات مسجلة بعد — حين يتعطل تطبيق ستراه هنا.",
                    color = CyberTextSecondary,
                    fontSize = 16.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(crashes, key = { it.id }) { crash ->
                    val diagnosis = DiagnosisEngine.diagnose(crash.exceptionType, crash.exceptionMessage, crash.signal)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onCrashClick(crash.id) },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = CyberSurface)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = crash.appLabel,
                                    color = CyberPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (crash.repeatCount > 1) {
                                        Surface(
                                            color = CyberError.copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = "تكرر ×${crash.repeatCount}",
                                                color = CyberError,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Text(
                                        text = getRelativeTime(crash.detectedAt),
                                        color = CyberTextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = crash.exceptionType,
                                color = CyberError,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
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

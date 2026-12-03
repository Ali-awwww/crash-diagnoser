package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.PreferencesManager
import com.example.ui.theme.*

@Composable
fun SettingsScreen(
    onClearCrashes: () -> Unit,
    onCheckManualUpdate: () -> Unit,
    manualCheckResult: String?
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    var showClearDialog by remember { mutableStateOf(false) }
    var autoStart by remember { mutableStateOf(PreferencesManager.isAutoStartEnabled(context)) }
    var notifyCrash by remember { mutableStateOf(PreferencesManager.isNotifyCrashEnabled(context)) }

    LaunchedEffect(manualCheckResult) {
        if (manualCheckResult != null) {
            Toast.makeText(context, manualCheckResult, Toast.LENGTH_LONG).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "الإعدادات",
            color = CyberTextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CyberSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "بدء المراقبة تلقائياً عند الإقلاع", color = CyberTextPrimary, fontSize = 15.sp)
                    Switch(
                        checked = autoStart,
                        onCheckedChange = {
                            autoStart = it
                            PreferencesManager.setAutoStartEnabled(context, it)
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = CyberPrimary)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "الإشعار عند كل كراش", color = CyberTextPrimary, fontSize = 15.sp)
                    Switch(
                        checked = notifyCrash,
                        onCheckedChange = {
                            notifyCrash = it
                            PreferencesManager.setNotifyCrashEnabled(context, it)
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = CyberPrimary)
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CyberSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "البيانات",
                    color = CyberPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = { showClearDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = "مسح سجل الكراشات", color = CyberError, fontSize = 15.sp)
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CyberSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "التحديثات والمعرض",
                    color = CyberPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = onCheckManualUpdate,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = "فحص يدوي للتحديثات", color = CyberTextPrimary, fontSize = 15.sp)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://apps-showcase.pages.dev"))
                        context.startActivity(intent)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = "تطبيقاتنا في المعرض", color = CyberSecondary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CyberSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "حول التطبيق",
                    color = CyberPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = "مشخّص الكراش (Crash Diagnoser)", color = CyberTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = "الإصدار ${BuildConfig.VERSION_NAME} (v${BuildConfig.VERSION_CODE})", color = CyberTextSecondary, fontSize = 13.sp)
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("تأكيد المسح") },
            text = { Text("هل أنت متأكد من مسح جميع سجلات الكراشات؟") },
            confirmButton = {
                TextButton(onClick = {
                    onClearCrashes()
                    showClearDialog = false
                    Toast.makeText(context, "تم مسح السجل", Toast.LENGTH_SHORT).show()
                }) {
                    Text("حذف", color = CyberError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

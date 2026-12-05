package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.CrashEntity
import com.example.data.CrashExportEntry
import com.example.data.CrashMarkdown
import com.example.data.PreferencesManager
import com.example.data.SecretRedactor
import com.example.engine.DiagnosisEngine
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun CrashDetailScreen(
    crash: CrashEntity,
    onDelete: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    var showDeleteDialog by remember { mutableStateOf(false) }
    // 341 (v1.0.9): full-screen raw log, off by default.
    var rawLogFullscreen by remember { mutableStateOf(false) }
    val diagnosis = DiagnosisEngine.diagnose(crash.exceptionType, crash.exceptionMessage, crash.signal)
    val sdf = SimpleDateFormat("yyyy/MM/dd - HH:mm:ss", Locale.getDefault())
    val formattedTime = sdf.format(Date(crash.detectedAt))

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // App & Time Header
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
                    Text(
                        text = crash.appLabel,
                        color = CyberPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Surface(
                        color = CyberPrimary.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = crash.confidence,
                            color = CyberPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = crash.packageName,
                    color = CyberTextSecondary,
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = formattedTime,
                    color = CyberTextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        // Cause & Action Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CyberSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "السبب بالعربية",
                    color = CyberTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = diagnosis.reasonAr,
                    color = CyberTextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "ماذا تفعل:",
                    color = CyberPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = diagnosis.actionAr,
                    color = CyberTextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 22.sp
                )
            }
        }

        // Raw Log Card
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
                    Text(
                        text = "السجل الخام",
                        color = CyberTextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row {
                        // 381 + 435 (v1.0.10): ONE redaction entry
                        // point for every exit — copy, share and
                        // Markdown share all run through
                        // SecretRedactor.redactIfEnabled before
                        // anything leaves the app (the ZIP path and
                        // the filtered copy/save use the same
                        // function — B1 fix round). The stored
                        // rawLog is never modified; only the copy
                        // that leaves the device is cleaned. The
                        // Settings toggle turns it off (default ON).
                        TextButton(onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val text = SecretRedactor.redactIfEnabled(
                                crash.rawLog,
                                PreferencesManager.isExportRedactionEnabled(context)
                            )
                            val clip = ClipData.newPlainText("Crash Log", text)
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, "تم نسخ السجل", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("نسخ", color = CyberPrimary)
                        }
                        TextButton(onClick = {
                            val rawText = CrashMarkdown.crashShareText(
                                crash.appLabel, diagnosis.reasonAr, crash.rawLog
                            )
                            val text = SecretRedactor.redactIfEnabled(
                                rawText,
                                PreferencesManager.isExportRedactionEnabled(context)
                            )
                            val shareIntent = Intent().apply {
                                action = Intent.ACTION_SEND
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "مشاركة السجل"))
                        }) {
                            Text("مشاركة", color = CyberPrimary)
                        }
                        // 383 (v1.0.10): share as Markdown — app,
                        // time, Arabic diagnosis, trace, then the
                        // pre-crash lines. Redacted like every
                        // other exit (435).
                        TextButton(onClick = {
                            val entry = CrashExportEntry(
                                packageName = crash.packageName,
                                appLabel = crash.appLabel,
                                detectedAt = crash.detectedAt,
                                signal = crash.signal,
                                exceptionType = crash.exceptionType,
                                exceptionMessage = crash.exceptionMessage,
                                diagnosisReason = diagnosis.reasonAr,
                                repeatCount = crash.repeatCount,
                                rawLog = crash.rawLog
                            )
                            val rawText = CrashMarkdown.buildMarkdown(entry)
                            val text = SecretRedactor.redactIfEnabled(
                                rawText,
                                PreferencesManager.isExportRedactionEnabled(context)
                            )
                            val shareIntent = Intent().apply {
                                action = Intent.ACTION_SEND
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "مشاركة Markdown"))
                        }) {
                            Text("Markdown", color = CyberPrimary)
                        }
                        // 341 (v1.0.9): the 180dp nested-scroll box
                        // below is too small to read a long trace.
                        TextButton(onClick = { rawLogFullscreen = true }) {
                            Text("ملء الشاشة", color = CyberPrimary)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(CyberBg, RoundedCornerShape(8.dp))
                        .padding(8.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = crash.rawLog,
                        color = CyberError,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Delete Button
        Button(
            onClick = { showDeleteDialog = true },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = CyberError)
        ) {
            Text(
                text = "حذف هذا السجل",
                color = CyberTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }

    // 341 (v1.0.9): the raw log full-screen — same text, whole
    // screen, scrollable. Copy/share stay on the card behind it.
    if (rawLogFullscreen) {
        Dialog(
            onDismissRequest = { rawLogFullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = CyberBg
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "السجل الخام",
                            color = CyberTextSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(onClick = { rawLogFullscreen = false }) {
                            Text("إغلاق", color = CyberPrimary)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(CyberSurface, RoundedCornerShape(8.dp))
                            .padding(12.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = crash.rawLog,
                            color = CyberError,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("تأكيد الحذف") },
            text = { Text("هل أنت متأكد من حذف هذا السجل؟ لا يمكن التراجع عن الحذف.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete()
                    showDeleteDialog = false
                }) {
                    Text("حذف", color = CyberError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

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
    manualCheckResult: String?,
    manualCheckSeq: Long,
    onClearManualCheckResult: () -> Unit,
    // 307 (v1.0.8): true while a manual update check is in flight —
    // the button disables and a progress row appears, so a check
    // that can take up to 60 s on a weak network is never silent.
    isCheckingUpdate: Boolean = false
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    var showClearDialog by remember { mutableStateOf(false) }
    var notifyCrash by remember { mutableStateOf(PreferencesManager.isNotifyCrashEnabled(context)) }
    // 381 + 435 (v1.0.10): redact secrets before anything leaves
    // the app (ZIP export, copy, share) — default ON. The same
    // toggle governs all three exits; per-category toggles
    // (email / token / phone / card separately, as LogCat Analyzer
    // has them) are a v1.0.11 follow-up.
    var redactSecrets by remember { mutableStateOf(PreferencesManager.isExportRedactionEnabled(context)) }

    // O1 (v1.0.7): keyed on the sequence number, not on the message
    // text — two fast taps with the same outcome are two distinct
    // sequence values, so each shows its own Toast. The body has no
    // suspension point between show() and clear(), so a newer result
    // restarts the effect instead of interleaving with this clear;
    // the only remaining loss window is two results landing in the
    // same composition frame.
    LaunchedEffect(manualCheckSeq) {
        if (manualCheckResult != null) {
            Toast.makeText(context, manualCheckResult, Toast.LENGTH_LONG).show()
            // Clear it so StateFlow emits again on the next identical
            // result — otherwise a second manual check with the same
            // outcome shows no Toast and the button looks dead (D6).
            onClearManualCheckResult()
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
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(text = "تنقيح الأسرار عند المشاركة", color = CyberTextPrimary, fontSize = 15.sp)
                        Text(
                            text = "يستبدل البريد والتوكنات وكلمات المرور في الروابط وأرقام الهواتف والبطاقات بتسميات قبل التصدير أو النسخ أو المشاركة.",
                            color = CyberTextSecondary, fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = redactSecrets,
                        onCheckedChange = {
                            redactSecrets = it
                            PreferencesManager.setExportRedactionEnabled(context, it)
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
                Spacer(modifier = Modifier.height(4.dp))
                // 345 (v1.0.9): the 100-row cap is visible now — the
                // trim used to delete the oldest crashes silently.
                Text(
                    text = "يُحتفظ بآخر 100 كراش فقط — عند بلوغ الحد يُحذف الأقدم تلقائياً.",
                    color = CyberTextSecondary,
                    fontSize = 13.sp
                )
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
                    enabled = !isCheckingUpdate,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = "فحص يدوي للتحديثات", color = CyberTextPrimary, fontSize = 15.sp)
                    }
                }
                // 307 (v1.0.8): visible progress while the manual
                // check runs — up to 60 s of silence before this
                // looked like a dead button and invited re-taps.
                if (isCheckingUpdate) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = CyberPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = "جارٍ فحص التحديثات…", color = CyberTextSecondary, fontSize = 13.sp)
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
                // 310 (v1.0.8): the number in parentheses is the
                // BUILD number (BuildConfig.VERSION_CODE, read
                // dynamically — no hardcoded number here), not a
                // version — the old "(v7)" read as if 7 were a
                // version. (F6, v1.0.10: the comment used to say
                // "versionCode 9" while the build was already 10.)
                Text(text = "الإصدار ${BuildConfig.VERSION_NAME} (البناء ${BuildConfig.VERSION_CODE})", color = CyberTextSecondary, fontSize = 13.sp)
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

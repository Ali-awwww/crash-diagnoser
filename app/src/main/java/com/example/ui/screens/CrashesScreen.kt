package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.CrashEntity
import com.example.data.CrashExport
import com.example.data.CrashExportEntry
import com.example.data.CrashGroupStats
import com.example.data.CrashMarkdown
import com.example.data.CrashSearch
import com.example.data.CrashSearchItem
import com.example.data.CrashSignature
import com.example.data.PreferencesManager
import com.example.data.SecretRedactor
import com.example.engine.DiagnosisEngine
import com.example.ui.theme.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun CrashesScreen(
    crashes: List<CrashEntity>,
    onCrashClick: (Long) -> Unit,
    // P4 (v1.0.8): export the whole log as a ZIP with device info.
    // Defaults to a no-op so existing callers/tests keep compiling.
    onExportZip: () -> Unit = {}
) {
    val context = LocalContext.current
    // 341 (v1.0.9): text search over the log — app label, package,
    // exception type or message. CrashSearch is the pure, tested
    // filter; the screen only maps entities to its items.
    // 447 (v1.0.10): the rawLog is mapped too, so a class name
    // that only appears inside the stack trace finds its crash.
    var searchQuery by remember { mutableStateOf("") }
    val filteredCrashes = if (searchQuery.isBlank()) {
        crashes
    } else {
        val items = crashes.map {
            CrashSearchItem(it.packageName, it.appLabel, it.exceptionType, it.exceptionMessage, it.rawLog)
        }
        val matched = CrashSearch.filter(items, searchQuery).toSet()
        crashes.filter {
            matched.contains(
                CrashSearchItem(it.packageName, it.appLabel, it.exceptionType, it.exceptionMessage, it.rawLog)
            )
        }
    }

    // 382 + 390 (v1.0.10): per-group occurrence records (written
    // by the service on every crash event) — re-read when the crash
    // list changes, which is when a new occurrence can exist.
    val occurrences = remember(crashes) {
        CrashGroupStats.parse(PreferencesManager.getCrashOccurrences(context))
            .associateBy { it.signature }
    }
    val dayStartMs = remember(crashes) {
        LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
    val nowMs = System.currentTimeMillis()

    // 392 (partial, v1.0.10): copy / save exactly the FILTERED
    // list as the user sees it — as Markdown (ADB Captain's
    // "share the filtered view as a Markdown file"). The exclusion
    // rules part of 392 is parked for v1.0.11 with 388/389.
    fun filteredEntries(): List<CrashExportEntry> = filteredCrashes.map { crash ->
        CrashExportEntry(
            packageName = crash.packageName,
            appLabel = crash.appLabel,
            detectedAt = crash.detectedAt,
            signal = crash.signal,
            exceptionType = crash.exceptionType,
            exceptionMessage = crash.exceptionMessage,
            diagnosisReason = DiagnosisEngine.diagnose(
                crash.exceptionType, crash.exceptionMessage, crash.signal
            ).reasonAr,
            repeatCount = crash.repeatCount,
            rawLog = crash.rawLog
        )
    }

    fun copyFiltered() {
        // B1 fix round (v1.0.10): the filtered copy used to send
        // the raw filtered Markdown — full rawLogs, secrets
        // included — straight to the clipboard with no redact call
        // and no toggle check, although BUILD claimed every exit
        // was redacted. It now runs through the SAME toggle-gated
        // entry point as the ZIP, copy, share and Markdown share.
        val text = SecretRedactor.redactIfEnabled(
            CrashMarkdown.buildFilteredMarkdown(filteredEntries()),
            PreferencesManager.isExportRedactionEnabled(context)
        )
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Filtered crashes", text))
        Toast.makeText(context, "تم نسخ المصفّى (${filteredCrashes.size})", Toast.LENGTH_SHORT).show()
    }

    fun saveFiltered() {
        try {
            // B1 fix round: same as copyFiltered — the saved .md
            // file leaked secrets the same way.
            val text = SecretRedactor.redactIfEnabled(
                CrashMarkdown.buildFilteredMarkdown(filteredEntries()),
                PreferencesManager.isExportRedactionEnabled(context)
            )
            val file = File(context.cacheDir, "crash-diagnoser-filtered-${System.currentTimeMillis()}.md")
            file.writeText(text)
            // N5 (v1.0.11): prune old filtered .md files — every
            // save used to write a new file and nothing ever
            // deleted the old ones (same class as 446, which
            // pruned only ZIPs). The file just written is the
            // newest, so it is never the one deleted.
            CrashExport.pruneOldFilteredMarkdown(context.cacheDir)
            val uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/markdown"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "سجل الأعطال المصفّى")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "حفظ المصفّى في ملف"))
        } catch (e: Exception) {
            Toast.makeText(context, "تعذّر حفظ المصفّى", Toast.LENGTH_LONG).show()
        }
    }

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

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("بحث في السجل (تطبيق / نوع / رسالة / سجل خام)...") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )
        Spacer(modifier = Modifier.height(8.dp))

        // 392: copy / save the filtered list — shown whenever the
        // (possibly filtered) list is non-empty.
        if (filteredCrashes.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { copyFiltered() },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("نسخ المصفّى", color = CyberPrimary)
                }
                OutlinedButton(
                    onClick = { saveFiltered() },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("حفظ المصفّى في ملف", color = CyberPrimary)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (filteredCrashes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (searchQuery.isBlank())
                        "لا كراشات مسجلة بعد — حين يتعطل تطبيق ستراه هنا."
                    else
                        "لا نتائج مطابقة للبحث.",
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
                items(filteredCrashes, key = { it.id }) { crash ->
                    val diagnosis = DiagnosisEngine.diagnose(crash.exceptionType, crash.exceptionMessage, crash.signal)
                    // 382 + 390: the group's counters and badges,
                    // from the recorded occurrences of its signature.
                    val signature = CrashSignature.signature(
                        crash.packageName, crash.exceptionType, crash.rawLog
                    )
                    val occurrence = occurrences[signature]
                    val todayCount = occurrence?.let { CrashGroupStats.countSince(it.times, dayStartMs) } ?: 0
                    val weekCount = occurrence?.let {
                        CrashGroupStats.countSince(it.times, nowMs - CrashGroupStats.KEEP_WINDOW_MS)
                    } ?: 0
                    val isNew = CrashGroupStats.isNew(occurrence, BuildConfig.VERSION_CODE)
                    val isStorm = occurrence?.let { CrashGroupStats.isStorm(it.times, nowMs) } ?: false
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
                                    // 382: "جديد" — first seen in
                                    // the current app build.
                                    if (isNew) {
                                        Surface(
                                            color = CyberSuccess.copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = "جديد",
                                                color = CyberSuccess,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    // 390: storm — 5+ occurrences
                                    // in the last minute.
                                    if (isStorm) {
                                        Surface(
                                            color = CyberError.copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = "عاصفة تكرار!",
                                                color = CyberError,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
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
                            // 382: the day / 7-day counters for
                            // this group (recorded occurrences, not
                            // the 24 h repeatCount). Hidden for rows
                            // with no recorded occurrences (rows
                            // from before v1.0.10).
                            if (occurrence != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "اليوم ×$todayCount · آخر 7 أيام ×$weekCount",
                                    color = CyberTextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

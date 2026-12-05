package com.example.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Markdown share of one crash (item 383, v1.0.10) + the pre-crash
 * lines section (the same item) — pure Kotlin, no Android, so it is
 * unit-testable on the plain JVM.
 *
 * The pre-crash lines are the log lines that ran just BEFORE the
 * crash: [com.example.engine.LogcatParser] keeps the last 30 fed
 * lines in a ring buffer and snapshots them when a crash block
 * opens; [com.example.service.MonitorService] (and the import path
 * in [com.example.ui.MainViewModel]) appends the snapshot to the
 * stored rawLog as a trailing section under [PRE_CRASH_MARKER].
 * The section is appended AFTER the trace on purpose: the signature
 * ([CrashSignature]) only reads the first two `at ` frames, and it
 * stops at the marker, so pre-crash context can never re-split a
 * crash the way a prepended section could.
 *
 * Markdown shape (ready to paste into GitHub / Jira):
 *   # تقرير كراش — <app label>
 *   - التطبيق / الوقت / التشخيص / النوع / الرسالة
 *   ## التتبع (fenced code block)
 *   ## سطور قبل الكراش (fenced code block, or a "none recorded" line)
 */
object CrashMarkdown {
    /** The separator line between a stored trace and its pre-crash
     * context section. [CrashSignature] stops reading frames here. */
    const val PRE_CRASH_MARKER = "--- lines before the crash ---"

    /** Append [lines] to [rawLog] as a trailing pre-crash section.
     * A no-op when the list is empty, so crashes with no context
     * keep their rawLog byte-identical. */
    fun withPreCrashLines(rawLog: String, lines: List<String>): String {
        if (lines.isEmpty()) return rawLog
        return rawLog.trimEnd() + "\n" + PRE_CRASH_MARKER + "\n" + lines.joinToString("\n")
    }

    /** The trace part of a stored rawLog — everything before the
     * pre-crash marker (the whole rawLog when there is no section). */
    fun tracePart(rawLog: String): String =
        rawLog.lineSequence().takeWhile { it.trim() != PRE_CRASH_MARKER }
            .joinToString("\n").trimEnd()

    /** The pre-crash lines of a stored rawLog — everything after the
     * marker, or an empty list when there is no section. */
    fun extractPreCrashLines(rawLog: String): List<String> {
        val lines = rawLog.lines()
        val markerIndex = lines.indexOfFirst { it.trim() == PRE_CRASH_MARKER }
        if (markerIndex < 0) return emptyList()
        return lines.subList(markerIndex + 1, lines.size)
            .filter { it.isNotBlank() }
    }

    /** The shareable Markdown text for one exported crash entry. */
    fun buildMarkdown(crash: CrashExportEntry): String {
        val sdf = SimpleDateFormat("yyyy/MM/dd - HH:mm:ss", Locale.US)
        val preCrash = extractPreCrashLines(crash.rawLog)
        return buildString {
            appendLine("# تقرير كراش — ${crash.appLabel}")
            appendLine()
            appendLine("- التطبيق: ${crash.appLabel} (${crash.packageName})")
            appendLine("- الوقت: ${sdf.format(Date(crash.detectedAt))}")
            appendLine("- التشخيص: ${crash.diagnosisReason}")
            appendLine("- النوع: ${crash.exceptionType}")
            appendLine("- الرسالة: ${crash.exceptionMessage}")
            if (crash.repeatCount > 1) appendLine("- التكرار: ×${crash.repeatCount}")
            appendLine()
            appendLine("## التتبع")
            appendLine("```")
            appendLine(tracePart(crash.rawLog))
            appendLine("```")
            appendLine()
            appendLine("## سطور قبل الكراش")
            if (preCrash.isEmpty()) {
                appendLine("لا توجد سطور محفوظة قبل الكراش.")
            } else {
                appendLine("```")
                preCrash.forEach { appendLine(it) }
                appendLine("```")
            }
        }
    }

    /** Markdown for the FILTERED list as the user sees it (383 +
     * 392, v1.0.10 — ADB Captain's "share the filtered view as a
     * Markdown file"): one per-crash section per filtered crash,
     * newest first. Empty list → a single "no crashes" line. */
    fun buildFilteredMarkdown(crashes: List<CrashExportEntry>): String {
        if (crashes.isEmpty()) return "لا توجد كراشات مطابقة.\n"
        return buildString {
            appendLine("# سجل الكراشات المصفّى (${crashes.size})")
            appendLine()
            for (crash in crashes) {
                append(buildMarkdown(crash))
                appendLine()
                appendLine("---")
                appendLine()
            }
        }
    }

    /** The plain-text share body for ONE crash (435, v1.0.10) — the
     * exact text CrashDetailScreen used to send verbatim. Pure so
     * the redaction of the share path is unit-testable: the test
     * builds this text with a token in the log and asserts
     * [SecretRedactor.redact] removes it. The screen calls
     * `SecretRedactor.redactIfEnabled(shareText(...), toggle)`
     * before copying or sharing (B1 fix round — the one shared
     * toggle-gated entry point), with the same Settings toggle as
     * the ZIP export. */
    fun crashShareText(appLabel: String, reasonAr: String, rawLog: String): String =
        "تطبيق: $appLabel\nالسبب: $reasonAr\n\nالسجل:\n$rawLog"
}

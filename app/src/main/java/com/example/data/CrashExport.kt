package com.example.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * ZIP export of the crash log with device info (P4, v1.0.8) — pure
 * Kotlin over java.util.zip, no Android imports, so it is unit-testable
 * on the plain JVM. The Android side ([com.example.ui.MainViewModel]
 * `exportCrashesAsZip`) collects the [DeviceInfo], maps [CrashEntity]
 * rows to [CrashExportEntry] (diagnosis reason included), calls
 * [buildExportZip], writes the bytes to a cache file and shares them
 * through a FileProvider (no new permission: the file is shared from
 * the app's own cache dir with a one-shot read grant).
 *
 * What device info is included — the minimal set useful in a bug
 * report, decided here and recorded in BUILD-1.0.8.md as the open
 * choice for Ali to extend: manufacturer, model, brand, Android
 * release + SDK level, app version + build number. Deliberately NOT
 * included: any device identifier (no serial, IMEI, Android ID), no
 * user info, no account data. If Ali wants more (e.g. available
 * memory, Shizuku state), the [DeviceInfo] fields are the place.
 *
 * Format: one ZIP with exactly two entries —
 * - `device-info.txt`: one `key: value` line per device field;
 * - `crashes.txt`: one section per crash (newest first, as stored),
 *   or a single "no crashes recorded" line when the list is empty.
 *   The crashes text carries the pre-crash context sections (383)
 *   inside each rawLog, and it is REDACTED by default (381, below).
 * No per-crash files: a single readable text file is what a
 * developer actually opens, and it keeps the export small.
 *
 * 381 (v1.0.10): the crashes text is REDACTED by default before
 * the ZIP is built ([SecretRedactor] — emails, tokens, API keys,
 * passwords in URLs, phone/card numbers become labels). The toggle
 * lives in Settings ([PreferencesManager.isExportRedactionEnabled],
 * default ON) and governs ALL THREE exits (ZIP, copy, share —
 * item 435); turning it off shares the raw log. The stored
 * rawLog is never modified.
 */
data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val brand: String,
    val androidRelease: String,
    val sdkInt: Int,
    val appVersion: String,
    val appBuild: Int
)

data class CrashExportEntry(
    val packageName: String,
    val appLabel: String,
    val detectedAt: Long,
    val signal: String,
    val exceptionType: String,
    val exceptionMessage: String,
    val diagnosisReason: String,
    val repeatCount: Int,
    val rawLog: String
)

object CrashExport {
    fun deviceInfoText(deviceInfo: DeviceInfo): String = buildString {
        appendLine("Manufacturer: ${deviceInfo.manufacturer}")
        appendLine("Model: ${deviceInfo.model}")
        appendLine("Brand: ${deviceInfo.brand}")
        appendLine("Android: ${deviceInfo.androidRelease} (SDK ${deviceInfo.sdkInt})")
        appendLine("App version: ${deviceInfo.appVersion} (build ${deviceInfo.appBuild})")
    }

    fun crashesText(crashes: List<CrashExportEntry>, redact: Boolean = true): String {
        if (crashes.isEmpty()) return "No crashes recorded.\n"
        val sdf = SimpleDateFormat("yyyy/MM/dd - HH:mm:ss", Locale.US)
        val text = buildString {
            for (crash in crashes) {
                appendLine("=".repeat(60))
                appendLine("App: ${crash.appLabel} (${crash.packageName})")
                appendLine("Time: ${sdf.format(Date(crash.detectedAt))}")
                appendLine("Signal: ${crash.signal}")
                appendLine("Exception: ${crash.exceptionType}")
                appendLine("Message: ${crash.exceptionMessage}")
                appendLine("Diagnosis: ${crash.diagnosisReason}")
                if (crash.repeatCount > 1) appendLine("Repeated: ×${crash.repeatCount}")
                appendLine("--- raw log ---")
                appendLine(crash.rawLog)
                appendLine()
            }
        }
        // 381: redact the built text before it leaves the device.
        // Redacting the whole text (not per field) also covers a
        // secret that rides in the exception message itself.
        // B1 fix round: via the one shared toggle-gated entry
        // point, like every other exit.
        return SecretRedactor.redactIfEnabled(text, redact)
    }

    /** 446 (v1.0.10): delete old export ZIPs in [dir], keeping the
     * [keepNewest] most recently modified — every export used to
     * write a new `crash-diagnoser-export-<millis>.zip` and nothing
     * ever deleted the old ones. Returns how many files were
     * deleted. Pure java.io.File work, so it is unit-testable on
     * the plain JVM; the ViewModel calls it right after writing a
     * new export (the file being shared is the newest, so it is
     * never the one deleted).
     * N5 (v1.0.11): generalised with an [extension] parameter
     * (default `.zip`, so the existing call compiles unchanged)
     * so the same policy covers the filtered Markdown files —
     * see [pruneOldFilteredMarkdown]. */
    fun pruneOldExports(
        dir: File,
        prefix: String = "crash-diagnoser-export-",
        keepNewest: Int = 3,
        extension: String = ".zip"
    ): Int {
        val files = dir.listFiles { f ->
            f.isFile && f.name.startsWith(prefix) && f.name.endsWith(extension)
        }?.sortedByDescending { it.lastModified() } ?: return 0
        var deleted = 0
        for (file in files.drop(keepNewest)) {
            if (file.delete()) deleted++
        }
        return deleted
    }

    /** N5 (v1.0.11): delete old filtered Markdown files in [dir],
     * keeping the [keepNewest] most recently modified — every
     * filtered save writes a new
     * `crash-diagnoser-filtered-<millis>.md` and nothing ever
     * deleted the old ones (same class as 446, which pruned only
     * ZIPs). Same keep-newest-3 policy as the ZIPs: one visible
     * policy, not two numbers to remember. `CrashesScreen`
     * calls it right after writing a new filtered file (the file
     * just written is the newest, so it is never the one
     * deleted). The extension filter matters: a `.zip` file
     * carrying the filtered prefix is untouched. */
    fun pruneOldFilteredMarkdown(dir: File, keepNewest: Int = 3): Int =
        pruneOldExports(dir, prefix = "crash-diagnoser-filtered-", keepNewest = keepNewest, extension = ".md")

    /** Builds the export ZIP in memory. The caller writes the bytes
     * wherever the share mechanism needs them (cache dir). */
    fun buildExportZip(
        crashes: List<CrashExportEntry>,
        deviceInfo: DeviceInfo,
        redact: Boolean = true
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("device-info.txt"))
            zip.write(deviceInfoText(deviceInfo).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("crashes.txt"))
            zip.write(crashesText(crashes, redact).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return out.toByteArray()
    }
}

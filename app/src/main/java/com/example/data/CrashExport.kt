package com.example.data

import java.io.ByteArrayOutputStream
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
 * No per-crash files: a single readable text file is what a
 * developer actually opens, and it keeps the export small.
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

    fun crashesText(crashes: List<CrashExportEntry>): String {
        if (crashes.isEmpty()) return "No crashes recorded.\n"
        val sdf = SimpleDateFormat("yyyy/MM/dd - HH:mm:ss", Locale.US)
        return buildString {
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
    }

    /** Builds the export ZIP in memory. The caller writes the bytes
     * wherever the share mechanism needs them (cache dir). */
    fun buildExportZip(crashes: List<CrashExportEntry>, deviceInfo: DeviceInfo): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("device-info.txt"))
            zip.write(deviceInfoText(deviceInfo).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("crashes.txt"))
            zip.write(crashesText(crashes).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return out.toByteArray()
    }
}

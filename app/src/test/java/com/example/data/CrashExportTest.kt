package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Plain-JUnit tests for [CrashExport] (P4) — the pure ZIP builder.
 * Reads the produced bytes back with [ZipInputStream] and asserts
 * the entries and their contents. The Android share path
 * (FileProvider + chooser) is not testable here; CI proves it
 * compiles, and the device proves the share sheet opens.
 */
class CrashExportTest {

    private val device = DeviceInfo(
        manufacturer = "Infinix",
        model = "Hot 50",
        brand = "Infinix",
        androidRelease = "14",
        sdkInt = 34,
        appVersion = "1.0.8",
        appBuild = 9
    )

    private fun entry(name: String) = CrashExportEntry(
        packageName = "com.example.app",
        appLabel = "Example",
        detectedAt = 1_700_000_000_000L,
        signal = "FATAL_EXC",
        exceptionType = "java.lang.NullPointerException",
        exceptionMessage = "nothing here",
        diagnosisReason = "خلل داخل التطبيق",
        repeatCount = 3,
        rawLog = "FATAL EXCEPTION: main\njava.lang.NullPointerException: nothing here"
    )

    private fun readZip(bytes: ByteArray): Map<String, String> {
        val out = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                out[e.name] = zip.readBytes().toString(Charsets.UTF_8)
                e = zip.nextEntry
            }
        }
        return out
    }

    @Test
    fun `zip has device info and crashes entries`() {
        val entries = readZip(CrashExport.buildExportZip(listOf(entry("x")), device))
        assertEquals(setOf("device-info.txt", "crashes.txt"), entries.keys)
        val info = entries.getValue("device-info.txt")
        assertTrue(info.contains("Infinix"))
        assertTrue(info.contains("Hot 50"))
        assertTrue(info.contains("Android: 14 (SDK 34)"))
        assertTrue(info.contains("App version: 1.0.8 (build 9)"))
        // No device identifier of any kind in the export.
        assertFalse(info.contains("serial", ignoreCase = true))
        assertFalse(info.contains("imei", ignoreCase = true))
    }

    @Test
    fun `crash entry contains the full record`() {
        val entries = readZip(CrashExport.buildExportZip(listOf(entry("x")), device))
        val text = entries.getValue("crashes.txt")
        assertTrue(text.contains("Example (com.example.app)"))
        assertTrue(text.contains("FATAL_EXC"))
        assertTrue(text.contains("java.lang.NullPointerException"))
        assertTrue(text.contains("nothing here"))
        assertTrue(text.contains("خلل داخل التطبيق"))
        assertTrue(text.contains("×3"))
        assertTrue(text.contains("FATAL EXCEPTION: main"))
    }

    @Test
    fun `empty crash list still exports device info`() {
        val entries = readZip(CrashExport.buildExportZip(emptyList(), device))
        assertEquals(setOf("device-info.txt", "crashes.txt"), entries.keys)
        assertTrue(entries.getValue("crashes.txt").contains("No crashes recorded"))
    }

    @Test
    fun `two crashes both appear in order`() {
        val first = entry("a").copy(packageName = "com.aaa.app", appLabel = "AAA")
        val second = entry("b").copy(packageName = "com.bbb.app", appLabel = "BBB")
        val text = readZip(CrashExport.buildExportZip(listOf(first, second), device))
            .getValue("crashes.txt")
        assertTrue(text.contains("AAA (com.aaa.app)"))
        assertTrue(text.contains("BBB (com.bbb.app)"))
        assertTrue(text.indexOf("AAA") < text.indexOf("BBB"))
    }

    // ---- v1.0.10: 381 — redaction before the ZIP is built ----

    @Test
    fun `381 zip is redacted by default`() {
        val secret = entry("x").copy(
            rawLog = "FATAL EXCEPTION: main\n" +
                "GET https://api.example.com/?token=SECRET_TOKEN_123\n" +
                "contact ali@example.com"
        )
        val entries = readZip(CrashExport.buildExportZip(listOf(secret), device))
        assertEquals(setOf("device-info.txt", "crashes.txt"), entries.keys)
        val text = entries.getValue("crashes.txt")
        assertTrue(text.contains("token=<redacted-token>"))
        assertTrue(text.contains("<redacted-email>"))
        assertFalse(text.contains("SECRET_TOKEN_123"))
        assertFalse(text.contains("ali@example.com"))
    }

    @Test
    fun `381 toggle off shares the raw log`() {
        val secret = entry("x").copy(
            rawLog = "GET https://api.example.com/?token=SECRET_TOKEN_123"
        )
        val text = readZip(
            CrashExport.buildExportZip(listOf(secret), device, redact = false)
        ).getValue("crashes.txt")
        assertTrue(text.contains("token=SECRET_TOKEN_123"))
        assertFalse(text.contains("<redacted-token>"))
    }

    // ---- v1.0.10: 446 — old exports are pruned ----

    @Test
    fun `446 pruneOldExports keeps the three newest and deletes the rest`() {
        val dir = File(
            System.getProperty("java.io.tmpdir"),
            "crash-diagnoser-prune-${System.nanoTime()}"
        )
        dir.mkdirs()
        try {
            for (i in 1..5) {
                val f = File(dir, "crash-diagnoser-export-$i.zip")
                f.writeText("zip $i")
                f.setLastModified(1_700_000_000_000L + i * 1000)
            }
            File(dir, "other-file.zip").writeText("keep me")
            assertEquals(2, CrashExport.pruneOldExports(dir))
            assertFalse(File(dir, "crash-diagnoser-export-1.zip").exists())
            assertFalse(File(dir, "crash-diagnoser-export-2.zip").exists())
            assertTrue(File(dir, "crash-diagnoser-export-3.zip").exists())
            assertTrue(File(dir, "crash-diagnoser-export-5.zip").exists())
            assertTrue(File(dir, "other-file.zip").exists())
        } finally {
            dir.listFiles()?.forEach { it.delete() }
            dir.delete()
        }
    }
}

package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [DiagnosisEngine] — pure Kotlin, no Android.
 * Covers the v1.0.8 network + display branches (item 312, keys
 * 20–24) and pins the existing keys so a new branch cannot silently
 * steal an old exception type (branch order matters: the new
 * branches sit before the generic RuntimeException fallback, key 13).
 */
class DiagnosisEngineTest {

    @Test
    fun `unknown host without resolve message is key 20 server wording`() {
        val result = DiagnosisEngine.diagnose(
            "java.net.UnknownHostException", "Unable to resolve host \"example.com\"", "FATAL_EXC"
        )
        assertEquals(20, result.key)
        assertTrue(result.reasonAr.contains("الإنترنت"))
    }

    @Test
    fun `connect exception is key 20`() {
        val result = DiagnosisEngine.diagnose(
            "java.net.ConnectException", "Connection refused", "FATAL_EXC"
        )
        assertEquals(20, result.key)
        assertTrue(result.reasonAr.contains("الخادم"))
    }

    @Test
    fun `unknown host without a message still diagnoses`() {
        // The message only refines the wording; an empty message must
        // not fall through to the generic fallback (key 18).
        val result = DiagnosisEngine.diagnose(
            "java.net.UnknownHostException", "", "FATAL_EXC"
        )
        assertEquals(20, result.key)
    }

    @Test
    fun `socket timeout is key 21`() {
        val result = DiagnosisEngine.diagnose(
            "java.net.SocketTimeoutException", "timeout", "FATAL_EXC"
        )
        assertEquals(21, result.key)
        assertTrue(result.reasonAr.contains("مهلة"))
    }

    @Test
    fun `resources not found is key 22`() {
        val result = DiagnosisEngine.diagnose(
            "android.content.res.Resources\$NotFoundException", "Resource ID #0x7f010001", "FATAL_EXC"
        )
        assertEquals(22, result.key)
        assertTrue(result.reasonAr.contains("عرض الشاشة"))
    }

    @Test
    fun `inflate exception is key 22`() {
        val result = DiagnosisEngine.diagnose(
            "android.view.InflateException", "Binary XML file line #10", "FATAL_EXC"
        )
        assertEquals(22, result.key)
    }

    @Test
    fun `concurrent modification is key 23`() {
        val result = DiagnosisEngine.diagnose(
            "java.util.ConcurrentModificationException", "", "FATAL_EXC"
        )
        assertEquals(23, result.key)
    }

    @Test
    fun `called from wrong thread is key 24`() {
        val result = DiagnosisEngine.diagnose(
            "android.view.ViewRootImpl\$CalledFromWrongThreadException",
            "Only the original thread that created a view hierarchy can touch its views.",
            "FATAL_EXC"
        )
        assertEquals(24, result.key)
    }

    @Test
    fun `new keys do not collide with existing keys`() {
        // Keys in use before v1.0.8: 1–19 (13/18 are fallbacks, 16/17/19
        // are signal branches). The new keys must be exactly 20–24.
        val keys = listOf(
            DiagnosisEngine.diagnose("java.net.UnknownHostException", "", "FATAL_EXC").key,
            DiagnosisEngine.diagnose("java.net.SocketTimeoutException", "", "FATAL_EXC").key,
            DiagnosisEngine.diagnose("android.view.InflateException", "", "FATAL_EXC").key,
            DiagnosisEngine.diagnose("java.util.ConcurrentModificationException", "", "FATAL_EXC").key,
            DiagnosisEngine.diagnose("android.view.ViewRootImpl\$CalledFromWrongThreadException", "", "FATAL_EXC").key
        )
        assertEquals(listOf(20, 21, 22, 23, 24), keys)
        assertEquals(5, keys.toSet().size)
    }

    @Test
    fun `existing keys are unchanged`() {
        assertEquals(1, DiagnosisEngine.diagnose("java.lang.NullPointerException", "", "FATAL_EXC").key)
        assertEquals(2, DiagnosisEngine.diagnose("java.lang.OutOfMemoryError", "", "FATAL_EXC").key)
        assertEquals(15, DiagnosisEngine.diagnose("android.os.NetworkOnMainThreadException", "", "FATAL_EXC").key)
        assertEquals(19, DiagnosisEngine.diagnose("ApplicationNotResponding", "", "ANR").key)
        assertEquals(17, DiagnosisEngine.diagnose("ProcessHasDied", "", "HAS_DIED").key)
        assertEquals(16, DiagnosisEngine.diagnose("NativeCrash (SIGSEGV/SIGABRT)", "", "NATIVE").key)
        // A network exception must not be swallowed by the generic
        // RuntimeException branch (key 13) that follows the new ones.
        assertEquals(13, DiagnosisEngine.diagnose("java.lang.RuntimeException", "", "FATAL_EXC").key)
        assertEquals(18, DiagnosisEngine.diagnose("com.example.SomeOddException", "", "FATAL_EXC").key)
    }

    // ---- v1.0.9: 354 — neutral wording when the message is blank ----

    @Test
    fun `unknown host with blank message is neutral not refused`() {
        val result = DiagnosisEngine.diagnose(
            "java.net.UnknownHostException", "", "FATAL_EXC"
        )
        assertEquals(20, result.key)
        assertTrue(result.reasonAr.contains("غير واضح"))
        assertTrue(!result.reasonAr.contains("رفض"))
    }

    @Test
    fun `connect exception with whitespace-only message is neutral`() {
        val result = DiagnosisEngine.diagnose(
            "java.net.ConnectException", "   ", "FATAL_EXC"
        )
        assertEquals(20, result.key)
        assertTrue(result.reasonAr.contains("غير واضح"))
    }

    @Test
    fun `connect exception with a real refused message keeps the refused wording`() {
        val result = DiagnosisEngine.diagnose(
            "java.net.ConnectException", "Connection refused", "FATAL_EXC"
        )
        assertEquals(20, result.key)
        assertTrue(result.reasonAr.contains("رفض الاتصال"))
    }

}

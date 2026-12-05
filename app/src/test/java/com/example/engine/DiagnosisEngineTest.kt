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

    // ---- v1.0.10: 385 — the remaining D18 keys (27–31) ----

    @Test
    fun `class cast is key 27`() {
        val result = DiagnosisEngine.diagnose(
            "java.lang.ClassCastException", "cannot be cast", "FATAL_EXC"
        )
        assertEquals(27, result.key)
        assertTrue(result.reasonAr.contains("خلط"))
    }

    @Test
    fun `number format is key 28`() {
        val result = DiagnosisEngine.diagnose(
            "java.lang.NumberFormatException", "For input string", "FATAL_EXC"
        )
        assertEquals(28, result.key)
        assertTrue(result.reasonAr.contains("رقم"))
    }

    @Test
    fun `file not found is key 29`() {
        val result = DiagnosisEngine.diagnose(
            "java.io.FileNotFoundException", "/sdcard/x.txt: open failed", "FATAL_EXC"
        )
        assertEquals(29, result.key)
        assertTrue(result.reasonAr.contains("ملف"))
    }

    @Test
    fun `plain io exception is key 29 too`() {
        val result = DiagnosisEngine.diagnose(
            "java.io.IOException", "read failed", "FATAL_EXC"
        )
        assertEquals(29, result.key)
    }

    @Test
    fun `dead object is key 30`() {
        val result = DiagnosisEngine.diagnose(
            "android.os.DeadObjectException", "Transaction failed", "FATAL_EXC"
        )
        assertEquals(30, result.key)
        assertTrue(result.reasonAr.contains("خدمة نظام"))
    }

    @Test
    fun `bad token is key 31`() {
        val result = DiagnosisEngine.diagnose(
            "android.view.WindowManager\$BadTokenException",
            "Unable to add window", "FATAL_EXC"
        )
        assertEquals(31, result.key)
        assertTrue(result.reasonAr.contains("نافذة"))
    }

    @Test
    fun `new 385 keys do not collide`() {
        // The 385 keys must be exactly 27–31.
        val keys = listOf(
            DiagnosisEngine.diagnose("java.lang.ClassCastException", "", "FATAL_EXC").key,
            DiagnosisEngine.diagnose("java.lang.NumberFormatException", "", "FATAL_EXC").key,
            DiagnosisEngine.diagnose("java.io.FileNotFoundException", "", "FATAL_EXC").key,
            DiagnosisEngine.diagnose("android.os.DeadObjectException", "", "FATAL_EXC").key,
            DiagnosisEngine.diagnose("android.view.WindowManager\$BadTokenException", "", "FATAL_EXC").key
        )
        assertEquals(listOf(27, 28, 29, 30, 31), keys)
        assertEquals(5, keys.toSet().size)
    }

    @Test
    fun `385 keys are not swallowed by the generic branch`() {
        // A ClassCastException must not fall through to key 13.
        assertEquals(13, DiagnosisEngine.diagnose("java.lang.RuntimeException", "", "FATAL_EXC").key)
        assertEquals(27, DiagnosisEngine.diagnose("java.lang.ClassCastException", "", "FATAL_EXC").key)
    }

    // ---- v1.0.10: 384 — memory pressure (25) and loops/storms (26),
    // and 390 — StrictMode (32). All three are message/type-pattern
    // branches; see DiagnosisEngine for the honest scope. ----

    @Test
    fun `allocation failure message is key 25 not generic`() {
        // The TYPE is a plain RuntimeException — only the message
        // carries the memory evidence, and key 25 must catch it
        // before the generic branch (13).
        val result = DiagnosisEngine.diagnose(
            "java.lang.RuntimeException",
            "Failed to allocate a 123456 byte allocation with 23456 free bytes",
            "FATAL_EXC"
        )
        assertEquals(25, result.key)
        assertTrue(result.reasonAr.contains("الذاكرة"))
    }

    @Test
    fun `gc thrashing message is key 25`() {
        val result = DiagnosisEngine.diagnose(
            "java.lang.RuntimeException", "WaitForConcurrentGC blocked for 12000ms", "FATAL_EXC"
        )
        assertEquals(25, result.key)
    }

    @Test
    fun `out of memory type stays key 2 not 25`() {
        // Key 25 must not steal a real OutOfMemoryError from key 2:
        // the type branch comes first in the when.
        val result = DiagnosisEngine.diagnose(
            "java.lang.OutOfMemoryError", "Failed to allocate a 123456 byte allocation", "FATAL_EXC"
        )
        assertEquals(2, result.key)
    }

    @Test
    fun `infinite loop message is key 26`() {
        val result = DiagnosisEngine.diagnose(
            "java.lang.RuntimeException", "Infinite loop detected in retry handler", "FATAL_EXC"
        )
        assertEquals(26, result.key)
        assertTrue(result.reasonAr.contains("حلقة"))
    }

    @Test
    fun `retry storm message is key 26`() {
        val result = DiagnosisEngine.diagnose(
            "java.lang.RuntimeException", "Too many retries — giving up after 50 attempts", "FATAL_EXC"
        )
        assertEquals(26, result.key)
    }

    @Test
    fun `strictmode disk violation is key 32`() {
        val result = DiagnosisEngine.diagnose(
            "android.os.strictmode.DiskReadViolation", "policy violation", "FATAL_EXC"
        )
        assertEquals(32, result.key)
        assertTrue(result.reasonAr.contains("StrictMode"))
    }

    @Test
    fun `strictmode network violation is key 32`() {
        val result = DiagnosisEngine.diagnose(
            "android.os.strictmode.NetworkViolation", "policy violation", "FATAL_EXC"
        )
        assertEquals(32, result.key)
    }

    // ---- v1.0.11: N3 — key 32 fires on StrictMode only ----

    @Test
    fun `N3 constraint violation exception is not key 32`() {
        // The defect N3 fixes: key 32 fired on ANY type
        // containing "violation", so javax.validation's
        // ConstraintViolationException was misdiagnosed as a
        // StrictMode violation. It contains neither
        // "strictmode" nor "runtimeexception", so it falls to
        // the unknown-cause branch (key 18) — NOT key 13,
        // which needs the literal "runtimeexception" in the
        // type name. The point pinned here is: not 32.
        val result = DiagnosisEngine.diagnose(
            "javax.validation.ConstraintViolationException",
            "validation failed", "FATAL_EXC"
        )
        assertEquals(18, result.key)
    }

    @Test
    fun `N3 strictmode instance count violation is key 32`() {
        // A true positive of a third StrictMode shape: every
        // android.os.strictmode.*Violation contains "strictmode"
        // in its package, so dropping the `violation` clause
        // loses no true positive.
        val result = DiagnosisEngine.diagnose(
            "android.os.strictmode.InstanceCountViolation", "", "FATAL_EXC"
        )
        assertEquals(32, result.key)
        assertTrue(result.reasonAr.contains("StrictMode"))
    }

    @Test
    fun `new 384 and 390 keys do not collide`() {
        val keys = listOf(
            DiagnosisEngine.diagnose("java.lang.RuntimeException", "Failed to allocate", "FATAL_EXC").key,
            DiagnosisEngine.diagnose("java.lang.RuntimeException", "Infinite loop detected", "FATAL_EXC").key,
            DiagnosisEngine.diagnose("android.os.strictmode.DiskReadViolation", "", "FATAL_EXC").key
        )
        assertEquals(listOf(25, 26, 32), keys)
        assertEquals(3, keys.toSet().size)
    }

}

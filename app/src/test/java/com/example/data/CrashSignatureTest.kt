package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [CrashSignature] (item 339) — the grouping
 * key is package + exception type + the first two `at ` frames of
 * the raw trace. The service applies it ([MonitorService] picks the
 * recent same-type row whose signature matches); what is pinned here
 * is the key itself, so a change to the frame rule fails loudly
 * instead of silently re-merging or re-splitting crashes.
 */
class CrashSignatureTest {

    private fun trace(vararg frames: String): String =
        "12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main\n" +
            "12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678\n" +
            "12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.NullPointerException: boom\n" +
            frames.joinToString("\n") { "12-03 10:00:00.000  1234  1234 E AndroidRuntime:   at $it" }

    @Test
    fun `same crash twice has the same signature`() {
        val raw = trace("com.example.app.Main.onCreate(Main.java:10)", "com.example.app.Helper.doIt(Helper.java:3)")
        assertEquals(
            CrashSignature.signature("com.example.app", "java.lang.NullPointerException", raw),
            CrashSignature.signature("com.example.app", "java.lang.NullPointerException", raw)
        )
    }

    @Test
    fun `different first frames are different crashes`() {
        // Same package + same type, but the crash site differs — the
        // exact false merge the old package+type key made.
        val a = trace("com.example.app.Main.onCreate(Main.java:10)", "com.example.app.Helper.doIt(Helper.java:3)")
        val b = trace("com.example.app.Main.onResume(Main.java:42)", "com.example.app.Helper.doIt(Helper.java:3)")
        assertFalse(
            CrashSignature.isSameCrash(
                "com.example.app", "java.lang.NullPointerException", a,
                "com.example.app", "java.lang.NullPointerException", b
            )
        )
    }

    @Test
    fun `only the first two frames matter`() {
        // A longer tail (different path after the crash site) does
        // not split the crash — the first two frames are the site.
        val a = trace(
            "com.example.app.Main.onCreate(Main.java:10)",
            "com.example.app.Helper.doIt(Helper.java:3)",
            "com.example.app.Deep.tail(Tail.java:99)"
        )
        val b = trace(
            "com.example.app.Main.onCreate(Main.java:10)",
            "com.example.app.Helper.doIt(Helper.java:3)"
        )
        assertTrue(
            CrashSignature.isSameCrash(
                "com.example.app", "java.lang.NullPointerException", a,
                "com.example.app", "java.lang.NullPointerException", b
            )
        )
    }

    @Test
    fun `different package or type never matches`() {
        val raw = trace("com.example.app.Main.onCreate(Main.java:10)")
        assertFalse(
            CrashSignature.isSameCrash(
                "com.other.app", "java.lang.NullPointerException", raw,
                "com.example.app", "java.lang.NullPointerException", raw
            )
        )
        assertFalse(
            CrashSignature.isSameCrash(
                "com.example.app", "java.lang.IllegalStateException", raw,
                "com.example.app", "java.lang.NullPointerException", raw
            )
        )
    }

    @Test
    fun `trace without at frames groups on package plus type`() {
        // A bare has-died / native log has no frames — there is
        // nothing more specific to group on, so the key degrades to
        // package + type rather than failing.
        val raw = "12-03 10:00:00.000  1234  1234 I ActivityManager: Process com.example.app (pid 5678) has died: fore TOP"
        assertEquals(
            "com.example.app|ProcessHasDied|",
            CrashSignature.signature("com.example.app", "ProcessHasDied", raw)
        )
        assertTrue(
            CrashSignature.isSameCrash(
                "com.example.app", "ProcessHasDied", raw,
                "com.example.app", "ProcessHasDied", raw
            )
        )
    }

    // ---- v1.0.10: F1 — line numbers are stripped from the signature ----

    @Test
    fun `F1 same crash one line apart is one signature`() {
        // The defect F1 fixes: Main.java:10 vs :11 (one-line shift
        // after an app update) used to split one crash into two rows.
        val a = trace("com.example.app.Main.onCreate(Main.java:10)", "com.example.app.Helper.doIt(Helper.java:3)")
        val b = trace("com.example.app.Main.onCreate(Main.java:11)", "com.example.app.Helper.doIt(Helper.java:3)")
        assertEquals(
            CrashSignature.signature("com.example.app", "java.lang.NullPointerException", a),
            CrashSignature.signature("com.example.app", "java.lang.NullPointerException", b)
        )
        assertTrue(
            CrashSignature.isSameCrash(
                "com.example.app", "java.lang.NullPointerException", a,
                "com.example.app", "java.lang.NullPointerException", b
            )
        )
    }

    @Test
    fun `F1 signature shape has no line numbers`() {
        val raw = trace("com.example.app.Main.onCreate(Main.java:10)", "com.example.app.Helper.doIt(Helper.java:3)")
        assertEquals(
            "com.example.app|java.lang.NullPointerException|" +
                "com.example.app.Main.onCreate(Main.java);" +
                "com.example.app.Helper.doIt(Helper.java)",
            CrashSignature.signature("com.example.app", "java.lang.NullPointerException", raw)
        )
    }

    @Test
    fun `F1 frame without a line number equals the same frame with one`() {
        val withNumber = trace("com.example.app.Main.onCreate(Main.java:10)")
        val withoutNumber = trace("com.example.app.Main.onCreate(Main.java)")
        assertEquals(
            CrashSignature.signature("com.example.app", "java.lang.NullPointerException", withNumber),
            CrashSignature.signature("com.example.app", "java.lang.NullPointerException", withoutNumber)
        )
    }

    @Test
    fun `F1 native frame is left untouched`() {
        val raw = trace("com.example.app.Main.run(Native Method)")
        assertTrue(
            CrashSignature.signature("com.example.app", "java.lang.RuntimeException", raw)
                .contains("com.example.app.Main.run(Native Method)")
        )
    }

    @Test
    fun `F1 malformed frame does not crash and groups deterministically`() {
        val raw = trace("(weird")
        val first = CrashSignature.signature("com.example.app", "java.lang.RuntimeException", raw)
        val second = CrashSignature.signature("com.example.app", "java.lang.RuntimeException", raw)
        assertEquals(first, second)
        assertTrue(first.startsWith("com.example.app|java.lang.RuntimeException|"))
    }

    // ---- v1.0.10: 439 — unknown-package rows carry a trace hash ----

    @Test
    fun `439 different unknown traces have different signatures`() {
        // The real 439 case: two apps crash in the SAME shared
        // library, so their first two frames are identical — only
        // the hash of the FULL trace can tell them apart.
        val sharedHead = trace("com.shared.Lib.crash(Lib.java:10)", "com.shared.Lib.helper(Lib.java:2)")
        val tail = "\n12-03 10:00:00.000  1234  1234 E AndroidRuntime:   at com.different.Tail.run(Tail.java:9)"
        val a = sharedHead
        val b = sharedHead + tail
        val sigA = CrashSignature.signature("unknown.app", "java.lang.RuntimeException", a)
        val sigB = CrashSignature.signature("unknown.app", "java.lang.RuntimeException", b)
        assertFalse(sigA == sigB)
        assertTrue(sigA.contains("|h"))
        assertTrue(sigB.contains("|h"))
    }

    @Test
    fun `439 same unknown trace twice is one signature`() {
        val raw = trace("com.shared.Lib.crash(Lib.java:10)")
        assertEquals(
            CrashSignature.signature("unknown.app", "java.lang.RuntimeException", raw),
            CrashSignature.signature("unknown.app", "java.lang.RuntimeException", raw)
        )
    }

    @Test
    fun `439 known package has no hash suffix`() {
        val raw = trace("com.example.app.Main.onCreate(Main.java:10)")
        val sig = CrashSignature.signature("com.example.app", "java.lang.NullPointerException", raw)
        assertFalse(sig.contains("|h"))
    }

    // ---- v1.0.11: N1 — 439 hash must not include threadtime/PIDs ----

    private fun traceAt(prefix: String, vararg frames: String): String =
        "$prefix E AndroidRuntime: FATAL EXCEPTION: main\n" +
            "$prefix E AndroidRuntime: Process: com.example.app, PID: 5678\n" +
            "$prefix E AndroidRuntime: java.lang.RuntimeException: boom\n" +
            frames.joinToString("\n") { "$prefix E AndroidRuntime:   at $it" }

    @Test
    fun `N1 same unknown crash at a different time and pid is one signature`() {
        // The defect N1 fixes: the 439 hash was over the FULL
        // stored lines, so the date/time/PID/TID prefix survived
        // and the same unknown crash at a different time hashed
        // differently and opened a new row.
        val frames = arrayOf(
            "com.shared.Lib.crash(Lib.java:10)",
            "com.shared.Lib.helper(Lib.java:2)"
        )
        val a = traceAt("12-03 10:00:00.000  1234  1234", *frames)
        val b = traceAt("12-04 23:59:59.999  9876  5432", *frames)
        assertEquals(
            CrashSignature.signature("unknown.app", "java.lang.RuntimeException", a),
            CrashSignature.signature("unknown.app", "java.lang.RuntimeException", b)
        )
    }

    @Test
    fun `N1 unknown traces differing only in the third frame have different signatures`() {
        // The hash input must include ALL frames, not just the
        // first two — the base already uses the first two, so
        // hashing only those would add nothing over the base and
        // would silently re-merge the 439 case.
        val head = arrayOf(
            "com.shared.Lib.crash(Lib.java:10)",
            "com.shared.Lib.helper(Lib.java:2)"
        )
        val a = trace(*head, "com.example.app.Deep.one(One.java:1)")
        val b = trace(*head, "com.example.app.Deep.two(Two.java:2)")
        assertFalse(
            CrashSignature.isSameCrash(
                "unknown.app", "java.lang.RuntimeException", a,
                "unknown.app", "java.lang.RuntimeException", b
            )
        )
    }

    @Test
    fun `N1 known package same crash at a different time is one signature without a hash`() {
        val frames = arrayOf(
            "com.example.app.Main.onCreate(Main.java:10)",
            "com.example.app.Helper.doIt(Helper.java:3)"
        )
        val a = traceAt("12-03 10:00:00.000  1234  1234", *frames)
        val b = traceAt("12-04 23:59:59.999  9876  5432", *frames)
        val sigA = CrashSignature.signature("com.example.app", "java.lang.NullPointerException", a)
        val sigB = CrashSignature.signature("com.example.app", "java.lang.NullPointerException", b)
        assertEquals(sigA, sigB)
        assertFalse(sigA.contains("|h"))
    }
}

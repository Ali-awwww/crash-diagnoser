package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [LogcatParser] — no Robolectric, no Android: the
 * parser is pure Kotlin over System.currentTimeMillis(), so it runs on
 * the plain JVM. ANR lines are synthetic, in threadtime shape
 * ("<date> <pid> <tid> E ActivityManager: ..."); the 2-second block
 * timeout never fires inside a test because lines are fed back-to-back.
 *
 * What this proves: an "ANR in <pkg>" line is detected as its own
 * crash signal (ANR, not FATAL_EXC), the "Reason:" line that follows
 * it is captured as the message, noise is ignored, and the pre-existing
 * FATAL_EXC / HAS_DIED paths still work after the ANR block was added.
 * Since v1.0.7 the Reason: line also really arrives in per-app mode:
 * LogcatLineFilter's ANR follow-through window (E2) passes it, so
 * the "ANR with reason" test below feeds the sequence the device
 * actually delivers. What it cannot prove: the exact "ANR in" line
 * shape on a real device (Infinix/XOS) — that needs Ali's on-device
 * test. E1/E3 tests below cover the FATAL terminator and the
 * has-died flush.
 */
class LogcatParserTest {

    private fun anrLine(pkg: String): String =
        "12-03 10:00:00.000  1234  1234 E ActivityManager: ANR in $pkg"

    private fun reasonLine(reason: String): String =
        "12-03 10:00:01.000  1234  1234 E ActivityManager: Reason: $reason"

    @Test
    fun `anr line alone is an ANR crash`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine(anrLine("com.example.app")))
        // A blank line ends the short ANR block.
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("com.example.app", crash!!.packageName)
        assertEquals("ANR", crash.signal)
        assertEquals("ApplicationNotResponding", crash.exceptionType)
        assertEquals("Application not responding", crash.exceptionMessage)
        assertTrue(crash.rawLog.contains("ANR in com.example.app"))
    }

    @Test
    fun `anr with reason line captures the reason`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine(anrLine("com.example.app")))
        assertNull(parser.feedLine("12-03 10:00:00.500  1234  1234 E ActivityManager: PID: 5678"))
        // The Reason line flushes the block immediately with the reason.
        val crash = parser.feedLine(
            reasonLine("Input dispatching timed out (com.example.app/com.example.app.MainActivity)")
        )
        assertNotNull(crash)
        assertEquals("com.example.app", crash!!.packageName)
        assertEquals("ANR", crash.signal)
        assertEquals("ApplicationNotResponding", crash.exceptionType)
        assertTrue(crash.exceptionMessage.contains("Input dispatching timed out"))
        assertTrue(crash.rawLog.contains("ANR in com.example.app"))
    }

    @Test
    fun `anr line with activity suffix parses the package`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine(anrLine("com.example.app (com.example.app/.MainActivity)")))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("com.example.app", crash!!.packageName)
        assertEquals("ANR", crash.signal)
    }

    @Test
    fun `non-anr noise is ignored`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 I ActivityManager: Start proc com.example.app"))
        // "ANR" without "in <pkg>" is not an event.
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 I SomeApp: ANR happened somewhere"))
        // "ANR in" from a non-ActivityManager tag is not an event.
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E SomeApp: ANR in com.example.app"))
        // "ANR in" with no package is not an event.
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E ActivityManager: ANR in"))
        assertNull(parser.flush())
    }

    @Test
    fun `fatal exception still detected after an ANR`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine(anrLine("com.example.app")))
        assertNotNull(parser.feedLine(""))
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: java.lang.NullPointerException: nothing here"))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("com.example.app", crash!!.packageName)
        assertEquals("FATAL_EXC", crash.signal)
        assertEquals("java.lang.NullPointerException", crash.exceptionType)
    }

    @Test
    fun `fatal exception block still works`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("com.example.app", crash!!.packageName)
        assertEquals("FATAL_EXC", crash.signal)
        assertEquals("java.lang.RuntimeException", crash.exceptionType)
    }

    @Test
    fun `has-died line still works`() {
        val parser = LogcatParser()
        val crash = parser.feedLine(
            "12-03 10:00:00.000  1234  1234 I ActivityManager: Process com.example.app (pid 5678) has died: fore TOP"
        )
        assertNotNull(crash)
        assertEquals("com.example.app", crash!!.packageName)
        assertEquals("HAS_DIED", crash.signal)
        assertEquals("ProcessHasDied", crash.exceptionType)
    }

    @Test
    fun `anr diagnosis is the ANR one not the fallback`() {
        val diagnosis = DiagnosisEngine.diagnose(
            "ApplicationNotResponding",
            "Input dispatching timed out",
            "ANR"
        )
        assertEquals(19, diagnosis.key)
        assertEquals("مؤكد", diagnosis.confidence)
        assertTrue(diagnosis.reasonAr.contains("توقّف عن الاستجابة"))
    }

    // ---- v1.0.7: E1 — a real terminator for the FATAL block ----

    @Test
    fun `fatal block ends at first foreign line`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime:   at com.example.app.Main.onCreate(Main.java:10)"))
        // A line from another tag ends the block BEFORE it is added:
        // rawLog must not contain the foreign line.
        val crash = parser.feedLine("12-03 10:00:03.000  1234  1234 I ActivityManager: Start proc com.other.app")
        assertNotNull(crash)
        assertEquals("FATAL_EXC", crash!!.signal)
        assertEquals("java.lang.RuntimeException", crash.exceptionType)
        assertTrue(crash.rawLog.contains("at com.example.app.Main.onCreate"))
        assertTrue(!crash.rawLog.contains("Start proc"))
    }

    @Test
    fun `trace continuation lines do not end the block`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime:   at com.example.app.Main.onCreate(Main.java:10)"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime:   ... 5 more"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Caused by: java.lang.NullPointerException: nothing"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime:   at com.example.app.Helper.doIt(Helper.java:3)"))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("FATAL_EXC", crash!!.signal)
        // Deepest "Caused by" wins, and the whole trace is in rawLog.
        assertEquals("java.lang.NullPointerException", crash.exceptionType)
        assertTrue(crash.rawLog.contains("... 5 more"))
        assertTrue(crash.rawLog.contains("Caused by: java.lang.NullPointerException"))
    }

    @Test
    fun `anr line after fatal block ends it and opens an ANR block`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        // The ANR line is foreign to the fatal block: the fatal crash
        // is flushed first, and the re-fed line opens the ANR block.
        val fatal = parser.feedLine(anrLine("com.example.app"))
        assertNotNull(fatal)
        assertEquals("FATAL_EXC", fatal!!.signal)
        val anr = parser.feedLine(
            reasonLine("Input dispatching timed out (com.example.app/com.example.app.MainActivity)")
        )
        assertNotNull(anr)
        assertEquals("ANR", anr!!.signal)
        assertTrue(anr.exceptionMessage.contains("Input dispatching timed out"))
    }

    // ---- v1.0.7: E3 — "has died" flushes the open block ----

    @Test
    fun `has-died flushes open fatal block and death follows`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.NullPointerException: nothing"))
        // The system's "process has died" line is the same crash: the
        // fatal record comes first, the death is stashed, not lost.
        val fatal = parser.feedLine(
            "12-03 10:00:01.000  1234  1234 I ActivityManager: Process com.example.app (pid 5678) has died: fore TOP"
        )
        assertNotNull(fatal)
        assertEquals("FATAL_EXC", fatal!!.signal)
        assertEquals("java.lang.NullPointerException", fatal.exceptionType)
        val died = parser.feedLine("12-03 10:00:02.000  1234  1234 I ActivityManager: Start proc com.other.app")
        assertNotNull(died)
        assertEquals("HAS_DIED", died!!.signal)
        assertEquals("com.example.app", died.packageName)
    }

    @Test
    fun `has-died flushes open ANR block and death follows`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine(anrLine("com.example.app")))
        val anr = parser.feedLine(
            "12-03 10:00:01.000  1234  1234 I ActivityManager: Process com.example.app (pid 5678) has died: fore TOP"
        )
        assertNotNull(anr)
        assertEquals("ANR", anr!!.signal)
        val died = parser.feedLine("12-03 10:00:02.000  1234  1234 I ActivityManager: Start proc com.other.app")
        assertNotNull(died)
        assertEquals("HAS_DIED", died!!.signal)
    }

    @Test
    fun `has-died for another package is not lost`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.foo.app, PID: 1111"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        val fatal = parser.feedLine(
            "12-03 10:00:01.000  1234  1234 I ActivityManager: Process com.bar.app (pid 2222) has died: fore TOP"
        )
        assertNotNull(fatal)
        assertEquals("com.foo.app", fatal!!.packageName)
        assertEquals("FATAL_EXC", fatal.signal)
        val died = parser.feedLine("12-03 10:00:02.000  1234  1234 I ActivityManager: Start proc com.other.app")
        assertNotNull(died)
        assertEquals("HAS_DIED", died!!.signal)
        assertEquals("com.bar.app", died.packageName)
    }

    // ---- v1.0.7 fix round: D1 + D2 regressions (QA-1.0.7 §6) ----

    @Test
    fun `foreign line mentioning AndroidRuntime ends the fatal block`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        // QA D1: a line from another tag whose MESSAGE mentions
        // AndroidRuntime must end the block, not be swallowed into rawLog.
        val crash = parser.feedLine("12-03 10:00:03.000  1234  1234 I SomeApp: saw AndroidRuntime crash earlier today")
        assertNotNull(crash)
        assertEquals("FATAL_EXC", crash!!.signal)
        assertEquals("java.lang.RuntimeException", crash.exceptionType)
        assertTrue(!crash.rawLog.contains("saw AndroidRuntime"))
        assertNull(parser.flush())
    }

    @Test
    fun `unparseable line ends the fatal block like before`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        // No threadtime shape at all (a bare trace continuation): no
        // parseable tag, so it ends the block — exactly as the old
        // contains() check did (it could never match such a line).
        val crash = parser.feedLine("  at com.example.app.Main.onCreate(Main.java:10)")
        assertNotNull(crash)
        assertEquals("FATAL_EXC", crash!!.signal)
        assertTrue(!crash.rawLog.contains("onCreate"))
        assertNull(parser.flush())
    }

    @Test
    fun `two deaths in a row are delivered in arrival order`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        // QA D2: FATAL, then two deaths, then an unrelated line.
        val first = parser.feedLine(
            "12-03 10:00:01.000  1234  1234 I ActivityManager: Process com.aaa.app (pid 1111) has died: fore TOP"
        )
        assertNotNull(first)
        assertEquals("FATAL_EXC", first!!.signal)
        val second = parser.feedLine(
            "12-03 10:00:01.000  1234  1234 I ActivityManager: Process com.bbb.app (pid 2222) has died: fore TOP"
        )
        assertNotNull(second)
        assertEquals("HAS_DIED", second!!.signal)
        assertEquals("com.aaa.app", second.packageName)
        val third = parser.feedLine("12-03 10:00:02.000  1234  1234 I ActivityManager: Start proc com.other.app")
        assertNotNull(third)
        assertEquals("HAS_DIED", third!!.signal)
        assertEquals("com.bbb.app", third.packageName)
        assertNull(parser.flush())
    }
}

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

    // ---- v1.0.8: D5 — a "has died" line after a >2s gap is delivered ----

    @Test
    fun `has-died after timeout gap is delivered after the flushed block`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        // The exact D5 scenario: the block is open, >2s pass with no
        // lines, then the system's "process has died" line arrives.
        // Before v1.0.8 the timeout branch returned the flushed block
        // and DISCARDED this line's result — the death was lost.
        Thread.sleep(2100)
        val fatal = parser.feedLine(
            "12-03 10:00:03.000  1234  1234 I ActivityManager: Process com.example.app (pid 5678) has died: fore TOP"
        )
        assertNotNull(fatal)
        assertEquals("FATAL_EXC", fatal!!.signal)
        assertEquals("java.lang.RuntimeException", fatal.exceptionType)
        // The death was stashed behind the flushed block, not dropped:
        // the very next call delivers it, in order.
        val died = parser.feedLine("12-03 10:00:04.000  1234  1234 I ActivityManager: Start proc com.other.app")
        assertNotNull(died)
        assertEquals("HAS_DIED", died!!.signal)
        assertEquals("com.example.app", died.packageName)
        assertNull(parser.flush())
    }

    @Test
    fun `new fatal block after timeout gap opens normally`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        Thread.sleep(2100)
        // The re-fed line opens a NEW fatal block (its own result is
        // null); the old block is returned first.
        val old = parser.feedLine("12-03 10:00:03.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main")
        assertNotNull(old)
        assertEquals("FATAL_EXC", old!!.signal)
        assertEquals("java.lang.RuntimeException", old.exceptionType)
        assertNull(parser.feedLine("12-03 10:00:03.000  1234  1234 E AndroidRuntime: Process: com.other.app, PID: 9999"))
        assertNull(parser.feedLine("12-03 10:00:03.000  1234  1234 E AndroidRuntime: java.lang.IllegalStateException: second"))
        val second = parser.feedLine("")
        assertNotNull(second)
        assertEquals("FATAL_EXC", second!!.signal)
        assertEquals("com.other.app", second.packageName)
        assertEquals("java.lang.IllegalStateException", second.exceptionType)
        assertNull(parser.flush())
    }

    // ---- v1.0.8: F1 — draining the queue, not one crash ----

    @Test
    fun `flushAll drains a queued death and then nothing`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        // The has-died line queues [FATAL, death] and feedLine returns
        // the FATAL; the death is still queued afterwards — the exact
        // state at onDestroy in the F1 report (a queued crash the old
        // single flush() at destroy would have returned — but only
        // because it happened to be the only one; flushAll() drains
        // the whole queue whatever it holds, so the destroy path no
        // longer depends on the one-crash assumption).
        val fatal = parser.feedLine(
            "12-03 10:00:01.000  1234  1234 I ActivityManager: Process com.aaa.app (pid 1111) has died: fore TOP"
        )
        assertNotNull(fatal)
        assertEquals("FATAL_EXC", fatal!!.signal)
        val drained = parser.flushAll()
        assertEquals(1, drained.size)
        assertEquals("HAS_DIED", drained[0].signal)
        assertEquals("com.aaa.app", drained[0].packageName)
        assertEquals(0, parser.flushAll().size)
        assertNull(parser.flush())
    }

    @Test
    fun `flushAll drains an open block and then nothing`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.other.app, PID: 9999"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.IllegalStateException: second"))
        val drained = parser.flushAll()
        assertEquals(1, drained.size)
        assertEquals("FATAL_EXC", drained[0].signal)
        assertEquals("com.other.app", drained[0].packageName)
        assertEquals("java.lang.IllegalStateException", drained[0].exceptionType)
        assertEquals(0, parser.flushAll().size)
        assertNull(parser.flush())
    }

    @Test
    fun `drainQueued delivers stashed deaths without flushing an open block`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        // First death: feedLine returns the FATAL, death stays queued.
        assertNotNull(parser.feedLine(
            "12-03 10:00:01.000  1234  1234 I ActivityManager: Process com.aaa.app (pid 1111) has died: fore TOP"
        ))
        // Second death arrives with no block open: it is returned at
        // once by feedLine's queue rule? No — the queue is non-empty,
        // so the fresh death is stashed behind the queued one and the
        // OLDEST queued death is returned.
        val oldest = parser.feedLine(
            "12-03 10:00:01.000  1234  1234 I ActivityManager: Process com.bbb.app (pid 2222) has died: fore TOP"
        )
        assertNotNull(oldest)
        assertEquals("HAS_DIED", oldest!!.signal)
        assertEquals("com.aaa.app", oldest.packageName)
        // One death is still queued; drainQueued delivers it — and a
        // block opened afterwards is NOT flushed by the drain.
        val queued = parser.drainQueued()
        assertEquals(1, queued.size)
        assertEquals("com.bbb.app", queued[0].packageName)
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertTrue(parser.drainQueued().isEmpty())
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        // The block is still open (drainQueued never flushes it) — a
        // plain flush proves it is still there.
        val block = parser.flush()
        assertNotNull(block)
        assertEquals("FATAL_EXC", block!!.signal)
    }

    // ---- v1.0.8: 305 — native attribution without a tombstone header ----

    @Test
    fun `native crash attributed from fatal signal line alone`() {
        val parser = LogcatParser()
        // No "*** *** ***" trigger with a header, no ">>> pkg <<<"
        // anywhere — just the libc Fatal signal line, whose pid
        // parentheses carry the process (package) name.
        assertNull(parser.feedLine(
            "12-03 10:00:00.000  1234  1234 F libc: Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0 in tid 1234 (main), pid 1234 (com.example.app)"
        ))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("NATIVE", crash!!.signal)
        assertEquals("com.example.app", crash.packageName)
    }

    @Test
    fun `native crash after tombstone trigger attributed from signal line`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 F DEBUG: *** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***"))
        assertNull(parser.feedLine(
            "12-03 10:00:00.500  1234  1234 F libc: Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0 in tid 1234 (main), pid 1234 (com.example.app)"
        ))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("NATIVE", crash!!.signal)
        assertEquals("com.example.app", crash.packageName)
    }

    @Test
    fun `native crash with bare process name stays unknown`() {
        val parser = LogcatParser()
        // "surfaceflinger" is a process name, not a package — it must
        // NOT be attributed as one; the crash stays openly unknown.
        assertNull(parser.feedLine(
            "12-03 10:00:00.000  1234  1234 F libc: Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0 in tid 1234 (main), pid 1234 (surfaceflinger)"
        ))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("NATIVE", crash!!.signal)
        assertEquals("unknown.native.app", crash.packageName)
    }

    @Test
    fun `tombstone header still wins over signal line`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 F DEBUG: *** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 I DEBUG: pid: 1234, tid: 1234, name: main  >>> com.header.app <<<"))
        assertNull(parser.feedLine(
            "12-03 10:00:00.500  1234  1234 F libc: Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0 in tid 1234 (main), pid 1234 (com.signal.app)"
        ))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("NATIVE", crash!!.signal)
        assertEquals("com.header.app", crash.packageName)
    }

    // ---- v1.0.8 fix round: F-B1 — '$' nested exception names ----

    @Test
    fun `resources not found exception keeps full nested name and diagnoses key 22`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        // The real crash line: a nested class name with '$'. Before
        // the fix the parser truncated this to "NotFoundException"
        // and the diagnosis fell through to key 18 (unknown cause).
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: android.content.res.Resources\$NotFoundException: Resource ID #0x7f010001"))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("com.example.app", crash!!.packageName)
        assertEquals("FATAL_EXC", crash.signal)
        assertEquals("android.content.res.Resources\$NotFoundException", crash.exceptionType)
        assertTrue(crash.exceptionMessage.contains("Resource ID #0x7f010001"))
        // End-to-end: parser output straight into the engine.
        val diagnosis = DiagnosisEngine.diagnose(crash.exceptionType, crash.exceptionMessage, crash.signal)
        assertEquals(22, diagnosis.key)
    }

    @Test
    fun `caused-by resources not found keeps full nested name and diagnoses key 22`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: Unable to start activity"))
        // The same '$' capture runs on "Caused by:" lines, where the
        // deepest cause wins — it must keep the full nested name too.
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Caused by: android.content.res.Resources\$NotFoundException: Resource ID #0x7f010001"))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("FATAL_EXC", crash!!.signal)
        assertEquals("android.content.res.Resources\$NotFoundException", crash.exceptionType)
        val diagnosis = DiagnosisEngine.diagnose(crash.exceptionType, crash.exceptionMessage, crash.signal)
        assertEquals(22, diagnosis.key)
    }

    // ---- v1.0.9: 330 — openers match the parsed tag, not the text ----

    @Test
    fun `fatal opener from a foreign tag mentioning AndroidRuntime does not open a block`() {
        val parser = LogcatParser()
        // Old code matched the substring anywhere in the line, so a
        // foreign app's message mentioning AndroidRuntime opened a
        // block; the parsed tag (SomeApp) must not.
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E SomeApp: AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E SomeApp: Process: com.example.app, PID: 5678"))
        assertNull(parser.flush())
    }

    @Test
    fun `has-died from a foreign tag mentioning ActivityManager does not fire`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:01.000  1234  1234 I SomeApp: ActivityManager said Process com.example.app (pid 5678) has died: fore TOP"))
        assertNull(parser.flush())
    }

    @Test
    fun `anr from a foreign tag mentioning ActivityManager does not open a block`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E SomeApp: ActivityManager: ANR in com.example.app"))
        assertNull(parser.flush())
    }

    // ---- v1.0.9: 331 — a native block ends at a foreign line ----

    private fun nativeTrigger(): String =
        "12-03 10:00:00.000  1234  1234 F DEBUG: *** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***"

    private fun fatalSignalLine(): String =
        "12-03 10:00:00.500  1234  1234 F libc: Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0 in tid 1234 (main), pid 1234 (com.example.app)"

    @Test
    fun `fatal line inside a native block flushes it first and is diagnosed`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine(nativeTrigger()))
        assertNull(parser.feedLine(fatalSignalLine()))
        // A FATAL block starting inside the native block: before
        // v1.0.9 this line was swallowed into rawLog and the fatal
        // crash was never diagnosed.
        val native = parser.feedLine("12-03 10:00:01.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main")
        assertNotNull(native)
        assertEquals("NATIVE", native!!.signal)
        assertEquals("com.example.app", native.packageName)
        assertTrue(!native.rawLog.contains("FATAL EXCEPTION"))
        assertNull(parser.feedLine("12-03 10:00:01.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:01.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        val fatal = parser.feedLine("")
        assertNotNull(fatal)
        assertEquals("FATAL_EXC", fatal!!.signal)
        assertEquals("java.lang.RuntimeException", fatal.exceptionType)
        assertNull(parser.flush())
    }

    @Test
    fun `anr line inside a native block flushes it first`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine(nativeTrigger()))
        assertNull(parser.feedLine(fatalSignalLine()))
        val native = parser.feedLine(anrLine("com.example.app"))
        assertNotNull(native)
        assertEquals("NATIVE", native!!.signal)
        val anr = parser.feedLine(
            reasonLine("Input dispatching timed out (com.example.app/com.example.app.MainActivity)")
        )
        assertNotNull(anr)
        assertEquals("ANR", anr!!.signal)
        assertTrue(anr.exceptionMessage.contains("Input dispatching timed out"))
        assertNull(parser.flush())
    }

    @Test
    fun `foreign line ends a native block without being swallowed`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine(nativeTrigger()))
        assertNull(parser.feedLine(fatalSignalLine()))
        val native = parser.feedLine("12-03 10:00:02.000  1234  1234 I ActivityManager: Start proc com.other.app")
        assertNotNull(native)
        assertEquals("NATIVE", native!!.signal)
        assertEquals("com.example.app", native.packageName)
        assertTrue(!native.rawLog.contains("Start proc"))
        assertNull(parser.flush())
    }

    @Test
    fun `has-died line inside a native block flushes it and the death follows in order`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine(nativeTrigger()))
        assertNull(parser.feedLine(fatalSignalLine()))
        val native = parser.feedLine(
            "12-03 10:00:02.000  1234  1234 I ActivityManager: Process com.example.app (pid 5678) has died: fore TOP"
        )
        assertNotNull(native)
        assertEquals("NATIVE", native!!.signal)
        val died = parser.feedLine("12-03 10:00:03.000  1234  1234 I ActivityManager: Start proc com.other.app")
        assertNotNull(died)
        assertEquals("HAS_DIED", died!!.signal)
        assertEquals("com.example.app", died.packageName)
        assertNull(parser.flush())
    }

    // ---- v1.0.9: 332 — a bare exception type is accepted ----

    @Test
    fun `bare exception type without colon is accepted`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.NullPointerException"))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("FATAL_EXC", crash!!.signal)
        assertEquals("java.lang.NullPointerException", crash.exceptionType)
        // End-to-end: the bare type diagnoses key 1, not the
        // RuntimeException fallback (key 13) it used to fall to.
        assertEquals(1, DiagnosisEngine.diagnose(crash.exceptionType, crash.exceptionMessage, crash.signal).key)
        assertNull(parser.flush())
    }

    @Test
    fun `bare caused-by type wins as the deepest cause`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: Unable to start activity"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Caused by: java.lang.IllegalStateException"))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("java.lang.IllegalStateException", crash!!.exceptionType)
        assertNull(parser.flush())
    }

    @Test
    fun `prose mentioning an exception word is not captured as the type`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        // No colon, and the word is mid-line prose, not a bare type
        // at end of line — the end anchor must reject it.
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: SomethingException happened during startup"))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("RuntimeException", crash!!.exceptionType)
        assertNull(parser.flush())
    }

    // ---- v1.0.9: 349 — Reason riding on the ANR line itself ----

    @Test
    fun `anr line carrying reason in the same line flushes at once`() {
        val parser = LogcatParser()
        val crash = parser.feedLine(
            "12-03 10:00:00.000  1234  1234 E ActivityManager: ANR in com.example.app Reason: Input dispatching timed out (com.example.app/com.example.app.MainActivity)"
        )
        assertNotNull(crash)
        assertEquals("ANR", crash!!.signal)
        assertEquals("com.example.app", crash.packageName)
        assertTrue(crash.exceptionMessage.contains("Input dispatching timed out"))
        assertNull(parser.flush())
    }

    @Test
    fun `anr line with reason while another anr block is open returns the old one first`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine(anrLine("com.example.app")))
        val old = parser.feedLine(
            "12-03 10:00:01.000  1234  1234 E ActivityManager: ANR in com.other.app Reason: Broadcast of Intent"
        )
        assertNotNull(old)
        assertEquals("ANR", old!!.signal)
        assertEquals("com.example.app", old.packageName)
        assertEquals("Application not responding", old.exceptionMessage)
        val fresh = parser.feedLine("12-03 10:00:02.000  1234  1234 I ActivityManager: Start proc com.x.app")
        assertNotNull(fresh)
        assertEquals("ANR", fresh!!.signal)
        assertEquals("com.other.app", fresh.packageName)
        assertTrue(fresh.exceptionMessage.contains("Broadcast of Intent"))
        assertNull(parser.flush())
    }

    // ---- v1.0.9: 336 — reset() drops all parser state ----

    @Test
    fun `reset drops an open block and queued crashes`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.aaa.app, PID: 1111"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        parser.reset()
        // The half-open block for A is gone — no flush, no stale
        // package, and B's lines open a clean block of their own.
        assertNull(parser.flush())
        assertNull(parser.feedLine("12-03 10:00:01.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:01.000  1234  1234 E AndroidRuntime: Process: com.bbb.app, PID: 2222"))
        assertNull(parser.feedLine("12-03 10:00:01.000  1234  1234 E AndroidRuntime: java.lang.IllegalStateException: second"))
        val crash = parser.feedLine("")
        assertNotNull(crash)
        assertEquals("com.bbb.app", crash!!.packageName)
        assertEquals("java.lang.IllegalStateException", crash.exceptionType)
        assertTrue(!crash.rawLog.contains("com.aaa.app"))
        assertNull(parser.flush())
    }

    // ---- v1.0.9: 352 — checkTimeout() is the periodic sweep's tool ----

    @Test
    fun `checkTimeout flushes an open block after two seconds of silence`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        // Inside the window nothing is flushed — the block may still
        // be receiving lines.
        assertNull(parser.checkTimeout())
        Thread.sleep(2100)
        val crash = parser.checkTimeout()
        assertNotNull(crash)
        assertEquals("FATAL_EXC", crash!!.signal)
        assertEquals("java.lang.RuntimeException", crash.exceptionType)
        assertNull(parser.checkTimeout())
        assertNull(parser.flush())
    }

    // ---- v1.0.10: 383 — pre-crash lines ----

    @Test
    fun `383 pre-crash lines are captured on a fatal block`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 I App: before one"))
        assertNull(parser.feedLine("12-03 10:00:01.000  1234  1234 I App: before two"))
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        val crash = parser.flush()
        assertNotNull(crash)
        assertEquals(
            listOf(
                "12-03 10:00:00.000  1234  1234 I App: before one",
                "12-03 10:00:01.000  1234  1234 I App: before two"
            ),
            crash!!.preCrashLines
        )
    }

    @Test
    fun `383 pre-crash lines are captured on a has-died line`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 I App: before one"))
        val crash = parser.feedLine(
            "12-03 10:00:01.000  1234  1234 I ActivityManager: Process com.example.app (pid 5678) has died: fore TOP"
        )
        assertNotNull(crash)
        assertEquals("HAS_DIED", crash!!.signal)
        assertEquals(
            listOf("12-03 10:00:00.000  1234  1234 I App: before one"),
            crash.preCrashLines
        )
    }

    @Test
    fun `383 reset clears the pre-crash ring buffer`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 I App: stale context"))
        parser.reset()
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:02.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        val crash = parser.flush()
        assertNotNull(crash)
        assertTrue(crash!!.preCrashLines.isEmpty())
    }

    // ---- v1.0.10: 438 — the native opener respects tags ----

    @Test
    fun `438 SIGSEGV mention inside a fatal block does not open a native block`() {
        // The old bare contains("SIGSEGV") fired on ANY line — even
        // an AndroidRuntime message ABOUT a SIGSEGV handler — and
        // split one crash into FATAL_EXC + native. Under the tag
        // discipline (330/331) only a DEBUG/libc line (or a bare
        // line) may open a native block.
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: caught SIGSEGV in handler"))
        val crash = parser.flush()
        assertNotNull(crash)
        assertEquals("FATAL_EXC", crash!!.signal)
        assertEquals("java.lang.RuntimeException", crash.exceptionType)
        // No second (native) crash queued behind it.
        assertNull(parser.flush())
    }

    // ---- v1.0.10: 444 — the block timeout runs on the injected clock ----

    @Test
    fun `444 fake clock advances past two seconds flushes without sleeping`() {
        var fakeNow = 1_000L
        val parser = LogcatParser(nowMs = { fakeNow })
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: boom"))
        assertNull(parser.checkTimeout())
        fakeNow = 1_000L + 2_100L
        val crash = parser.checkTimeout()
        assertNotNull(crash)
        assertEquals("FATAL_EXC", crash!!.signal)
        assertEquals("java.lang.RuntimeException", crash.exceptionType)
    }

}

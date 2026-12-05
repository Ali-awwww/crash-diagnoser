package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for live streaming + log clearing (item 393,
 * v1.0.10 — the release-checklist part): a multi-batch log stream
 * is replayed through the SAME calls MonitorService makes per batch
 * (feedLine per line, drainQueued at the batch end, checkTimeout on
 * the 2-second sweep, flushAll at shutdown) and the delivered
 * crashes must come out in order, complete, and with their
 * pre-crash context. The second test pins the clear path: reset()
 * between streams leaves nothing behind.
 *
 * What this proves: ordering, counts, and pre-crash capture across
 * batch boundaries. What it cannot prove: battery drain during a
 * live stream — that waits for Ali's device, and is NOT claimed
 * here.
 */
class StreamingRegressionTest {

    // Exactly the batch loop MonitorService runs (lines ~84-95):
    // feedLine per line, then drainQueued at the batch end.
    private fun feedBatch(parser: LogcatParser, lines: List<String>): List<ParsedCrash> {
        val found = mutableListOf<ParsedCrash>()
        for (line in lines) parser.feedLine(line)?.let { found.add(it) }
        found.addAll(parser.drainQueued())
        return found
    }

    @Test
    fun `live stream delivers fatal then death then second fatal in order`() {
        val parser = LogcatParser()
        // Batch 1: context, then a FATAL block for com.example.app.
        // The block is still open — nothing is delivered yet.
        val batch1 = feedBatch(
            parser,
            listOf(
                "12-03 10:00:00.000  1234  1234 I App: before one",
                "12-03 10:00:01.000  1234  1234 I App: before two",
                "12-03 10:00:02.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main",
                "12-03 10:00:02.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678",
                "12-03 10:00:02.000  1234  1234 E AndroidRuntime: java.lang.NullPointerException: nothing",
                "12-03 10:00:02.000  1234  1234 E AndroidRuntime:   at com.example.app.Main.onCreate(Main.java:10)"
            )
        )
        assertTrue(batch1.isEmpty())
        // The sweep must not split a block that is still arriving.
        assertNull(parser.checkTimeout())

        // Batch 2: the death line flushes the FATAL block first and
        // queues the death behind it; the next line delivers it.
        val batch2 = feedBatch(
            parser,
            listOf(
                "12-03 10:00:03.000  1234  1234 I ActivityManager: Process com.example.app (pid 5678) has died: fore TOP",
                "12-03 10:00:04.000  1234  1234 I ActivityManager: Start proc com.other.app"
            )
        )
        assertEquals(2, batch2.size)
        assertEquals("FATAL_EXC", batch2[0].signal)
        assertEquals("com.example.app", batch2[0].packageName)
        assertEquals("java.lang.NullPointerException", batch2[0].exceptionType)
        assertEquals(
            listOf(
                "12-03 10:00:00.000  1234  1234 I App: before one",
                "12-03 10:00:01.000  1234  1234 I App: before two"
            ),
            batch2[0].preCrashLines
        )
        assertEquals("HAS_DIED", batch2[1].signal)
        assertEquals("com.example.app", batch2[1].packageName)

        // Batch 3: a second FATAL block, for another app — still
        // open, so it only comes out at the shutdown flush.
        val batch3 = feedBatch(
            parser,
            listOf(
                "12-03 10:00:05.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main",
                "12-03 10:00:05.000  1234  1234 E AndroidRuntime: Process: com.bar.app, PID: 2222",
                "12-03 10:00:05.000  1234  1234 E AndroidRuntime: java.lang.IllegalStateException: bad state"
            )
        )
        assertTrue(batch3.isEmpty())

        val shutdown = parser.flushAll()
        assertEquals(1, shutdown.size)
        assertEquals("FATAL_EXC", shutdown[0].signal)
        assertEquals("com.bar.app", shutdown[0].packageName)
        assertEquals("java.lang.IllegalStateException", shutdown[0].exceptionType)
        assertTrue(parser.flushAll().isEmpty())
    }

    @Test
    fun `reset between streams clears the open block and the ring buffer`() {
        val parser = LogcatParser()
        assertNull(parser.feedLine("12-03 10:00:00.000  1234  1234 I App: stale context"))
        assertNull(parser.feedLine("12-03 10:00:01.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main"))
        assertNull(parser.feedLine("12-03 10:00:01.000  1234  1234 E AndroidRuntime: Process: com.example.app, PID: 5678"))
        // Clear the log (retarget / stop): the half-open block and
        // the stale context must both be gone.
        parser.reset()
        assertTrue(parser.flushAll().isEmpty())

        // A fresh stream afterwards sees only the fresh crash, with
        // no pre-crash lines from before the clear.
        val fresh = feedBatch(
            parser,
            listOf(
                "12-03 10:00:02.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main",
                "12-03 10:00:02.000  1234  1234 E AndroidRuntime: Process: com.bar.app, PID: 2222",
                "12-03 10:00:02.000  1234  1234 E AndroidRuntime: java.lang.RuntimeException: fresh"
            )
        )
        assertTrue(fresh.isEmpty())
        val shutdown = parser.flushAll()
        assertEquals(1, shutdown.size)
        assertEquals("com.bar.app", shutdown[0].packageName)
        assertEquals("java.lang.RuntimeException", shutdown[0].exceptionType)
        assertTrue(shutdown[0].preCrashLines.isEmpty())
    }
}

package com.example.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

/**
 * Plain-JUnit tests for {@link LogcatLineFilter} — no Robolectric, no
 * Android: the filter is pure Java. Run with javac + junit on any JVM.
 *
 * What this proves: in per-app mode the target's own lines and
 * package-text lines pass while foreign system_server lines are
 * dropped — and the ANR follow-through window (E2, v1.0.7) lets the
 * "PID:" / "Reason:" lines after an "ANR in &lt;target&gt;" line
 * through, then closes again, so the parser actually receives the
 * ANR reason instead of recording the ANR with the fallback message.
 * What it cannot prove: that system_server really emits those lines
 * on a device (Infinix/XOS) — that needs Ali's on-device test.
 */
public class LogcatLineFilterTest {

    private static final String TARGET = "com.example.app";
    private static final Set<String> TARGET_PIDS =
            new HashSet<>(Arrays.asList("5678", "5679"));

    private LogcatLineFilter perAppFilter() {
        LogcatLineFilter filter = new LogcatLineFilter();
        filter.setTargetPackage(TARGET);
        return filter;
    }

    private static String line(String pid, String tag, String message) {
        return "12-03 10:00:00.000  " + pid + "  1234 E " + tag + ": " + message;
    }

    private static String amLine(String message) {
        // system_server pid (1234) — never in TARGET_PIDS.
        return line("1234", "ActivityManager", message);
    }

    @Test
    public void globalModeAcceptsEverything() {
        LogcatLineFilter filter = new LogcatLineFilter();
        assertTrue(filter.accept(amLine("ANR in com.other.app"), Collections.emptySet()));
        assertTrue(filter.accept(line("9999", "SomeApp", "hello"), Collections.emptySet()));
        assertTrue(filter.accept("", Collections.emptySet()));
    }

    @Test
    public void perAppAcceptsTargetPidLines() {
        LogcatLineFilter filter = perAppFilter();
        assertTrue(filter.accept(line("5678", "SomeApp", "hello"), TARGET_PIDS));
        assertTrue(filter.accept(line("5679", "SomeApp", "hello"), TARGET_PIDS));
    }

    @Test
    public void perAppDropsForeignPidLinesWithoutPackageText() {
        LogcatLineFilter filter = perAppFilter();
        assertFalse(filter.accept(line("1234", "SomeApp", "hello"), TARGET_PIDS));
        assertFalse(filter.accept(amLine("Start proc com.other.app"), TARGET_PIDS));
    }

    @Test
    public void perAppAcceptsPackageTextLines() {
        LogcatLineFilter filter = perAppFilter();
        // A dead app has no pid, but its crash lines carry the package.
        assertTrue(filter.accept(
                line("1234", "AndroidRuntime", "Process: com.example.app, PID: 9999"), TARGET_PIDS));
    }

    @Test
    public void anrFollowThroughAdmitsPidAndReasonThenCloses() {
        LogcatLineFilter filter = perAppFilter();
        // The ANR header itself passes (package text) and opens the window.
        assertTrue(filter.accept(amLine("ANR in com.example.app (com.example.app/.MainActivity)"), TARGET_PIDS));
        // PID: and Reason: carry no package text and a foreign pid —
        // before E2 both were dropped; now they pass.
        assertTrue(filter.accept(amLine("PID: 5678"), TARGET_PIDS));
        assertTrue(filter.accept(amLine("Reason: Input dispatching timed out"), TARGET_PIDS));
        // The Reason: line closed the window: the next foreign line drops again.
        assertFalse(filter.accept(amLine("Load: 15.29 / 5.19 / 1.87"), TARGET_PIDS));
        assertFalse(filter.accept(line("1234", "SomeApp", "hello"), TARGET_PIDS));
    }

    @Test
    public void anrFollowThroughClosesOnForeignLine() {
        LogcatLineFilter filter = perAppFilter();
        assertTrue(filter.accept(amLine("ANR in com.example.app"), TARGET_PIDS));
        // A non-ActivityManager line ends the window and is judged on its own.
        assertFalse(filter.accept(line("1234", "SomeApp", "hello"), TARGET_PIDS));
        // So the Reason: line after it is dropped again.
        assertFalse(filter.accept(amLine("Reason: Input dispatching timed out"), TARGET_PIDS));
    }

    @Test
    public void anrFollowThroughClosesAfterTenLines() {
        LogcatLineFilter filter = perAppFilter();
        assertTrue(filter.accept(amLine("ANR in com.example.app"), TARGET_PIDS));
        for (int i = 0; i < 10; i++) {
            assertTrue(filter.accept(amLine("Parent: com.example.app/.MainActivity"), TARGET_PIDS));
        }
        // 11th ActivityManager line without a Reason: — window closed.
        assertFalse(filter.accept(amLine("Load: 15.29 / 5.19 / 1.87"), TARGET_PIDS));
    }

    @Test
    public void anrForAnotherPackageDoesNotOpenWindow() {
        LogcatLineFilter filter = perAppFilter();
        // "ANR in com.other.app" does not contain the target package.
        assertFalse(filter.accept(amLine("ANR in com.other.app"), TARGET_PIDS));
        assertFalse(filter.accept(amLine("Reason: Input dispatching timed out"), TARGET_PIDS));
    }

    @Test
    public void retargetingResetsTheWindow() {
        LogcatLineFilter filter = perAppFilter();
        assertTrue(filter.accept(amLine("ANR in com.example.app"), TARGET_PIDS));
        filter.setTargetPackage("com.other.app");
        assertFalse(filter.accept(amLine("Reason: Input dispatching timed out"),
                new HashSet<>(Collections.singletonList("1111"))));
        // And the new target's own ANR opens a fresh window.
        assertTrue(filter.accept(amLine("ANR in com.other.app"),
                new HashSet<>(Collections.singletonList("1111"))));
        assertTrue(filter.accept(amLine("PID: 1111"),
                new HashSet<>(Collections.singletonList("1111"))));
    }

    @Test
    public void extractPidReadsThreadtimePid() {
        assertEquals("5678", LogcatLineFilter.extractPid(line("5678", "SomeApp", "hello")));
        assertNull(LogcatLineFilter.extractPid("short line"));
        assertNull(LogcatLineFilter.extractPid(""));
    }

    // ---- v1.0.8: 311 — exact full-package match, not contains() ----

    @Test
    public void siblingPackageLinesAreDropped() {
        LogcatLineFilter filter = perAppFilter();
        // com.example.app2 and com.example.app.debug are DIFFERENT
        // packages. Before v1.0.8 contains() let both through.
        assertFalse(filter.accept(
                line("1234", "AndroidRuntime", "Process: com.example.app2, PID: 9999"), TARGET_PIDS));
        assertFalse(filter.accept(
                line("1234", "AndroidRuntime", "Process: com.example.app.debug, PID: 9999"), TARGET_PIDS));
        assertFalse(filter.accept(amLine("Start proc com.example.app2"), TARGET_PIDS));
        // A longer package that merely ENDS with the target is foreign too.
        assertFalse(filter.accept(amLine("Start proc foo.com.example.app"), TARGET_PIDS));
    }

    @Test
    public void exactPackageStillAcceptedInEverySeparatorShape() {
        LogcatLineFilter filter = perAppFilter();
        assertTrue(filter.accept(
                line("1234", "AndroidRuntime", "Process: com.example.app, PID: 9999"), TARGET_PIDS));
        assertTrue(filter.accept(amLine("ANR in com.example.app (com.example.app/.MainActivity)"), TARGET_PIDS));
        assertTrue(filter.accept(amLine("Start proc com.example.app"), TARGET_PIDS));
        assertTrue(filter.accept(
                line("1234", "DEBUG", "pid: 1234, tid: 1234, name: main  >>> com.example.app <<<"), TARGET_PIDS));
        assertTrue(filter.accept(
                line("1234", "SomeApp", "\"com.example.app\" started"), TARGET_PIDS));
    }

    @Test
    public void siblingAnrDoesNotOpenWindow() {
        LogcatLineFilter filter = perAppFilter();
        // "ANR in com.example.app2" must not open the follow-through
        // window for the target — before v1.0.8 contains() opened it.
        assertFalse(filter.accept(amLine("ANR in com.example.app2"), TARGET_PIDS));
        assertFalse(filter.accept(amLine("Reason: Input dispatching timed out"), TARGET_PIDS));
    }

    // ---- v1.0.9: 347 — a foreign ANR closes the follow window ----

    @Test
    public void foreignAnrClosesTheFollowWindow() {
        LogcatLineFilter filter = perAppFilter();
        assertTrue(filter.accept(amLine("ANR in com.example.app"), TARGET_PIDS));
        // A second ANR, for ANOTHER app, while our window is open:
        // the line itself is rejected, and — the point of 347 — the
        // window closes, so the OTHER app's Reason: line that follows
        // is not accepted as our target's reason.
        assertFalse(filter.accept(amLine("ANR in com.other.app"), TARGET_PIDS));
        assertFalse(filter.accept(amLine("Reason: Input dispatching timed out"), TARGET_PIDS));
    }

    @Test
    public void secondAnrForTargetRestartsTheWindow() {
        LogcatLineFilter filter = perAppFilter();
        assertTrue(filter.accept(amLine("ANR in com.example.app"), TARGET_PIDS));
        // A second ANR for OUR app re-opens the window instead of
        // closing it: its PID:/Reason: lines still pass.
        assertTrue(filter.accept(amLine("ANR in com.example.app"), TARGET_PIDS));
        assertTrue(filter.accept(amLine("PID: 5678"), TARGET_PIDS));
        assertTrue(filter.accept(amLine("Reason: Input dispatching timed out"), TARGET_PIDS));
    }

    @Test
    public void containsPackageBoundaryRule() {
        assertTrue(LogcatLineFilter.containsPackage("Process: com.example.app, PID: 1", "com.example.app"));
        assertTrue(LogcatLineFilter.containsPackage("com.example.app", "com.example.app"));
        assertFalse(LogcatLineFilter.containsPackage("com.example.app2", "com.example.app"));
        assertFalse(LogcatLineFilter.containsPackage("com.example.app.debug", "com.example.app"));
        assertFalse(LogcatLineFilter.containsPackage("xcom.example.app", "com.example.app"));
        assertFalse(LogcatLineFilter.containsPackage("foo.com.example.app", "com.example.app"));
        assertFalse(LogcatLineFilter.containsPackage("", "com.example.app"));
        assertFalse(LogcatLineFilter.containsPackage("anything", ""));
    }
}

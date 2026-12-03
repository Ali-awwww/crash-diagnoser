package com.example.service;

import java.util.Set;

/**
 * Pure-Java line filter for the logcat stream read by
 * {@link LogcatUserService} — no Android imports, so it is unit-testable
 * on the plain JVM (see LogcatLineFilterTest).
 *
 * In per-app mode a line is accepted when its pid is one of the target
 * app's live pids, or when its text contains the target package (that
 * second rule is what lets crash lines through after the app died and
 * {@code pidof} finds no pid). Both rules live here now so the live
 * stream and the 5-minute scan share exactly one filter.
 *
 * ANR follow-through (E2, v1.0.7): the "ANR in &lt;target&gt;" line
 * passes the package-text rule and opens an ANR block in the parser,
 * but the "PID:" / "Reason:" lines that follow come from system_server
 * and usually carry no package text, so the pid rule would drop them
 * and the ANR would be recorded without its reason. After an
 * "ANR in &lt;target&gt;" line the filter therefore accepts the next
 * few ActivityManager lines, so the reason reaches the parser. The
 * window closes on the Reason: line, on a non-ActivityManager line,
 * or after 10 lines — a stray ANR line can never open the filter
 * permanently. In global mode (no target package) every line is
 * accepted and the window is never used.
 */
class LogcatLineFilter {

    /** Max ActivityManager lines accepted after an ANR line while the
     * Reason: line is still missing. Real ANR headers put PID: then
     * Reason: on the next two lines; 10 leaves room for Parent:/Load:
     * and other header lines in between. */
    private static final int ANR_FOLLOW_MAX_LINES = 10;

    private String targetPackage;
    private boolean anrFollowActive;
    private int anrFollowCount;

    synchronized void setTargetPackage(String packageName) {
        targetPackage = packageName;
        anrFollowActive = false;
        anrFollowCount = 0;
    }

    /**
     * @param line       one raw logcat line in threadtime format
     * @param activePids the target app's live pids (read under the
     *                   caller's lock on the set; only consulted in
     *                   per-app mode)
     */
    synchronized boolean accept(String line, Set<String> activePids) {
        if (targetPackage == null || targetPackage.isEmpty()) {
            return true;
        }
        if (anrFollowActive) {
            anrFollowCount++;
            if (line.contains("ActivityManager") && anrFollowCount <= ANR_FOLLOW_MAX_LINES) {
                if (line.contains("Reason:")) {
                    anrFollowActive = false;
                    anrFollowCount = 0;
                }
                return true;
            }
            // A foreign line ends the window; fall through to the
            // normal checks so it is judged on its own merits.
            anrFollowActive = false;
            anrFollowCount = 0;
        }
        if (line.contains("ActivityManager") && line.contains("ANR in ")
                && line.contains(targetPackage)) {
            anrFollowActive = true;
            anrFollowCount = 0;
            return true;
        }
        String pid = extractPid(line);
        if (pid != null && activePids != null && activePids.contains(pid)) {
            return true;
        }
        // Crash lines carry the package name in their text (e.g.
        // "Process: com.foo.bar, PID: ..."), so accept them even when
        // the app is already dead and pidof finds no PID.
        return line.contains(targetPackage);
    }

    static String extractPid(String line) {
        try {
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 3) {
                String potentialPid = parts[2];
                if (potentialPid.matches("\\d+")) {
                    return potentialPid;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}

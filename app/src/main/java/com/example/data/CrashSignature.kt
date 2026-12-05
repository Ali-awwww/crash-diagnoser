package com.example.data

/**
 * The grouping signature of a crash (item 339, v1.0.9) — pure
 * Kotlin over strings, no Android, no Room, so it is unit-testable
 * on the plain JVM. [MonitorService] applies it: two recorded
 * crashes with the same signature are the same crash repeating,
 * whatever the time gap (within [CrashDedup.RECENT_WINDOW_MS]).
 *
 * The key is package + exception type + the first two `at ` frames
 * of the raw trace. The package and type alone are not enough: two
 * different crashes of the same type (a NullPointerException in
 * onCreate vs one in onResume) would merge into one row. The full
 * trace is too strict: line numbers shift between builds and the
 * tail of a trace varies with the path taken. The first two frames
 * are the stable core — the crash site — the same choice Crashlytics
 * and Measure.sh make (stack fingerprint, not full-trace equality).
 *
 * F1 (v1.0.10) — DECISION: the frame LINE NUMBERS are stripped from
 * the signature (`com.foo.Bar.onCreate(Bar.java:10)` and
 * `...:11` are ONE signature: `com.foo.Bar.onCreate(Bar.java)`),
 * exactly as Crashlytics does. v1.0.9 kept `:NNN` verbatim, which
 * contradicted this KDoc's own rationale ("line numbers shift
 * between builds") and split one crash into two rows after any
 * app update that shifted lines by one — the most common scenario
 * for Ali (install a new build, the same crash repeats). Only the
 * SIGNATURE is stripped: the full frames, line numbers included,
 * stay stored in rawLog and shown in the crash detail. Frames
 * without line numbers, native frames (`(Native Method)`,
 * `pc ... /lib/...so`) and malformed frames are left untouched —
 * there is no `:NNN` to strip, and stripping anything else would
 * risk merging genuinely different sites.
 * Frames are taken in order from the MESSAGE part of each line: a
 * stored rawLog line is a full threadtime line ("... E
 * AndroidRuntime:   at com.foo.Bar..."), so a frame is a line whose
 * message starts with "at " (a bare line with no threadtime shape is
 * judged as-is). A trace with no `at ` lines at all (a bare native
 * crash, a has-died line) groups on package + type alone, which is
 * the honest fallback — there is nothing more specific to group on.
 * Lines after the pre-crash marker (383, v1.0.10 — the
 * "--- lines before the crash ---" section appended to rawLog by the
 * service) are NOT signature frames: they precede the crash, they
 * are not its trace, and counting them would split one crash by
 * whatever happened to run before it.
 *
 * 439 (v1.0.10): rows with NO package (`unknown.app` /
 * `unknown.native.app` — the scan started mid-trace, or the
 * tombstone header never arrived) get the FNV-1a hash of their
 * trace appended to the signature. Without it, two different
 * apps' unknown crashes with the same first two frames
 * (a shared library — common) merged into one `unknown.app` row
 * in global mode. A re-read of the SAME unknown crash still
 * merges: the hash is over the line-number-stripped trace, so a
 * one-line shift does not split it either. Known-package rows are
 * untouched (no hash suffix).
 * N1 (v1.0.11): the 439 hash used to run over the FULL stored
 * lines, so the threadtime date/time/PID/TID prefix survived
 * and the same unknown crash at a different time hashed
 * differently — the exact defect 439 was built to prevent,
 * reintroduced one layer down. The hash input is now MESSAGE
 * PARTS ONLY: the exception type + ALL `at ` frames (not just
 * the first two — the base already uses those, so hashing only
 * them would add nothing over the base) + `Caused by:` chain
 * lines. A native crash with no `at ` frames hashes over the
 * type alone — same-type native crashes merge, the honest
 * pre-439 fallback. A message line carrying variable data
 * (an address, a timestamp inside the message) would
 * over-split — accepted, and narrower than before.
 */
object CrashSignature {
    /** The signature of one parsed crash, from its stored fields. */
    fun signature(packageName: String, exceptionType: String, rawLog: String): String {
        val traceLines = rawLog.lineSequence()
            // 383 (v1.0.10): stop at the pre-crash section — lines
            // before the crash are context, not the crash's trace.
            .takeWhile { it.trim() != CrashMarkdown.PRE_CRASH_MARKER }
            .toList()
        val frames = traceLines.asSequence()
            .mapNotNull { extractFrame(it) }
            .take(2)
            .joinToString(";")
        val base = "$packageName|$exceptionType|$frames"
        // 439 (v1.0.10) + N1 (v1.0.11): unknown-package rows carry
        // the hash of their trace — but over MESSAGE PARTS ONLY
        // (exception type + all frames + `Caused by:` lines), so
        // the threadtime date/time/PID/TID prefix can never
        // split one crash into two rows. `extractFrame` already
        // strips line numbers, so the `:10` vs `:11` property
        // is preserved.
        return if (isUnknownPackage(packageName)) {
            val hashInput = buildString {
                append(exceptionType)
                for (line in traceLines) {
                    // extractFrame returns the stripped
                    // message-part frame, or null.
                    extractFrame(line)?.let { append('\n'); append(it) }
                        // Keep "Caused by:" chain lines (message
                        // part only) so chained exceptions still
                        // discriminate; drop every other
                        // non-frame line.
                        ?: threadtimeMessage(line.trim())?.takeIf { it.startsWith("Caused by:") }
                            ?.let { append('\n'); append(it) }
                }
            }
            "$base|h${fnv1aHex(hashInput)}"
        } else {
            base
        }
    }

    /** True for the parser's open fallbacks (see LogcatParser). */
    fun isUnknownPackage(packageName: String): Boolean =
        packageName == "unknown.app" || packageName == "unknown.native.app"

    /** FNV-1a 64-bit, hex — deterministic across JVM runs (unlike
     * String.hashCode, which is specified, but this is explicit
     * and collision-resistant enough for a grouping suffix). */
    fun fnv1aHex(text: String): String {
        var hash = -3750763034362895579L // offset basis 0xcbf29ce484222325
        for (ch in text) {
            hash = hash xor ch.code.toLong()
            hash *= 1099511628211L // FNV prime 0x100000001b3
        }
        return hash.toULong().toString(16).padStart(16, '0')
    }

    // F1 (v1.0.10): strip the trailing ":NNN" (and ":NNN:NNN" column
    // form) from a frame's "(File.java:10)" tail, so the same crash
    // after a one-line shift keeps its signature. Only the very end
    // of the frame is touched, and only digits after a colon inside
    // the closing paren — a frame with no line number
    // ("(Native Method)", "(Bar.java)") is returned unchanged, and
    // so is a native "pc ..." frame, which carries no "(File:NNN)".
    fun stripLineNumbers(frame: String): String =
        frame.replace(Regex("(:\\d+)+\\)$"), ")")

    // The `at ...` frame text of one rawLog line, or null when the
    // line is not a stack frame. The message part is used (see the
    // class doc): the threadtime prefix ("12-03 ... E Tag: ") is
    // not part of the frame.
    private fun extractFrame(line: String): String? {
        val trimmed = line.trim()
        if (trimmed.startsWith("at ")) return stripLineNumbers(trimmed.removePrefix("at ").trim())
        val message = threadtimeMessage(trimmed) ?: return null
        return if (message.startsWith("at ")) stripLineNumbers(message.removePrefix("at ").trim()) else null
    }

    // The message part of a threadtime line ("MM-DD HH:MM:SS.mmm
    // PID TID L TAG: message"), or null when the line has no
    // threadtime shape at all.
    private fun threadtimeMessage(line: String): String? {
        val match = Regex(
            """^\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d{3}\s+\d+\s+\d+\s+[A-Z]\s+[^:]+\:\s*(.*)$"""
        ).find(line) ?: return null
        return match.groupValues[1]
    }

    /** True when two crashes are the same crash repeating — their
     * signatures are equal. A pure string comparison; the service
     * computes both sides with [signature]. */
    fun isSameCrash(
        packageNameA: String, exceptionTypeA: String, rawLogA: String,
        packageNameB: String, exceptionTypeB: String, rawLogB: String
    ): Boolean = signature(packageNameA, exceptionTypeA, rawLogA) ==
        signature(packageNameB, exceptionTypeB, rawLogB)
}

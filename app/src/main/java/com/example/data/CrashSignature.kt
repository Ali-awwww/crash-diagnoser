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
 * Frames are taken in order from the MESSAGE part of each line: a
 * stored rawLog line is a full threadtime line ("... E
 * AndroidRuntime:   at com.foo.Bar..."), so a frame is a line whose
 * message starts with "at " (a bare line with no threadtime shape is
 * judged as-is). A trace with no `at ` lines at all (a bare native
 * crash, a has-died line) groups on package + type alone, which is
 * the honest fallback — there is nothing more specific to group on.
 */
object CrashSignature {
    /** The signature of one parsed crash, from its stored fields. */
    fun signature(packageName: String, exceptionType: String, rawLog: String): String {
        val frames = rawLog.lineSequence()
            .mapNotNull { extractFrame(it) }
            .take(2)
            .joinToString(";")
        return "$packageName|$exceptionType|$frames"
    }

    // The `at ...` frame text of one rawLog line, or null when the
    // line is not a stack frame. The message part is used (see the
    // class doc): the threadtime prefix ("12-03 ... E Tag: ") is
    // not part of the frame.
    private fun extractFrame(line: String): String? {
        val trimmed = line.trim()
        if (trimmed.startsWith("at ")) return trimmed.removePrefix("at ").trim()
        val message = threadtimeMessage(trimmed) ?: return null
        return if (message.startsWith("at ")) message.removePrefix("at ").trim() else null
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

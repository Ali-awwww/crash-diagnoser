package com.example.data

/**
 * Pure decision logic for crash de-duplication and repeat
 * notifications (items 303 + 304, v1.0.8) — no Android, no Room, so
 * it is unit-testable on the plain JVM. [MonitorService] applies it:
 * the DAO lookup uses [windowStart], the repeat branch uses
 * [newRepeatCount] and the repeat-notification texts.
 *
 * 303 — the old 10-second window was shorter than the 5-minute scan
 * itself: re-scanning the last 5 minutes re-inserted every crash in
 * the window as a brand-new row (same package + type, detected 2
 * minutes ago, outside the 10 s window). The window was 5 minutes in
 * v1.0.8 — exactly the scan window — so a crash re-read by a scan
 * was recognised as the same crash and incremented `repeatCount`
 * instead of duplicating the row.
 *
 * 339 (v1.0.9) REFINES 303, it does not break it: the merge key is
 * now package + type + the first two `at ` frames of the trace
 * ([CrashSignature]) instead of package + type alone, and the window
 * is 24 hours instead of 5 minutes. What 303 fixed stays fixed — a
 * crash re-read by a scan has the identical signature, so it still
 * merges instead of duplicating. What 339 fixes on top of it: two
 * DIFFERENT crashes of the same type (different stack frames) no
 * longer merge into one row, and the SAME crash an hour later no
 * longer opens a new row. Trade-off, stated openly: two genuinely
 * independent crashes with the identical signature within 24 hours
 * are one row with repeatCount 2 — that is what `repeatCount` is
 * for, and the kept rawLog is the longer of the two (item 338), so
 * the fuller evidence is kept.
 *
 * 304 — DECISION (recorded here and in BUILD-1.0.8.md): the setting
 * promises "notify on every crash", so a repeat IS notified — with
 * an aggregated repeat notification ("تعطّل X مجدداً — تكرر ×N")
 * that re-uses the original row's notification id, updating the one
 * notification in place instead of stacking a new one per repeat
 * (a crash loop cannot spam the shade). The alternative — rewording
 * the setting to "notify on first crash only" — was rejected: the
 * user asked for the promise to be kept, not the wording changed.
 */
object CrashDedup {
    /** A crash with the same signature (package + type + first two
     * `at ` frames, see [CrashSignature]) within this window of the
     * previous one counts as a repeat of the same row. 24 hours
     * (339, v1.0.9): the v1.0.8 window was 5 minutes, which merged
     * same-type crashes too eagerly and split the same crash after
     * an hour; the signature key makes the long window safe. */
    const val RECENT_WINDOW_MS = 24 * 60 * 60 * 1000L

    /** The `sinceTime` passed to `findRecentByPackageAndType`:
     * rows detected at or after this instant are repeat candidates. */
    fun windowStart(now: Long): Long = now - RECENT_WINDOW_MS

    fun isRepeat(existingDetectedAt: Long, now: Long): Boolean =
        existingDetectedAt >= windowStart(now)

    /** The repeat count after one more occurrence of a row that
     * already repeated [existingRepeatCount] times. */
    fun newRepeatCount(existingRepeatCount: Int): Int = existingRepeatCount + 1

    /** 338 (v1.0.9): which rawLog a repeat keeps — the LONGER of
     * the two. The first log is the original evidence; a repeat's
     * log is the same crash re-read, usually identical, sometimes
     * longer (a fuller trace). Keeping the longer one keeps the
     * fuller evidence without ever discarding the original for a
     * shorter re-read. A tie keeps the first (the original).
     * Q2 (v1.0.10): the comparison is on trimEnd() length, so
     * trailing whitespace alone ("AAA " vs "AAA") no longer wins —
     * the returned value is still the ORIGINAL untrimmed log. */
    fun keepRawLog(firstRawLog: String, latestRawLog: String): String =
        if (latestRawLog.trimEnd().length > firstRawLog.trimEnd().length) latestRawLog else firstRawLog

    fun repeatTitle(appLabel: String): String = "تعطّل $appLabel مجدداً"

    fun repeatText(repeatCount: Int, reason: String): String =
        "تكرر ×$repeatCount — $reason"
}

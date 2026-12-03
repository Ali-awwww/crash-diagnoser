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
 * minutes ago, outside the 10 s window). The window is now 5 minutes
 * — exactly the scan window — so a crash re-read by a scan is
 * recognised as the same crash and increments `repeatCount` instead
 * of duplicating the row. A genuinely new crash of the same type
 * more than 5 minutes after the previous one still opens a new row;
 * two different exception types never merge (the DAO matches
 * package + type). Trade-off, stated openly: two independent crashes
 * of the same type within 5 minutes are now one row with
 * repeatCount 2 — that is what `repeatCount` is for, and the latest
 * rawLog replaces the old one, so the newest evidence is kept.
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
    /** A crash of the same package + type within this window of the
     * previous one counts as a repeat of the same row. */
    const val RECENT_WINDOW_MS = 5 * 60 * 1000L

    /** The `sinceTime` passed to `findRecentSimilar`: rows detected
     * at or after this instant are repeats. */
    fun windowStart(now: Long): Long = now - RECENT_WINDOW_MS

    fun isRepeat(existingDetectedAt: Long, now: Long): Boolean =
        existingDetectedAt >= windowStart(now)

    /** The repeat count after one more occurrence of a row that
     * already repeated [existingRepeatCount] times. */
    fun newRepeatCount(existingRepeatCount: Int): Int = existingRepeatCount + 1

    fun repeatTitle(appLabel: String): String = "تعطّل $appLabel مجدداً"

    fun repeatText(repeatCount: Int, reason: String): String =
        "تكرر ×$repeatCount — $reason"
}

package com.example.data

/**
 * Per-group occurrence statistics (items 382 + 390, v1.0.10) —
 * pure Kotlin, no Android, so it is unit-testable on the plain JVM.
 *
 * Why this exists: a crash ROW is a group (see [CrashSignature]),
 * but the row only stores its latest `detectedAt` and a
 * `repeatCount` inside the 24-hour dedup window — it cannot answer
 * "how many times today / in the last 7 days?" or "is this the
 * first time in the current app build?" or "is it storming right
 * now?". The service records one occurrence per real crash event
 * (insert AND repeat — a repeat IS an occurrence) into a small
 * string in SharedPreferences (see
 * [PreferencesManager.recordCrashOccurrence]); this object is the
 * pure parse / record / query logic over that string, and
 * [com.example.ui.screens.CrashesScreen] renders the answers.
 *
 * Storage format (one line per signature, newest lines first):
 *   <signature>|<firstBuild>|<t1>,<t2>,...
 * where the times are epoch millis, newest first. Pruning (in
 * [record]): times older than 7 days are dropped, at most 200 times
 * per signature are kept, at most 100 signatures are kept (the
 * ones whose latest occurrence is oldest are dropped first).
 * N4 (v1.0.11): a line whose times have ALL aged out is RETAINED
 * with empty times (`sig|11|`), so `firstBuild` survives a
 * silence of 7+ days — dropping the line used to re-open the
 * crash with `firstBuild` = current build and a false «جديد»
 * badge. Empty-times lines sort last and are pruned first by
 * the 100-signature cap, so the retention is bounded, not a
 * leak. Migration honesty: lines ALREADY pruned on disk by
 * v1.0.10 cannot be recovered — only crashes recorded after
 * v1.0.11 retain `firstBuild` across a silence.
 * Signatures DO contain `|` (they are `package|type|frame;frame`),
 * so a line is split from the RIGHT — the last two `|`-separated
 * fields are firstBuild and times, everything before them is the
 * signature. A corrupt line is skipped, never fatal.
 *
 * Honest limits, stated openly:
 * - "Today" / "last 7 days" count RECORDED occurrences — a crash
 *   that happened while monitoring was off is not counted, and a
 *   crash re-read by a scan counts once per re-read (the service
 *   records it once per handleParsedCrash call, scan included).
 * - "New" means first seen in the CURRENT app build
 *   (`firstBuild == BuildConfig.VERSION_CODE`): a crash first seen
 *   in an older build is not new, even if it only just repeated.
 * - Day boundaries are the caller's job: [countSince] takes an
 *   explicit `sinceMs` (the UI passes local midnight); the counts
 *   themselves are plain timestamp comparisons.
 * - The storm threshold (390) is 5 occurrences in 60 seconds — a
 *   crash loop, not a single bad minute: a repeat notification
 *   already fires per repeat (item 304), the badge only adds the
 *   "this is storming" warning on the row.
 */
object CrashGroupStats {
    data class Occurrence(
        val signature: String,
        val firstBuild: Int,
        val times: List<Long>
    )

    const val MAX_TIMES_PER_SIGNATURE = 200
    const val MAX_SIGNATURES = 100
    const val KEEP_WINDOW_MS = 7L * 24 * 60 * 60 * 1000
    const val STORM_THRESHOLD = 5
    const val STORM_WINDOW_MS = 60_000L

    /** Parse the stored string; corrupt lines are skipped. */
    fun parse(serialized: String): List<Occurrence> {
        if (serialized.isBlank()) return emptyList()
        val out = mutableListOf<Occurrence>()
        for (rawLine in serialized.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            // Split from the RIGHT: the signature itself contains
            // `|` (package|type|frames), so only the last two
            // fields are firstBuild and times. A naive split("|")
            // with size == 3 drops every real line.
            val lastPipe = line.lastIndexOf('|')
            if (lastPipe < 0) continue
            val secondLastPipe = line.lastIndexOf('|', lastPipe - 1)
            if (secondLastPipe < 0) continue
            val build = line.substring(secondLastPipe + 1, lastPipe).toIntOrNull() ?: continue
            val times = line.substring(lastPipe + 1).split(",")
                .mapNotNull { it.trim().toLongOrNull() }
                .filter { it > 0 }
                .sortedDescending()
            // N4 (v1.0.11): an empty times field parses to an
            // empty list instead of skipping the line — the
            // retained `sig|11|` line round-trips. A line is
            // still corrupt (skipped) when the pipes are missing
            // or the build is not a number.
            out.add(Occurrence(line.substring(0, secondLastPipe), build, times))
        }
        return out
    }

    /** Serialize back to the stored string (newest lines first). */
    fun serialize(occurrences: List<Occurrence>): String =
        occurrences.sortedByDescending { it.times.firstOrNull() ?: 0L }
            .joinToString("\n") { occ ->
                "${occ.signature}|${occ.firstBuild}|${occ.times.joinToString(",")}"
            }

    /** Record one occurrence of [signature] at [now] (build
     * [build]): a first occurrence opens a line with firstBuild =
     * [build]; a later one prepends the time. Old times (> 7 days)
     * and excess entries are pruned. */
    fun record(
        existing: List<Occurrence>,
        signature: String,
        build: Int,
        now: Long
    ): List<Occurrence> {
        val cutoff = now - KEEP_WINDOW_MS
        val updated = existing.mapNotNull { occ ->
            val times = occ.times.filter { it >= cutoff }.take(MAX_TIMES_PER_SIGNATURE)
            // N4 (v1.0.11): keep the line with empty times
            // instead of dropping it — the `firstBuild` on it
            // is what the «جديد» badge reads after a silence.
            occ.copy(times = times)
        }.toMutableList()
        val index = updated.indexOfFirst { it.signature == signature }
        if (index < 0) {
            updated.add(0, Occurrence(signature, build, listOf(now)))
        } else {
            val occ = updated[index]
            val times = (listOf(now) + occ.times.filter { it != now })
                .take(MAX_TIMES_PER_SIGNATURE)
            updated[index] = occ.copy(times = times)
        }
        val pruned = updated.sortedByDescending { it.times.firstOrNull() ?: 0L }
            .take(MAX_SIGNATURES)
        return pruned
    }

    /** How many of [times] fall at or after [sinceMs]. */
    fun countSince(times: List<Long>, sinceMs: Long): Int =
        times.count { it >= sinceMs }

    /** How many of [times] fall inside the last [windowMs] before
     * [now]. */
    fun countInWindow(times: List<Long>, now: Long, windowMs: Long): Int =
        times.count { it in (now - windowMs)..now }

    /** True when this signature was first seen in the current app
     * build — the "جديد" badge (382). */
    fun isNew(occurrence: Occurrence?, currentBuild: Int): Boolean =
        occurrence != null && occurrence.firstBuild == currentBuild

    /** True when [times] hold at least [STORM_THRESHOLD]
     * occurrences in the last [STORM_WINDOW_MS] (390). */
    fun isStorm(times: List<Long>, now: Long): Boolean =
        countInWindow(times, now, STORM_WINDOW_MS) >= STORM_THRESHOLD

    /** The storm count itself, for the badge text. */
    fun stormCount(times: List<Long>, now: Long): Int =
        countInWindow(times, now, STORM_WINDOW_MS)
}

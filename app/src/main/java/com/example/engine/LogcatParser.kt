package com.example.engine

data class ParsedCrash(
    val packageName: String,
    val signal: String, // FATAL_EXC | HAS_DIED | NATIVE | ANR
    val exceptionType: String,
    val exceptionMessage: String,
    val rawLog: String,
    // 383 (v1.0.10): the log lines that ran just BEFORE this crash
    // (snapshot of the ring buffer when the crash block opened) —
    // empty when the stream started with the crash itself.
    val preCrashLines: List<String> = emptyList()
)

// 444 (v1.0.10): the block timeout (2 s) runs on a MONOTONIC clock
// by default in production — the parser takes its "now" from
// [nowMs], and MonitorService passes SystemClock.elapsedRealtime().
// The default is the wall clock ONLY so the class stays plain-JVM
// (and the old sleep-based tests keep working); a wall-clock jump
// (NTP / manual change) used to freeze a block forever or flush it
// early. Tests inject a fake clock instead of sleeping. Recorded
// timestamps (detectedAt) stay wall-clock — only timeouts move.
class LogcatParser(private val nowMs: () -> Long = { System.currentTimeMillis() }) {
    private var inFatalBlock = false
    private var inNativeBlock = false
    // ANR (v1.0.7): an "ANR in <pkg>" line opens a short block so the
    // "Reason:" line that follows it (usually 2 lines later) can be
    // captured as the exception message. The block flushes as soon as
    // the reason is seen, or on a blank line / 20 lines / the 2-second
    // timeout — it never waits for the long ANR dump that follows.
    private var inAnrBlock = false
    private var currentAnrReason = ""
    // E3 (v1.0.7): crashes stashed when a "has died" line arrives while
    // a FATAL/ANR block is still open — feedLine() can only return one
    // crash per call. The queue is strictly FIFO in arrival order:
    // feedLine() and flush() always deliver the oldest queued crash
    // first and stash any fresher result behind it, so two deaths in
    // a row (or a death behind a fresh block) can never overtake each
    // other or be overwritten. Fix round: the flushed block is queued
    // AHEAD of the death (not returned directly) so the queue rule in
    // feedLine() cannot invert them — see the "has died" branch.
    private val pendingCrashes = ArrayDeque<ParsedCrash>()
    // D1 fix (v1.0.7 fix round): threadtime tag pattern, used by
    // threadtimeTag() — "MM-DD HH:MM:SS.mmm  PID  TID L TAG: message".
    private val threadtimeTagRegex =
        Regex("""^\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d{3}\s+\d+\s+\d+\s+[A-Z]\s+([^:]+):""")
    private val currentBlockLines = mutableListOf<String>()
    private var currentPkg = ""
    private var currentExceptionType = ""
    private var currentExceptionMessage = ""
    private var deepestCausedByExc = ""
    private var lastLineTime = 0L
    // 383 (v1.0.10): ring buffer of the last 30 fed lines (the
    // crash's context). Snapshotted into currentBlockPreCrash when
    // a block opens — the lines BEFORE the crash, not its trace.
    // Fed in feedLine() (the single external entry) so a line the
    // parser re-feeds internally is never recorded twice.
    private val recentLines = ArrayDeque<String>()
    private var currentBlockPreCrash: List<String> = emptyList()

    fun feedLine(line: String): ParsedCrash? {
        val now = nowMs()
        // 383: record the line BEFORE any opener can snapshot.
        recentLines.addLast(line)
        if (recentLines.size > 30) recentLines.removeFirst()

        // Check 2-second timeout on open blocks.
        // D5 (v1.0.8): the old branch DISCARDED feedLineInternal's
        // return value — a "has died" line arriving as the first line
        // after a >2s gap while a block was open was dropped outright
        // (the flushed block was returned and the death never seen
        // again). The re-fed line's result is now delivered, not
        // dropped: it is stashed behind anything the flush left queued
        // (arrival order — the flushed block is older than the fresh
        // line, and anything still queued is older than the fresh line
        // too), and the flushed block is returned first. If the flush
        // somehow returns null, the oldest queued result is returned
        // instead, so a death the re-fed line itself queued (the
        // "has died" branch queues block+death and returns null) is
        // still delivered on this call.
        if ((inFatalBlock || inNativeBlock || inAnrBlock) && now - lastLineTime > 2000) {
            val flushed = flush()
            val fresh = feedLineInternal(line, now)
            if (fresh != null) pendingCrashes.addLast(fresh)
            return flushed ?: pendingCrashes.removeFirstOrNull()
        }

        val result = feedLineInternal(line, now)
        // E3 / D2 fix (v1.0.7 fix round): the queue is strictly FIFO in
        // arrival order. When it is non-empty, the oldest queued crash
        // goes first and a fresh result is stashed BEHIND it — never
        // returned immediately, or two deaths in a row would be
        // delivered out of order (the old code returned the fresh
        // result and left the queued one waiting). This is safe
        // because feedLineInternal() never returns a crash older than
        // the queue: the "has died" branch queues the flushed block
        // ahead of the death instead of returning it, and any block
        // still open was opened after the queued death arrived.
        // No event is lost: every result is either returned now or
        // queued for the next call.
        if (pendingCrashes.isNotEmpty()) {
            if (result != null) pendingCrashes.addLast(result)
            return pendingCrashes.removeFirstOrNull()
        }
        return result
    }

    // 383 (v1.0.10): the lines before the line currently being
    // fed — the last element of the ring buffer IS the current
    // line (feedLine() appended it), so it is dropped.
    private fun snapshotPreCrash(): List<String> = recentLines.dropLast(1).toList()

    private fun feedLineInternal(line: String, now: Long): ParsedCrash? {
        lastLineTime = now

        // 438 (v1.0.10): the native opener is under the same tag
        // discipline as the 330 openers and the 331 terminator — a
        // bare contains("SIGSEGV") used to fire on ANY line, even a
        // message line inside an open FATAL block ("RuntimeException:
        // SIGSEGV handler…"), splitting one crash into FATAL_EXC +
        // NATIVE rows. Now it opens only on a threadtime line whose
        // tag is DEBUG (the "*** *** ***" header) or libc (the
        // "Fatal signal" line), or on a bare line with no threadtime
        // shape at all (test fixtures / malformed lines — the same
        // allowance the 331 terminator makes). Honest limit, same
        // as 331: if XOS logs tombstones under another tag (item
        // 358), the opener misses them — the tag set is one place
        // to extend when the device confirms it.
        val nativeTag = threadtimeTag(line)
        val nativeOpener = line.contains("*** *** ***") || line.contains("SIGSEGV") || line.contains("SIGABRT") || line.contains("SIGBUS")
        if (nativeOpener && (nativeTag == null || nativeTag == "DEBUG" || nativeTag == "libc")) {
            if (!inNativeBlock) {
                val pending = if (inFatalBlock) flushFatal() else if (inAnrBlock) flushAnr() else null
                inNativeBlock = true
                currentBlockLines.clear()
                currentBlockLines.add(line)
                currentBlockPreCrash = snapshotPreCrash()
                currentPkg = ""
                if (pending != null) return pending
            } else {
                currentBlockLines.add(line)
            }
            // Check package name if present on this line
            if (line.contains(">>>") && line.contains("<<<")) {
                val match = Regex(">>>\\s*(.*?)\\s*<<<").find(line)
                if (match != null) {
                    currentPkg = match.groupValues[1]
                }
            }
            // 305 (v1.0.8): fallback attribution — the "Fatal signal"
            // line itself may carry the package (see
            // extractNativeProcessName). Only used when the tombstone
            // header has not supplied a package yet.
            if (currentPkg.isEmpty()) {
                extractNativeProcessName(line)?.let { currentPkg = it }
            }
            return null
        }

        if (inNativeBlock) {
            // 331 (v1.0.9): a real terminator, on the E1 pattern.
            // Tombstone lines are logged under DEBUG (the tombstone
            // itself) or libc (the "Fatal signal" line); a threadtime
            // line from any other tag is a different event, so the
            // native block ends BEFORE the foreign line is added and
            // the line is re-fed so it can start its own event — a
            // FATAL/ANR line inside a native block used to be
            // swallowed into rawLog and never diagnosed. Lines with
            // no parseable tag are kept as block content (test
            // fixtures and malformed lines have none). The re-fed
            // line can only return a crash when it is a "has died"
            // line (every other opener returns null with no block
            // open); that death is queued BEHIND the flushed native
            // block (the D2 arrival-order rule) instead of being
            // dropped or jumping it. Blank / 200-line caps stay as
            // backstops below. Honest limit: the DEBUG+libc tag set
            // is the AOSP tombstone shape, unconfirmed on Infinix/XOS
            // (item 358) — if XOS logs tombstone lines under another
            // tag, the block ends early and only the rawLog tail is
            // lost (type/message are already captured).
            val tag = threadtimeTag(line)
            if (tag != null && tag != "DEBUG" && tag != "libc") {
                val flushed = flushNative()
                val fresh = feedLineInternal(line, now)
                if (fresh != null) {
                    pendingCrashes.addLast(flushed)
                    pendingCrashes.addLast(fresh)
                    return null
                }
                return flushed
            }
            currentBlockLines.add(line)
            // Check package name anywhere inside native block lines (e.g. pid: ..., name: ... >>> package <<<)
            if (currentPkg.isEmpty() && line.contains(">>>") && line.contains("<<<")) {
                val match = Regex(">>>\\s*(.*?)\\s*<<<").find(line)
                if (match != null) {
                    currentPkg = match.groupValues[1]
                }
            }
            // 305 (v1.0.8): same fallback inside the block — a "Fatal
            // signal" line arriving after the "*** *** ***" trigger.
            if (currentPkg.isEmpty()) {
                extractNativeProcessName(line)?.let { currentPkg = it }
            }
            if (line.isBlank() || currentBlockLines.size >= 200) {
                return flushNative()
            }
            return null
        }

        // 330 (v1.0.9): the tag is PARSED (threadtimeTag), not
        // substring-matched — a foreign line whose message merely
        // mentions ActivityManager must not open a death event.
        if (threadtimeTag(line) == "ActivityManager" && line.contains("has died")) {
            val match = Regex("Process\\s+([a-zA-Z0-9_.]+)\\s*\\(pid\\s+\\d+\\)\\s+has died").find(line)
            if (match != null) {
                val pkg = match.groupValues[1]
                val died = ParsedCrash(
                    packageName = pkg,
                    signal = "HAS_DIED",
                    exceptionType = "ProcessHasDied",
                    exceptionMessage = "Process has died",
                    rawLog = line.take(32768),
                    // 383 (v1.0.10): a death has no block, so the
                    // snapshot is attached directly.
                    preCrashLines = snapshotPreCrash()
                )
                // E3 (v1.0.7): flush an open FATAL/ANR block first — the
                // old code returned the death immediately and left the
                // block open to absorb later lines, so one crash was
                // recorded twice (HAS_DIED now, a polluted FATAL_EXC or
                // ANR later). The death is stashed and delivered on the
                // next feedLine()/flush() (see the pendingCrashes field),
                // so no event is lost even when the death is for a
                // different package than the open block. A native block
                // is deliberately NOT flushed here: its package header
                // (>>> pkg <<<) may not have arrived yet, and flushing
                // early would misattribute it.
                val pending = if (inFatalBlock) flushFatal() else if (inAnrBlock) flushAnr() else null
                if (pending != null) {
                    // Fix round (D2): queue BOTH in arrival order —
                    // the flushed block first, the death behind it —
                    // and return null, so feedLine() delivers the
                    // oldest queued crash. Returning the block here
                    // would let feedLine()'s queue rule stash it
                    // behind the death and invert the two.
                    pendingCrashes.addLast(pending)
                    pendingCrashes.addLast(died)
                    return null
                }
                return died
            }
        }

        // 330 (v1.0.9): the tag is PARSED (threadtimeTag) — see the
        // has-died opener above; a foreign line mentioning
        // "AndroidRuntime" in its message must not open a block.
        if (threadtimeTag(line) == "AndroidRuntime" && (line.contains("FATAL EXCEPTION") || line.contains("Fatal exception"))) {
            val pending = if (inNativeBlock) flushNative() else if (inFatalBlock) flushFatal() else if (inAnrBlock) flushAnr() else null
            inFatalBlock = true
            currentBlockLines.clear()
            currentBlockLines.add(line)
            currentBlockPreCrash = snapshotPreCrash()
            currentPkg = ""
            currentExceptionType = ""
            currentExceptionMessage = ""
            deepestCausedByExc = ""
            return pending
        }

        // ANR (v1.0.7): ActivityManager logs "ANR in <package>" when an
        // app stops responding — the biggest detection gap vs LogFox
        // (RESEARCH-1.0.6 D18/C1, P1). The "ActivityManager" requirement
        // mirrors the "has died" check and keeps stray "ANR in" text
        // from other tags out. Inside a native block the line is just
        // block content; inside a fatal block the E1 terminator below
        // ends the block first and this line is re-fed, so it opens an
        // ANR block there too. A line with no extractable package
        // ("ANR in" alone) is noise, not an event.
        // 330 (v1.0.9): the tag is PARSED (threadtimeTag) — an
        // "ANR in" line from any other tag is noise, not an event.
        if (threadtimeTag(line) == "ActivityManager" && line.contains("ANR in ")) {
            if (!inFatalBlock && !inNativeBlock) {
                val pkgMatch = Regex("ANR in ([a-zA-Z0-9_.]+)").find(line)
                if (pkgMatch == null) return null
                val pending = if (inAnrBlock) flushAnr() else null
                inAnrBlock = true
                currentBlockLines.clear()
                currentBlockLines.add(line)
                currentBlockPreCrash = snapshotPreCrash()
                currentPkg = pkgMatch.groupValues[1]
                currentAnrReason = ""
                extractAnrReason(line)
                // 349 (v1.0.9): the Reason: may ride ON the ANR line
                // itself ("ANR in <pkg> Reason: ...") — flush at once
                // instead of waiting for a later line that may never
                // come. With a previous open ANR block (pending), BOTH
                // are queued in arrival order and null is returned
                // (the D2 rule): returning pending here would let
                // feedLine()'s queue rule stash it BEHIND the fresh
                // one and invert the two.
                if (currentAnrReason.isNotBlank()) {
                    val fresh = flushAnr()
                    if (pending != null) {
                        pendingCrashes.addLast(pending)
                        pendingCrashes.addLast(fresh)
                        return null
                    }
                    return fresh
                }
                return pending
            }
        }

        if (inAnrBlock) {
            currentBlockLines.add(line)
            extractAnrReason(line)
            // The reason usually arrives within 2-3 lines; flush as
            // soon as we have it instead of swallowing the long ANR
            // dump (CPU usage, traces) that follows.
            if (currentAnrReason.isNotBlank()) {
                return flushAnr()
            }
            if (line.isBlank() || currentBlockLines.size >= 20) {
                return flushAnr()
            }
            return null
        }

        if (inFatalBlock) {
            // E1 (v1.0.7): a real terminator. Threadtime lines are never
            // blank, so the blank-line terminator below almost never
            // fires in a live stream and a busy stream could swallow
            // ~190 unrelated lines into rawLog. Every line of a real
            // fatal trace is logged under the AndroidRuntime tag, so the
            // first line from another tag ends the block — flushed
            // BEFORE the foreign line is added, and the line is then fed
            // again so it can start its own event (has-died / ANR / a
            // new FATAL block). The researcher's message-shape rule
            // ("at " / "Caused by:" / "... N more") does not fit here:
            // the parser sees full threadtime lines, whose message part
            // starts after the timestamp and tag — the tag is the
            // discriminator that survives the format. The blank-line /
            // 200-line caps stay as backstops. Known trade-off: an
            // app-printed stack trace (System.err tag) interleaved
            // inside the runtime trace would end the block early; the
            // exception type/message are already captured from the
            // exception line, so the diagnosis survives and only the
            // tail of rawLog is lost.
            // Fix round (D1): the tag is PARSED from the threadtime
            // line (the field between the log level and the ":"),
            // not substring-matched over the whole line — a foreign
            // line whose message merely mentions "AndroidRuntime"
            // (e.g. "saw AndroidRuntime crash earlier today" from
            // SomeApp) ends the block instead of being swallowed
            // into rawLog. Lines that do not match threadtime shape
            // at all (blank / malformed / short) have no parseable
            // tag, so they end the block — exactly as the old
            // contains() check did for them (it could never match
            // them either). The System.err trade-off above is
            // unchanged: a System.err line still ends the block.
            if (threadtimeTag(line) != "AndroidRuntime") {
                val flushed = flushFatal()
                feedLineInternal(line, now)
                return flushed
            }
            currentBlockLines.add(line)

            if (line.contains("Process:")) {
                val match = Regex("Process:\\s*([a-zA-Z0-9_.]+)").find(line)
                if (match != null) {
                    currentPkg = match.groupValues[1]
                }
            }

            if (line.contains("Caused by:") || line.contains("Exception") || line.contains("Error")) {
                // F-B1 fix round: '$' in the class, so nested class
                // names (android.content.res.Resources$NotFoundException)
                // survive intact instead of truncating at the '$'.
                // 332 (v1.0.9): the ": message" part is optional
                // and the match is anchored at end of line — a bare
                // exception type ("java.lang.XException" with no
                // colon) is accepted instead of falling through to
                // RuntimeException, and the anchor keeps a mid-line
                // "...Exception..." word (e.g. inside an "at " line)
                // from being captured as the type.
                val excMatch = Regex("([a-zA-Z0-9_.$]+(?:Exception|Error))(?:\\:\\s*(.*))?\\s*$").find(line)
                if (excMatch != null) {
                    val type = excMatch.groupValues[1]
                    val msg = excMatch.groupValues[2]
                    if (line.contains("Caused by:")) {
                        deepestCausedByExc = type
                        currentExceptionType = type
                        currentExceptionMessage = msg
                    } else if (currentExceptionType.isEmpty()) {
                        currentExceptionType = type
                        currentExceptionMessage = msg
                    }
                }
            }

            if (line.isBlank() || currentBlockLines.size >= 200) {
                return flushFatal()
            }
        }

        return null
    }

    // 336 (v1.0.9): drop ALL parser state — open blocks, queued
    // crashes, captured package/type/reason. Called when the target
    // package changes (MonitorService retarget path): without it, a
    // half-open block for app A keeps absorbing app B's lines after
    // retargeting, and a death queued for A is delivered as if it
    // belonged to the new target.
    fun reset() {
        inFatalBlock = false
        inNativeBlock = false
        inAnrBlock = false
        currentAnrReason = ""
        pendingCrashes.clear()
        currentBlockLines.clear()
        currentPkg = ""
        currentExceptionType = ""
        currentExceptionMessage = ""
        deepestCausedByExc = ""
        lastLineTime = 0L
        // 383 (v1.0.10): the ring buffer and the pending snapshot
        // belong to the old target too.
        recentLines.clear()
        currentBlockPreCrash = emptyList()
    }

    fun checkTimeout(): ParsedCrash? {
        // 444 (v1.0.10): the 2 s timeout runs on the injected clock
        // (monotonic in production) — see the class doc.
        val now = nowMs()
        if ((inFatalBlock || inNativeBlock || inAnrBlock) && now - lastLineTime > 2000) {
            return flush()
        }
        return null
    }

    // F1 (v1.0.8): drain ONLY the queued crashes, without flushing an
    // open block. feedLine() returns at most one crash per call, so
    // after a batch the queue can still hold a crash that arrived
    // behind a fresh result (e.g. a death stashed behind a FATAL
    // block's return); the live-stream caller drains it at the end
    // of the batch instead of waiting for the next batch — on a quiet
    // stream the next batch might never come, so without this the
    // death would sit queued indefinitely. drainQueued() never
    // flushes an open block, so a trace still arriving is not split.
    // Note (traced, v1.0.8): at feedLine call boundaries the queue
    // holds at most ONE crash and a block open implies an empty
    // queue — each call returns exactly one item, and the only branch
    // that enqueues two (has-died with a block open) closes the block
    // first. Transiently INSIDE one feedLineInternal call the queue
    // can hold two (block + death) before feedLine drains the oldest
    // on return. So in practice this returns at most one item today;
    // it exists so the batch end no longer depends on that.
    fun drainQueued(): List<ParsedCrash> {
        val out = mutableListOf<ParsedCrash>()
        while (true) {
            out.add(pendingCrashes.removeFirstOrNull() ?: break)
        }
        return out
    }

    // F1 (v1.0.8): flush everything — the open block (if any) plus
    // every queued crash, oldest first. For shutdown / scan flushes,
    // where no more lines will ever arrive. Note (traced, v1.0.8):
    // through the current feedLine paths the parser holds at most one
    // pending crash (an open block xor one queued death — see the
    // drainQueued note), so in practice this returns at most one item
    // today; it exists so the destroy/scan paths no longer depend on
    // the single-item assumption — whatever the parser holds is
    // drained, in order, instead of exactly one flush() call. flush()
    // itself is unchanged — its one-crash contract is relied on by
    // feedLine()/checkTimeout() — this loops it until it returns
    // null. Terminates: each flush() either returns null or removes
    // one queued crash / flushes the single open block.
    fun flushAll(): List<ParsedCrash> {
        val out = mutableListOf<ParsedCrash>()
        while (true) {
            out.add(flush() ?: break)
        }
        return out
    }

    fun flush(): ParsedCrash? {
        // E3: with no block open, deliver a stashed death (e.g. at
        // onDestroy/scan flush, so it is never lost at shutdown).
        // D2 fix: oldest first here too — a queued death always
        // arrived before any block still open (a death is only queued
        // when a FATAL/ANR block is flushed, and a new block can only
        // open after that), so a flushed block is stashed behind the
        // queue instead of jumping it. checkTimeout() inherits this
        // through flush().
        val block = if (inNativeBlock) flushNative() else if (inFatalBlock) flushFatal() else if (inAnrBlock) flushAnr() else null
        if (block != null) {
            if (pendingCrashes.isNotEmpty()) {
                pendingCrashes.addLast(block)
                return pendingCrashes.removeFirstOrNull()
            }
            return block
        }
        return pendingCrashes.removeFirstOrNull()
    }

    private fun flushFatal(): ParsedCrash {
        inFatalBlock = false
        val raw = currentBlockLines.joinToString("\n")
        val finalExc = if (deepestCausedByExc.isNotBlank()) deepestCausedByExc else (if (currentExceptionType.isNotBlank()) currentExceptionType else "RuntimeException")
        val pkg = if (currentPkg.isNotBlank()) currentPkg else "unknown.app"
        currentBlockLines.clear()
        // 383: the snapshot rides with the crash, then clears — a
        // later block must not inherit this block's context.
        val preCrash = currentBlockPreCrash
        currentBlockPreCrash = emptyList()
        return ParsedCrash(
            packageName = pkg,
            signal = "FATAL_EXC",
            exceptionType = finalExc,
            exceptionMessage = currentExceptionMessage.ifBlank { "Fatal exception occurred" },
            rawLog = raw.take(32768),
            preCrashLines = preCrash
        )
    }

    private fun flushNative(): ParsedCrash {
        inNativeBlock = false
        val raw = currentBlockLines.joinToString("\n")
        val pkg = if (currentPkg.isNotBlank()) currentPkg else "unknown.native.app"
        currentPkg = ""
        currentBlockLines.clear()
        val preCrash = currentBlockPreCrash
        currentBlockPreCrash = emptyList()
        return ParsedCrash(
            packageName = pkg,
            signal = "NATIVE",
            exceptionType = "NativeCrash (SIGSEGV/SIGABRT)",
            exceptionMessage = "Native crash detected",
            rawLog = raw.take(32768),
            preCrashLines = preCrash
        )
    }

    // 305 (v1.0.8): fallback attribution for a native crash whose
    // tombstone header (">>> pkg <<<") never arrived. The libc line
    // itself carries the process name in the pid parentheses:
    //   "Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr
    //    0x0 in tid 1234 (main), pid 1234 (com.example.app)"
    // For an app process that name IS the package. Only a dotted,
    // package-shaped name is accepted (PackageNames.isPackageLike):
    // a bare process name ("surfaceflinger", "main", a thread name)
    // is not a package, and attributing the crash to it would be a
    // silent misattribution — in that case the crash stays
    // "unknown.native.app" (flushNative), which says so openly.
    // Rejected alternative: remembering the last ">>> pkg <<<" seen
    // in an EARLIER block — that header belongs to another crash and
    // would misattribute this one.
    private fun extractNativeProcessName(line: String): String? {
        val match = Regex("""pid\s+\d+\s*\(([a-zA-Z0-9_.]+)\)""").find(line) ?: return null
        val name = match.groupValues[1]
        return if (PackageNames.isPackageLike(name)) name else null
    }

    // D1 fix (v1.0.7 fix round): parse the TAG field out of a
    // threadtime line — "MM-DD HH:MM:SS.mmm  PID  TID L TAG: message"
    // — and return it, or null when the line does not match that shape
    // at all (blank / malformed / short). A null tag is never equal to
    // "AndroidRuntime", so such a line ends a FATAL block.
    private fun threadtimeTag(line: String): String? {
        val match = threadtimeTagRegex.find(line) ?: return null
        return match.groupValues[1].trim()
    }

    // "Reason: <text>" rides on the line after the ANR header (and, in
    // some formats, on the ANR line itself). First reason wins; later
    // lines of the dump never overwrite it.
    private fun extractAnrReason(line: String) {
        if (currentAnrReason.isNotBlank()) return
        val match = Regex("Reason:\\s*(.*)").find(line)
        if (match != null) {
            currentAnrReason = match.groupValues[1].trim().take(1000)
        }
    }

    private fun flushAnr(): ParsedCrash {
        inAnrBlock = false
        val raw = currentBlockLines.joinToString("\n")
        val pkg = if (currentPkg.isNotBlank()) currentPkg else "unknown.app"
        currentPkg = ""
        val reason = currentAnrReason
        currentAnrReason = ""
        currentBlockLines.clear()
        val preCrash = currentBlockPreCrash
        currentBlockPreCrash = emptyList()
        return ParsedCrash(
            packageName = pkg,
            signal = "ANR",
            exceptionType = "ApplicationNotResponding",
            exceptionMessage = if (reason.isNotBlank()) reason else "Application not responding",
            rawLog = raw.take(32768),
            preCrashLines = preCrash
        )
    }
}

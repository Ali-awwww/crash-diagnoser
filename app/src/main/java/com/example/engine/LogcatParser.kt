package com.example.engine

data class ParsedCrash(
    val packageName: String,
    val signal: String, // FATAL_EXC | HAS_DIED | NATIVE
    val exceptionType: String,
    val exceptionMessage: String,
    val rawLog: String
)

class LogcatParser {
    private var inFatalBlock = false
    private var inNativeBlock = false
    private val currentBlockLines = mutableListOf<String>()
    private var currentPkg = ""
    private var currentExceptionType = ""
    private var currentExceptionMessage = ""
    private var deepestCausedByExc = ""
    private var lastLineTime = 0L

    fun feedLine(line: String): ParsedCrash? {
        val now = System.currentTimeMillis()

        // Check 2-second timeout on open blocks
        if ((inFatalBlock || inNativeBlock) && now - lastLineTime > 2000) {
            val flushed = flush()
            if (flushed != null) {
                feedLineInternal(line, now)
                return flushed
            }
        }

        return feedLineInternal(line, now)
    }

    private fun feedLineInternal(line: String, now: Long): ParsedCrash? {
        lastLineTime = now

        if (line.contains("*** *** ***") || line.contains("SIGSEGV") || line.contains("SIGABRT") || line.contains("SIGBUS")) {
            if (!inNativeBlock) {
                val pending = if (inFatalBlock) flushFatal() else null
                inNativeBlock = true
                currentBlockLines.clear()
                currentBlockLines.add(line)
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
            return null
        }

        if (inNativeBlock) {
            currentBlockLines.add(line)
            // Check package name anywhere inside native block lines (e.g. pid: ..., name: ... >>> package <<<)
            if (currentPkg.isEmpty() && line.contains(">>>") && line.contains("<<<")) {
                val match = Regex(">>>\\s*(.*?)\\s*<<<").find(line)
                if (match != null) {
                    currentPkg = match.groupValues[1]
                }
            }
            if (line.isBlank() || currentBlockLines.size >= 200) {
                return flushNative()
            }
            return null
        }

        if (line.contains("ActivityManager") && line.contains("has died")) {
            val match = Regex("Process\\s+([a-zA-Z0-9_.]+)\\s*\\(pid\\s+\\d+\\)\\s+has died").find(line)
            if (match != null) {
                val pkg = match.groupValues[1]
                return ParsedCrash(
                    packageName = pkg,
                    signal = "HAS_DIED",
                    exceptionType = "ProcessHasDied",
                    exceptionMessage = "Process has died",
                    rawLog = line.take(32768)
                )
            }
        }

        if (line.contains("AndroidRuntime") && (line.contains("FATAL EXCEPTION") || line.contains("Fatal exception"))) {
            val pending = if (inNativeBlock) flushNative() else (if (inFatalBlock) flushFatal() else null)
            inFatalBlock = true
            currentBlockLines.clear()
            currentBlockLines.add(line)
            currentPkg = ""
            currentExceptionType = ""
            currentExceptionMessage = ""
            deepestCausedByExc = ""
            return pending
        }

        if (inFatalBlock) {
            currentBlockLines.add(line)

            if (line.contains("Process:")) {
                val match = Regex("Process:\\s*([a-zA-Z0-9_.]+)").find(line)
                if (match != null) {
                    currentPkg = match.groupValues[1]
                }
            }

            if (line.contains("Caused by:") || line.contains("Exception") || line.contains("Error")) {
                val excMatch = Regex("([a-zA-Z0-9_.]+(?:Exception|Error)):\\s*(.*)").find(line)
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

    fun checkTimeout(): ParsedCrash? {
        val now = System.currentTimeMillis()
        if ((inFatalBlock || inNativeBlock) && now - lastLineTime > 2000) {
            return flush()
        }
        return null
    }

    fun flush(): ParsedCrash? {
        return if (inNativeBlock) flushNative() else if (inFatalBlock) flushFatal() else null
    }

    private fun flushFatal(): ParsedCrash {
        inFatalBlock = false
        val raw = currentBlockLines.joinToString("\n")
        val finalExc = if (deepestCausedByExc.isNotBlank()) deepestCausedByExc else (if (currentExceptionType.isNotBlank()) currentExceptionType else "RuntimeException")
        val pkg = if (currentPkg.isNotBlank()) currentPkg else "unknown.app"
        currentBlockLines.clear()
        return ParsedCrash(
            packageName = pkg,
            signal = "FATAL_EXC",
            exceptionType = finalExc,
            exceptionMessage = currentExceptionMessage.ifBlank { "Fatal exception occurred" },
            rawLog = raw.take(32768)
        )
    }

    private fun flushNative(): ParsedCrash {
        inNativeBlock = false
        val raw = currentBlockLines.joinToString("\n")
        val pkg = if (currentPkg.isNotBlank()) currentPkg else "unknown.native.app"
        currentPkg = ""
        currentBlockLines.clear()
        return ParsedCrash(
            packageName = pkg,
            signal = "NATIVE",
            exceptionType = "NativeCrash (SIGSEGV/SIGABRT)",
            exceptionMessage = "Native crash detected",
            rawLog = raw.take(32768)
        )
    }
}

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

    fun feedLine(line: String): ParsedCrash? {
        // S6: Native crash check (tag DEBUG or sigsegv)
        if (line.contains("*** *** ***") || line.contains("SIGSEGV") || line.contains("SIGABRT") || line.contains("SIGBUS")) {
            if (!inNativeBlock) {
                inNativeBlock = true
                currentBlockLines.clear()
            }
            currentBlockLines.add(line)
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
            if (line.isBlank() || currentBlockLines.size >= 200) {
                val raw = currentBlockLines.joinToString("\n")
                inNativeBlock = false
                val pkg = if (currentPkg.isNotBlank()) currentPkg else "unknown.native.app"
                currentPkg = ""
                val crash = ParsedCrash(
                    packageName = pkg,
                    signal = "NATIVE",
                    exceptionType = "NativeCrash (SIGSEGV/SIGABRT)",
                    exceptionMessage = "Native crash detected",
                    rawLog = raw.take(32768)
                )
                currentBlockLines.clear()
                return crash
            }
            return null
        }

        // S5: ActivityManager has died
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

        // S1: Java FATAL EXCEPTION
        if (line.contains("AndroidRuntime") && (line.contains("FATAL EXCEPTION") || line.contains("Fatal exception"))) {
            inFatalBlock = true
            currentBlockLines.clear()
            currentBlockLines.add(line)
            currentPkg = ""
            currentExceptionType = ""
            currentExceptionMessage = ""
            deepestCausedByExc = ""
            return null
        }

        if (inFatalBlock) {
            currentBlockLines.add(line)

            // S2: Process: <package>
            if (line.contains("Process:")) {
                val match = Regex("Process:\\s*([a-zA-Z0-9_.]+)").find(line)
                if (match != null) {
                    currentPkg = match.groupValues[1]
                }
            }

            // S3: ExceptionClass: message or Caused by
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

            // S4: End of block (blank line or max 200 lines or timeout)
            if (line.isBlank() || currentBlockLines.size >= 200) {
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
        }

        return null
    }
}

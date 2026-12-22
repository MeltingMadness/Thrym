package com.thrym.app.crash

import com.thrym.shared.report.CrashCause
import com.thrym.shared.report.ReportEnvironment
import com.thrym.shared.report.ReportText
import java.io.File

/**
 * Keeps the report of the newest crash in [file] until the app has shown it once. It stays on the
 * device; sending it is up to the user.
 */
class CrashReports(
    private val file: File,
    private val environment: ReportEnvironment
) {
    /** Writes a report for every uncaught exception, then crashes as before. */
    fun install() {
        Thread.setDefaultUncaughtExceptionHandler(handlerBefore(Thread.getDefaultUncaughtExceptionHandler()))
    }

    internal fun handlerBefore(previous: Thread.UncaughtExceptionHandler?) =
        Thread.UncaughtExceptionHandler { thread, error ->
            try {
                file.writeText(ReportText.crash(environment, System.currentTimeMillis(), causesOf(error)))
            } catch (_: Throwable) {
                // No space or no memory left: the crash itself matters more than its report.
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }

    /** The report of the last crash. It is deleted first, so no report can show up twice. */
    fun take(): String? = runCatching {
        val text = file.takeIf { it.exists() }?.readText()
        text?.takeIf { file.delete() && it.isNotBlank() }
    }.getOrNull()

    private fun causesOf(error: Throwable): List<CrashCause> =
        generateSequence(error) { it.cause }
            .take(ReportText.MAX_CAUSES)
            .map { cause -> CrashCause(cause.javaClass.name, cause.stackTrace.map { it.toString() }) }
            .toList()
}

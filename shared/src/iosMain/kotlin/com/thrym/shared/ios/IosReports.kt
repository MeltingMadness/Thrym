package com.thrym.shared.ios

import com.thrym.shared.report.CrashCause
import com.thrym.shared.report.ReportEnvironment
import com.thrym.shared.report.ReportText
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.Foundation.NSBundle
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.UIKit.UIDevice
import platform.posix.uname
import platform.posix.utsname
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.setUnhandledExceptionHook
import kotlin.native.terminateWithUnhandledException
import kotlin.time.Clock

/** Crash and problem reports for the iOS app; the text comes from [ReportText]. */
object IosReports {
    val recipient: String = ReportText.RECIPIENT

    fun problem(summary: String, details: String): String =
        ReportText.problem(currentEnvironment(), nowMillis(), summary, details)

    fun mailtoUrl(subject: String, text: String): String = ReportText.mailtoUri(subject, text)

    /** The report of a crash that iOS recorded (MetricKit). */
    fun systemCrash(
        version: String,
        system: String,
        device: String,
        timestampMillis: Long,
        cause: String,
        frames: List<String>,
    ): String = ReportText.crash(
        ReportEnvironment("${appName()} $version", system, device),
        timestampMillis,
        listOf(CrashCause(cause, frames)),
    )

    /**
     * Writes a report to [filePath] for every uncaught Kotlin exception, then crashes as before.
     * MetricKit reports such a crash as well, but without the exception class.
     */
    @OptIn(ExperimentalNativeApi::class)
    fun reportUncaughtExceptions(filePath: String) {
        val environment = currentEnvironment()
        setUnhandledExceptionHook { error ->
            runCatching { write(filePath, ReportText.crash(environment, nowMillis(), causesOf(error))) }
            // Without this the hook would swallow the crash and the app would run on.
            terminateWithUnhandledException(error)
        }
    }

    private fun causesOf(error: Throwable): List<CrashCause> =
        generateSequence(error) { it.cause }
            .take(ReportText.MAX_CAUSES)
            .map { cause -> CrashCause(cause::class.qualifiedName ?: "Throwable", framesOf(cause)) }
            .toList()

    @OptIn(ExperimentalNativeApi::class)
    private fun framesOf(error: Throwable): List<String> = error.getStackTrace().map(ReportText::nativeFrame)

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    private fun write(filePath: String, text: String) {
        NSString.create(string = text).writeToFile(filePath, atomically = true, encoding = NSUTF8StringEncoding, error = null)
    }

    private fun currentEnvironment(): ReportEnvironment {
        val build = currentBuildInfo()
        return ReportEnvironment(
            app = "${appName()} ${build.versionName} (${build.versionCode})",
            system = "${UIDevice.currentDevice.systemName} ${UIDevice.currentDevice.systemVersion}",
            device = deviceModel(),
        )
    }

    private fun appName(): String =
        NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleDisplayName") as? String ?: "Thrym"

    /** For example `iPhone16,2`; UIDevice only says `iPhone`. */
    @OptIn(ExperimentalForeignApi::class)
    private fun deviceModel(): String = memScoped {
        val info = alloc<utsname>()
        if (uname(info.ptr) == 0) info.machine.toKString() else UIDevice.currentDevice.model
    }

    private fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()
}

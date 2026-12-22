package com.thrym.shared.report

import kotlin.time.Instant

/** The technical data at the top of every report, for example `Thrym 1.5.0 (15)`. */
data class ReportEnvironment(
    val app: String,
    val system: String,
    val device: String,
)

/** One exception of a crash: its class and stack frames, never its message. */
data class CrashCause(
    val type: String,
    val frames: List<String>,
)

/**
 * The plain text of crash and problem reports and the mail that carries it. The same on Android
 * and iOS. The user sees the whole text before a mail app opens; nothing is sent by the app.
 *
 * Exception messages may quote training data (names, notes, weights). They have no place in
 * [CrashCause], so they can't end up in a report.
 */
object ReportText {
    const val RECIPIENT = "support@m4zworks.de"
    const val MAX_CAUSES = 4
    const val MAX_FRAMES = 40

    fun crash(environment: ReportEnvironment, timestampMillis: Long, causes: List<CrashCause>): String =
        buildString {
            append(header(environment, timestampMillis))
            causes.take(MAX_CAUSES).forEachIndexed { index, cause ->
                append(if (index == 0) "\n\n" else "\nCaused by: ")
                append(cause.type)
                cause.frames.take(MAX_FRAMES).forEach { append('\n').append(it) }
                val hidden = cause.frames.size - MAX_FRAMES
                if (hidden > 0) append("\n… ").append(hidden)
            }
        }

    /**
     * A Kotlin/Native frame without column padding and without the folder of a file. In a release
     * build that folder is the install location with its random identifier; binary name and offset
     * are enough to look the frame up in the debug symbols.
     */
    fun nativeFrame(frame: String): String =
        frame.trim().replace(Regex(" {2,}"), " ").replace(Regex("(?<=[ (])/[^ )]*/"), "")

    fun problem(environment: ReportEnvironment, timestampMillis: Long, summary: String, details: String): String =
        listOf(summary.trim(), details.trim(), header(environment, timestampMillis))
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")

    /** RFC 6068: UTF-8 percent-encoded, line breaks as CRLF. */
    fun mailtoUri(subject: String, text: String): String =
        "mailto:$RECIPIENT?subject=${encode(subject)}&body=${encode(text.replace("\n", "\r\n"))}"

    private fun header(environment: ReportEnvironment, timestampMillis: Long): String = listOf(
        environment.app,
        environment.system,
        environment.device,
        Instant.fromEpochSeconds(timestampMillis / 1000).toString(),
    ).joinToString("\n")

    private fun encode(value: String): String = buildString {
        value.encodeToByteArray().forEach { byte ->
            val char = (byte.toInt() and 0xFF).toChar()
            if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-._~") {
                append(char)
            } else {
                append('%').append(char.code.toString(16).uppercase().padStart(2, '0'))
            }
        }
    }
}

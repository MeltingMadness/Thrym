package com.thrym.shared.importing

import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.JsonObject

/** Why a file cannot be imported at all. Codes, not texts; the platforms word them. */
enum class ForeignImportFailureReason {
    /** No bytes, or only whitespace. */
    EMPTY_FILE,

    /** Larger than [ForeignImportDetector.MAX_FILE_BYTES]. */
    FILE_TOO_LARGE,

    /** Thrym's or IronLog's own backup: it belongs under "Restore backup", not here. */
    THRYM_BACKUP,

    /** None of the supported formats; [ForeignImportFailure.supportedApps] lists them. */
    UNSUPPORTED_FORMAT,

    /** The format was recognised, but not one workout could be read; see the warnings. */
    NO_WORKOUTS,

    /** A plan export was recognised, but not one plan with an exercise could be read. */
    NO_PLANS,
}

/**
 * A file that cannot be imported. [supportedApps] always names the apps Thrym reads, so the
 * message can say which exports work. [format] is set when the format was recognised.
 */
data class ForeignImportFailure(
    val reason: ForeignImportFailureReason,
    val supportedApps: List<String> = ForeignImportFormat.supportedAppNames,
    val format: ForeignImportFormat? = null,
    val warnings: List<ImportWarning> = emptyList(),
)

sealed interface ForeignImportResult {
    /** Workouts (Liftin, Alpha Progression's workout export, Boostcamp). */
    data class Success(val import: ParsedForeignImport, val encoding: ImportTextEncoding) : ForeignImportResult

    /** Training plans (Alpha Progression's plan export); see [ForeignPlanImportSession]. */
    data class PlansSuccess(val import: ParsedPlanImport, val encoding: ImportTextEncoding) : ForeignImportResult
    data class Failure(val failure: ForeignImportFailure) : ForeignImportResult
}

/** The recognised format and the decoded text, or why the file is not importable. */
sealed interface ForeignImportDetection {
    data class Detected(val format: ForeignImportFormat, val text: DecodedImportText) : ForeignImportDetection
    data class Rejected(val failure: ForeignImportFailure) : ForeignImportDetection
}

/**
 * Recognises which app an export comes from, by content alone (file names and MIME types are
 * unreliable after sharing):
 * - Liftin: the first line is a header with `Date`, `Exercise`, `Weight` and `Reps/Time`.
 * - Alpha Progression plans: a plan line (`"Name · 12 Wochen";2026-09-10`, a date without time)
 *   and an exercise line with a set count (`"1. Bankdrücken · Langhantel";"4 Sätze";"8 Wdh"`),
 *   and no column line of the workout export, within the first [SCAN_LINES] lines.
 * - Alpha Progression workouts: a column line such as `#;KG;REPS` or a workout line with a start
 *   time in its second field, within the first [SCAN_LINES] lines.
 * - Boostcamp: JSON with sessions that have `records` with `sets`.
 * - Thrym/IronLog backup: JSON with `formatVersion` and `workoutSessions`; refused with its own
 *   reason, because it has its own import that replaces everything.
 */
object ForeignImportDetector {

    /** 32 MiB. A Liftin export of 3500 sets is about 200 KB. */
    const val MAX_FILE_BYTES: Int = 32 * 1024 * 1024
    private const val SCAN_LINES = 200

    fun detect(bytes: ByteArray): ForeignImportDetection {
        if (bytes.size > MAX_FILE_BYTES) return rejected(ForeignImportFailureReason.FILE_TOO_LARGE)
        val decoded = ImportTextDecoder.decode(bytes)
        val text = decoded.text
        if (text.isBlank()) return rejected(ForeignImportFailureReason.EMPTY_FILE)

        val trimmed = text.trimStart()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val root = BoostcampParser.parseRoot(text)
            if (root is JsonObject && "formatVersion" in root && "workoutSessions" in root) {
                return rejected(ForeignImportFailureReason.THRYM_BACKUP)
            }
            if (root != null && BoostcampParser.sessionsOf(root) != null) {
                return ForeignImportDetection.Detected(ForeignImportFormat.BOOSTCAMP_JSON, decoded)
            }
            return rejected(ForeignImportFailureReason.UNSUPPORTED_FORMAT)
        }

        val lines = text.lineSequence().filter { it.isNotBlank() }.take(SCAN_LINES).toList()
        if (LiftinCsvParser.matchesHeader(lines.first())) {
            return ForeignImportDetection.Detected(ForeignImportFormat.LIFTIN_CSV, decoded)
        }
        if (lines.any(AlphaProgressionPlanCsvParser::isPlanLine) &&
            lines.any(AlphaProgressionPlanCsvParser::isPlanExerciseLine) &&
            lines.none(AlphaProgressionCsvParser::isColumnLine)
        ) {
            return ForeignImportDetection.Detected(ForeignImportFormat.ALPHA_PROGRESSION_PLANS_CSV, decoded)
        }
        if (lines.any { AlphaProgressionCsvParser.isColumnLine(it) || AlphaProgressionCsvParser.isWorkoutLine(it) }) {
            return ForeignImportDetection.Detected(ForeignImportFormat.ALPHA_PROGRESSION_CSV, decoded)
        }
        return rejected(ForeignImportFailureReason.UNSUPPORTED_FORMAT)
    }

    private fun rejected(reason: ForeignImportFailureReason) =
        ForeignImportDetection.Rejected(ForeignImportFailure(reason))
}

/**
 * Entry point: recognises the format of [bytes] and reads the workouts, or for a plan export the
 * plans ([ForeignImportResult.PlansSuccess]). [timeZone] is only used for Boostcamp, which stores
 * UTC times; the CSV formats carry local times already.
 */
object ForeignImport {

    fun parse(bytes: ByteArray, timeZone: TimeZone = TimeZone.currentSystemDefault()): ForeignImportResult {
        val detection = when (val detected = ForeignImportDetector.detect(bytes)) {
            is ForeignImportDetection.Rejected -> return ForeignImportResult.Failure(detected.failure)
            is ForeignImportDetection.Detected -> detected
        }
        val text = detection.text.text
        val parsed = when (detection.format) {
            ForeignImportFormat.LIFTIN_CSV -> LiftinCsvParser.parse(text)
            ForeignImportFormat.ALPHA_PROGRESSION_CSV -> AlphaProgressionCsvParser.parse(text)
            ForeignImportFormat.BOOSTCAMP_JSON -> BoostcampParser.parse(text, timeZone)
            ForeignImportFormat.ALPHA_PROGRESSION_PLANS_CSV ->
                return parsePlans(AlphaProgressionPlanCsvParser.parse(text), detection.text.encoding)
        }
        return if (parsed.workouts.isEmpty()) {
            ForeignImportResult.Failure(
                ForeignImportFailure(
                    reason = ForeignImportFailureReason.NO_WORKOUTS,
                    format = parsed.format,
                    warnings = parsed.warnings,
                ),
            )
        } else {
            ForeignImportResult.Success(parsed, detection.text.encoding)
        }
    }

    private fun parsePlans(parsed: ParsedPlanImport, encoding: ImportTextEncoding): ForeignImportResult =
        if (parsed.plans.none { plan -> plan.days.any { day -> day.exercises.any { it.sets > 0 } } }) {
            ForeignImportResult.Failure(
                ForeignImportFailure(
                    reason = ForeignImportFailureReason.NO_PLANS,
                    format = parsed.format,
                    warnings = parsed.warnings,
                ),
            )
        } else {
            ForeignImportResult.PlansSuccess(parsed, encoding)
        }
}

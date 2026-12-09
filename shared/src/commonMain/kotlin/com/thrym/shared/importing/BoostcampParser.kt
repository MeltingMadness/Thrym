package com.thrym.shared.importing

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Instant

/**
 * Reads Boostcamp's workout history as JSON.
 *
 * Boostcamp has no documented export. What can be saved is the JSON the web app loads on its
 * history page (boostcamp.app/history, request `history?…` in the browser's network tab). Its
 * shape is only known from a third-party converter and its sample (see
 * `docs/features/fremdimport.md`), so this parser is deliberately tolerant:
 *
 * ```
 * { "2025-08-23": [ { "title": "Upper Body", "name": "Session A", "finished_at": "2025-08-23T18:45:00Z",
 *     "records": [ { "name": "Bench Press (Barbell)", "equipments": ["Barbell"],
 *       "sets": [ { "value": 80, "amount": 8, "weight_unit": "kg", "target_type": "reps",
 *                   "skipped": false, "isWarmup": false } ] } ] } ] }
 * ```
 *
 * Also accepted: the same wrapped in `{"data": …}`, or a plain array of sessions. `value` is the
 * weight (negative = assistance), `amount` the reps, or the time when `target_type` names a time
 * (then `time_unit` decides seconds or minutes). `skipped` sets are left out as not done.
 * Boostcamp only stores when a workout finished, in UTC: that time, converted to [timeZone], is
 * the start, marked as approximate, and the duration stays empty. Without it the date key at
 * midnight is used. RPE is read only from a plain `rpe` field; what `archived_rpe` means is unclear.
 */
object BoostcampParser {

    private val json = Json { isLenient = false }

    /** The sessions in [root], or null when it does not have Boostcamp's shape. */
    internal fun sessionsOf(root: JsonElement): List<Pair<String?, JsonObject>>? {
        val unwrapped = (root as? JsonObject)?.get("data")?.takeIf { it is JsonObject || it is JsonArray } ?: root
        val sessions: List<Pair<String?, JsonObject>> = when (unwrapped) {
            is JsonArray -> unwrapped.mapNotNull { (it as? JsonObject)?.let { session -> null to session } }
            is JsonObject -> unwrapped.entries.flatMap { (key, value) ->
                (value as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { session -> key to session } }.orEmpty()
            }
            else -> return null
        }
        val looksLikeBoostcamp = sessions.isNotEmpty() && sessions.any { (_, session) ->
            (session["records"] as? JsonArray)?.any { record -> (record as? JsonObject)?.get("sets") is JsonArray } == true
        }
        return sessions.takeIf { looksLikeBoostcamp }
    }

    internal fun parseRoot(text: String): JsonElement? = try {
        json.parseToJsonElement(text)
    } catch (_: IllegalArgumentException) {
        null
    }

    fun parse(text: String, timeZone: TimeZone = TimeZone.currentSystemDefault()): ParsedForeignImport {
        val root = requireNotNull(parseRoot(text)) { "Not JSON" }
        val sessions = requireNotNull(sessionsOf(root)) { "Not a Boostcamp history" }
        val warnings = mutableListOf<ImportWarning>()
        val workouts = mutableListOf<ImportedWorkout>()

        sessions.forEachIndexed { sessionIndex, (dateKey, session) ->
            val title = session.string("title")
            val label = listOfNotNull(dateKey, title).joinToString(" ").ifEmpty { "#${sessionIndex + 1}" }
            val finished = session["finished_at"]?.let { instantOf(it) }?.toLocalDateTime(timeZone)
            val start = finished ?: dateKey?.let(::midnightOf)
            if (start == null) {
                warnings += ImportWarning(ImportWarningReason.INVALID_DATE, detail = label)
                return@forEachIndexed
            }
            val sessionName = session.string("name")
            val builder = WorkoutBuilder(
                startLocal = start,
                durationSeconds = null,
                routine = sessionName?.takeIf { it != title },
                sourceLine = null,
                name = title ?: sessionName,
                note = session.string("notes"),
                startIsApproximate = true,
            )
            (session["records"] as? JsonArray).orEmpty().forEach { recordElement ->
                val record = recordElement as? JsonObject ?: return@forEach
                val name = record.string("name")
                if (name == null) {
                    warnings += ImportWarning(ImportWarningReason.MISSING_EXERCISE, detail = label)
                    return@forEach
                }
                val equipment = (record["equipments"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim()?.ifEmpty { null } }
                    ?.joinToString(", ")
                    ?.ifEmpty { null }
                builder.startExercise(
                    name = name,
                    equipment = equipment,
                    targetReps = null,
                    note = record.string("user_notes") ?: record.string("notes"),
                )
                val recordTargetType = record.string("target_type")
                (record["sets"] as? JsonArray).orEmpty().forEach { setElement ->
                    val set = setElement as? JsonObject ?: return@forEach
                    readSet(set, recordTargetType, "$label · $name", warnings)?.let(builder::addToLast)
                }
            }
            if (builder.isEmpty) {
                warnings += ImportWarning(ImportWarningReason.EMPTY_WORKOUT, detail = label)
            } else {
                workouts += builder.build()
            }
        }

        return ParsedForeignImport(
            format = ForeignImportFormat.BOOSTCAMP_JSON,
            workouts = workouts.sortedBy { it.startLocal },
            warnings = warnings,
        )
    }

    private fun readSet(
        set: JsonObject,
        recordTargetType: String?,
        label: String,
        warnings: MutableList<ImportWarning>,
    ): ImportedSet? {
        if (set.boolean("skipped") == true) {
            warnings += ImportWarning(ImportWarningReason.NOT_COMPLETED, detail = label)
            return null
        }
        val targetType = (set.string("target_type") ?: recordTargetType)?.lowercase()
        val isTimed = targetType != null && listOf("time", "duration", "sec", "second").any { it in targetType }

        var weightKg: Double? = null
        var assistedKg: Double? = null
        val rawValue = set["value"]
        if (set.boolean("valueEmpty") != true && rawValue != null && rawValue !is JsonNull) {
            val amount = numberOf(rawValue) ?: run {
                warnings += ImportWarning(ImportWarningReason.INVALID_WEIGHT, detail = "$label: $rawValue")
                return null
            }
            val isPound = set.string("weight_unit")?.lowercase()?.startsWith("lb") == true
            val kg = if (isPound) ImportValues.lbToKg(amount) else ImportValues.roundKg(amount)
            if (kg < 0) assistedKg = -kg else weightKg = kg + 0.0
        }

        var reps: Int? = null
        var durationSeconds: Int? = null
        val rawAmount = set["amount"]
        if (set.boolean("amountEmpty") != true && rawAmount != null && rawAmount !is JsonNull) {
            val amount = numberOf(rawAmount)?.takeIf { it >= 0 } ?: run {
                warnings += ImportWarning(ImportWarningReason.INVALID_REPS, detail = "$label: $rawAmount")
                return null
            }
            if (isTimed) {
                val inMinutes = set.string("time_unit")?.lowercase()?.startsWith("min") == true
                durationSeconds = kotlin.math.round(if (inMinutes) amount * 60 else amount).toInt()
            } else {
                reps = amount.takeIf { it == kotlin.math.floor(it) && it <= Int.MAX_VALUE }?.toInt() ?: run {
                    warnings += ImportWarning(ImportWarningReason.INVALID_REPS, detail = "$label: $rawAmount")
                    return null
                }
            }
        }
        if ((reps ?: 0) == 0 && (durationSeconds ?: 0) == 0) {
            warnings += ImportWarning(ImportWarningReason.NOT_COMPLETED, detail = label)
            return null
        }
        val heaviest = maxOf(weightKg ?: 0.0, assistedKg ?: 0.0)
        if (heaviest > ImportValues.MAX_WEIGHT_KG || (reps ?: 0) > ImportValues.MAX_REPS ||
            (durationSeconds ?: 0) > ImportValues.MAX_SET_SECONDS
        ) {
            warnings += ImportWarning(ImportWarningReason.IMPLAUSIBLE_VALUE, detail = label)
            return null
        }
        return ImportedSet(
            weightKg = weightKg,
            reps = reps,
            durationSeconds = durationSeconds,
            isWarmup = set.boolean("isWarmup") == true,
            rpe = set["rpe"]?.let(::numberOf)?.takeIf { it in 0.0..10.0 },
            assistedKg = assistedKg,
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.ifEmpty { null }

    private fun JsonObject.boolean(key: String): Boolean? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        if (primitive is JsonNull) return null
        return primitive.content.lowercase().toBooleanStrictOrNull()
    }

    private fun numberOf(element: JsonElement): Double? {
        val primitive = element as? JsonPrimitive ?: return null
        if (primitive is JsonNull) return null
        return if (primitive.isString) ImportValues.decimal(primitive.content) else primitive.content.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** An ISO instant (`2025-08-23T18:45:00Z`) or epoch milliseconds / seconds. */
    private fun instantOf(element: JsonElement): Instant? {
        val primitive = element as? JsonPrimitive ?: return null
        if (primitive is JsonNull) return null
        if (primitive.isString) {
            return try {
                Instant.parse(primitive.content.trim())
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        val number = primitive.content.toLongOrNull() ?: return null
        return if (number > 100_000_000_000L) Instant.fromEpochMilliseconds(number) else Instant.fromEpochSeconds(number)
    }

    private fun midnightOf(dateKey: String): LocalDateTime? = try {
        LocalDateTime(LocalDate.parse(dateKey.trim()), LocalTime(0, 0))
    } catch (_: IllegalArgumentException) {
        null
    }
}

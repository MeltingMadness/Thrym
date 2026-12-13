package com.thrym.shared.catalog

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.store.DefaultExerciseCatalog

/**
 * One versioned change to the built-in exercises of existing data.
 *
 * A fresh install seeds the current catalog and needs no step. Steps bring data up to date that
 * was created with an older catalog: an installation that predates the change, or a backup that
 * was exported before it.
 */
interface BuiltInCatalogStep {
    /** Catalog version this step leads to. Steps run in ascending order of their version. */
    val version: Int

    /**
     * Returns [exercises] with this step applied.
     *
     * New rows carry id 0; [BuiltInCatalogUpgrades] assigns their ids. A step must not remove
     * rows or change ids, and it has to be idempotent: applied to its own result it changes
     * nothing. It must leave alone what it does not own, that is custom exercises and built-in
     * rows the user has changed (iOS lets users rename and edit built-in exercises).
     *
     * A later step that moves built-in exercises to other muscle groups changes a row only while
     * it is still a built-in (`isCustom == false`) with its canonical name and the old groups.
     */
    fun apply(exercises: List<BackupExercise>): List<BackupExercise>
}

/**
 * Adds built-in exercises that the data does not have yet.
 *
 * An exercise is skipped if any row, custom or built-in, active or archived, already carries its
 * German canonical name or its English display name (compared with
 * [BuiltInExerciseNameTable.matchKey]). The existing row is never renamed, merged or converted.
 */
class AddBuiltInExercises(
    override val version: Int,
    val exercises: List<BackupExercise>,
) : BuiltInCatalogStep {
    init {
        exercises.forEach { exercise ->
            require(!exercise.isCustom) { "${exercise.name} is not a built-in exercise" }
            requireNotNull(BuiltInExerciseNameTable.forCanonicalName(exercise.name)) {
                "${exercise.name} is missing in BuiltInExerciseNameTable"
            }
        }
    }

    override fun apply(exercises: List<BackupExercise>): List<BackupExercise> {
        val takenNames = exercises.mapTo(mutableSetOf()) { BuiltInExerciseNameTable.matchKey(it.name) }
        val additions = this.exercises.mapNotNull { addition ->
            val names = listOf(addition.name, requireNotNull(BuiltInExerciseNameTable.forCanonicalName(addition.name)).englishName)
                .map(BuiltInExerciseNameTable::matchKey)
            if (names.any { it in takenNames }) {
                null
            } else {
                takenNames += names
                addition.copy(id = 0L, isCustom = false, isArchived = false)
            }
        }
        return exercises + additions
    }

    companion object {
        /** Step that adds the built-ins with these canonical names, as [DefaultExerciseCatalog] defines them. */
        fun fromDefaultCatalog(version: Int, vararg canonicalNames: String): AddBuiltInExercises {
            val catalog = DefaultExerciseCatalog.exercises().associateBy { it.name }
            return AddBuiltInExercises(
                version = version,
                exercises = canonicalNames.map { name ->
                    requireNotNull(catalog[name]) { "$name is not in DefaultExerciseCatalog" }
                },
            )
        }
    }
}

/**
 * Moves built-in exercises to other muscle groups.
 *
 * A row changes only while it is still the built-in it was: `isCustom == false`, its canonical
 * German name, and exactly the primary and secondary groups listed in [changes] as `from`
 * (secondary groups compared as a set, ignoring order, case and blanks: the iOS editor re-sorts
 * them on every save without the user changing a group). A renamed or re-grouped
 * built-in (iOS lets users edit built-ins) and every custom exercise stay as they are. Applied to
 * its own result the step finds no row in the old form, so it is idempotent.
 */
class ReassignBuiltInMuscleGroups(
    override val version: Int,
    val changes: List<Change>,
) : BuiltInCatalogStep {
    /** Primary group and comma-separated secondary groups as stored. */
    data class MuscleGroups(val primary: String, val secondary: String)

    data class Change(val name: String, val from: MuscleGroups, val to: MuscleGroups)

    private val changeByName: Map<String, Change> = changes.associateBy { it.name }

    init {
        require(changeByName.size == changes.size) { "Every built-in may be listed only once" }
        changes.forEach { change ->
            requireNotNull(BuiltInExerciseNameTable.forCanonicalName(change.name)) {
                "${change.name} is missing in BuiltInExerciseNameTable"
            }
        }
    }

    override fun apply(exercises: List<BackupExercise>): List<BackupExercise> = exercises.map { row ->
        val change = changeByName[row.name]
        if (row.isCustom || change == null || !row.has(change.from)) {
            row
        } else {
            row.copy(primaryMuscleGroup = change.to.primary, secondaryMuscleGroups = change.to.secondary)
        }
    }

    private fun BackupExercise.has(groups: MuscleGroups): Boolean =
        normalize(primaryMuscleGroup) == normalize(groups.primary) &&
            secondaryList(secondaryMuscleGroups).sorted() == secondaryList(groups.secondary).sorted()

    private fun normalize(code: String): String = code.trim().uppercase()

    private fun secondaryList(raw: String): List<String> =
        raw.split(',').map(::normalize).filter { it.isNotEmpty() }

    companion object {
        /**
         * Step that moves each built-in in [previous] (canonical name to its old primary and
         * secondary groups) to the groups [DefaultExerciseCatalog] now defines for it.
         */
        fun fromDefaultCatalog(version: Int, previous: Map<String, MuscleGroups>): ReassignBuiltInMuscleGroups {
            val catalog = DefaultExerciseCatalog.exercises().associateBy { it.name }
            return ReassignBuiltInMuscleGroups(
                version = version,
                changes = previous.map { (name, from) ->
                    val current = requireNotNull(catalog[name]) { "$name is not in DefaultExerciseCatalog" }
                    Change(name, from, MuscleGroups(current.primaryMuscleGroup, current.secondaryMuscleGroups))
                },
            )
        }
    }
}

/**
 * Built-in leg exercises as IronLog and catalog versions 1 and 2 grouped them, before BEINE was
 * split into QUADRIZEPS and BEINBIZEPS (catalog version 3). Their new groups are in
 * [DefaultExerciseCatalog].
 */
val LEGS_BEFORE_SPLIT: Map<String, ReassignBuiltInMuscleGroups.MuscleGroups> = listOf(
    "Kreuzheben" to ("RUECKEN" to "BEINE,GESAESS,CORE"),
    "Kniebeuge (Langhantel)" to ("BEINE" to "GESAESS,CORE"),
    "Frontkniebeuge" to ("BEINE" to "CORE,GESAESS"),
    "Rumänisches Kreuzheben" to ("BEINE" to "GESAESS,RUECKEN"),
    "Rumänisches Kreuzheben (Kurzhantel)" to ("BEINE" to "GESAESS,RUECKEN"),
    "Beinpresse" to ("BEINE" to "GESAESS"),
    "Hackenschmidt" to ("BEINE" to "GESAESS"),
    "Ausfallschritte (Langhantel)" to ("BEINE" to "GESAESS"),
    "Ausfallschritte (Kurzhantel)" to ("BEINE" to "GESAESS"),
    "Bulgarische Kniebeuge" to ("BEINE" to "GESAESS"),
    "Beinstrecker" to ("BEINE" to ""),
    "Beinbeuger liegend" to ("BEINE" to ""),
    "Beinbeuger sitzend" to ("BEINE" to ""),
    "Goblet Squat" to ("BEINE" to "GESAESS,CORE"),
    "Sumo Kreuzheben" to ("BEINE" to "GESAESS,RUECKEN"),
    "Hip Thrust (Langhantel)" to ("GESAESS" to "BEINE"),
    "Hip Thrust (Maschine)" to ("GESAESS" to "BEINE"),
).associate { (name, groups) -> name to ReassignBuiltInMuscleGroups.MuscleGroups(groups.first, groups.second) }

/**
 * Outcome of [BuiltInCatalogUpgrades.upgrade].
 *
 * [exercises] is the complete upgraded list: existing rows keep their position and id, new rows
 * follow with fresh ids above the largest existing one. [added] and [updated] list the same rows
 * once more for platforms that write changes row by row (Android/Room). Room may assign other ids
 * to [added] rows; nothing refers to them yet.
 */
data class BuiltInCatalogUpgradeResult(
    val exercises: List<BackupExercise>,
    val added: List<BackupExercise>,
    val updated: List<BackupExercise>,
    /** Catalog version the data has after the upgrade. */
    val version: Int,
) {
    val changed: Boolean get() = added.isNotEmpty() || updated.isNotEmpty()
}

/**
 * Keeps the built-in exercise catalog of existing data current on both platforms.
 *
 * Versions: [BASELINE_VERSION] is the catalog IronLog shipped (79 exercises). Every [steps] entry
 * raises the version: 2 adds two core exercises, 3 moves the built-in leg exercises from BEINE to
 * QUADRIZEPS and BEINBIZEPS, 4 adds the assisted and the negative bodyweight exercises, 5 adds 24
 * exercises from common programs, 6 adds 14 cardio exercises. Each platform records the version
 * its local data has reached outside the data itself and outside backups (Android:
 * SharedPreferences, iOS: UserDefaults, see [BuiltInCatalogVersionStore]):
 *
 * - **App start:** [upgradeInstalled] runs only the steps above the recorded version, once per
 *   version. On iOS a user may rename a built-in exercise; matching by name on every start would
 *   add the renamed exercise again.
 * - **Backup import:** a backup does not record a catalog version, so [upgradeImported] runs
 *   every step from the baseline. An old IronLog backup thus gets the exercises it lacks; the
 *   name check keeps a backup that has them from gaining duplicates. The recorded local version
 *   stays as it is, because the imported data is current afterwards. Known limit: a backup in
 *   which the user renamed one of the added built-ins (iOS only) gets it once more on import.
 * - **Recovery restore:** iOS stores the local version with each recovery point and passes it to
 *   [upgradeImported], so a restore brings the point back as saved and runs only newer steps.
 *   Android's recovery files carry no version and restore from the baseline. That is safe there
 *   because Android users cannot rename or edit built-in exercises: the name check finds every
 *   added built-in, and a step that rewrites built-ins only touches rows still in their old form.
 *
 * To add a step, append it to [steps] with the next version. Nothing else changes: the
 * platforms run whatever lies above their recorded version.
 */
object BuiltInCatalogUpgrades {
    /** Catalog version of IronLog and of data that never recorded one. */
    const val BASELINE_VERSION: Int = 1

    val steps: List<BuiltInCatalogStep> = listOf(
        AddBuiltInExercises.fromDefaultCatalog(
            version = 2,
            "Antirotations-Kabelzug (einarmig)",
            "Pallof Press",
        ),
        // Robert's wish: quads and hamstrings instead of one "Beine" group.
        ReassignBuiltInMuscleGroups.fromDefaultCatalog(version = 3, previous = LEGS_BEFORE_SPLIT),
        AddBuiltInExercises.fromDefaultCatalog(
            version = 4,
            "Klimmzug (assistiert)",
            "Klimmzug (Untergriff, assistiert)",
            "Dips (Brust, assistiert)",
            "Dips (Trizeps, assistiert)",
            "Klimmzug (negativ)",
            "Klimmzug (Untergriff, negativ)",
            "Dips (Brust, negativ)",
            "Dips (Trizeps, negativ)",
            "Liegestütze (negativ)",
        ),
        // Exercises that the plan templates and common programs need.
        AddBuiltInExercises.fromDefaultCatalog(
            version = 5,
            "Schrägbankpresse (Maschine)",
            "Überzüge (Kurzhantel)",
            "Pendlay-Rudern",
            "Latdrücken am Kabel",
            "Rudern im Hang",
            "Umsetzen",
            "Good Morning",
            "Shrugs (Langhantel)",
            "Shrugs (Kurzhantel)",
            "Push Press",
            "Seitheben (Maschine)",
            "Trizepsstrecken über Kopf (Kurzhantel)",
            "Trizepsstrecken über Kopf (Kabel)",
            "Preacher Curls (SZ-Stange)",
            "Preacher Curls (Maschine)",
            "Glute Bridge (Langhantel)",
            "Cable Pull-Through",
            "Adduktion (Maschine)",
            "Rumänisches Kreuzheben einbeinig (Kurzhantel)",
            "Step-ups (Kurzhantel)",
            "Kniebeuge (Körpergewicht)",
            "Nordic Curl",
            "Wadenheben stehend (Kurzhantel)",
            "Crunch",
        ),
        // Cardio.
        AddBuiltInExercises.fromDefaultCatalog(
            version = 6,
            "Gehen",
            "Steigungsgehen",
            "Joggen",
            "Laufband",
            "Sprintintervalle",
            "Fahrrad",
            "Ergometer",
            "Air Bike",
            "Rudergerät",
            "Ski-Ergometer",
            "Crosstrainer",
            "Treppensteiger",
            "Seilspringen",
            "Schwimmen",
        ),
    )

    /** Version of the catalog that [DefaultExerciseCatalog] seeds. */
    val currentVersion: Int = steps.maxOfOrNull { it.version } ?: BASELINE_VERSION

    /** App-start upgrade of local data; [recordedVersion] null means the baseline. */
    fun upgradeInstalled(exercises: List<BackupExercise>, recordedVersion: Int?): BuiltInCatalogUpgradeResult =
        upgrade(exercises, recordedVersion ?: BASELINE_VERSION)

    /**
     * Upgrade of an imported backup or a restored recovery point. [catalogVersion] is the version
     * the data is known to have; a backup carries none, so null means the baseline.
     */
    fun upgradeImported(payload: BackupPayloadV1, catalogVersion: Int? = null): BackupPayloadV1 {
        val result = upgrade(payload.exercises, catalogVersion ?: BASELINE_VERSION)
        return if (result.changed) payload.copy(exercises = result.exercises) else payload
    }

    /** Applies every step of [steps] above [fromVersion], in version order. */
    fun upgrade(
        exercises: List<BackupExercise>,
        fromVersion: Int,
        steps: List<BuiltInCatalogStep> = this.steps,
    ): BuiltInCatalogUpgradeResult {
        val pending = steps.filter { it.version > fromVersion }.sortedBy { it.version }
        var current = exercises
        for (step in pending) {
            current = assignIds(before = current, after = step.apply(current))
        }
        val originalById = exercises.associateBy { it.id }
        val added = current.filter { it.id !in originalById }
        val updated = current.filter { row -> originalById[row.id]?.let { it != row } == true }
        return BuiltInCatalogUpgradeResult(
            exercises = current,
            added = added,
            updated = updated,
            version = maxOf(fromVersion, pending.lastOrNull()?.version ?: fromVersion),
        )
    }

    private fun assignIds(before: List<BackupExercise>, after: List<BackupExercise>): List<BackupExercise> {
        val existingIds = after.filter { it.id != 0L }.map { it.id }
        require(existingIds.toSet() == before.map { it.id }.toSet() && existingIds.size == before.size) {
            "A catalog step must keep every existing exercise and its id"
        }
        val usedIds = existingIds.toMutableSet()
        return after.map { row ->
            if (row.id != 0L) {
                row
            } else {
                val id = nextUnusedId(usedIds)
                usedIds += id
                row.copy(id = id)
            }
        }
    }

    private fun nextUnusedId(usedIds: Set<Long>): Long {
        val maximum = usedIds.maxOrNull() ?: 0L
        if (maximum < Long.MAX_VALUE) return maximum + 1L
        return generateSequence(1L) { it + 1L }.first { it !in usedIds }
    }
}

/**
 * Local record of the catalog version the installed data has reached.
 *
 * Deliberately not part of the data or of backups: it describes this installation, not the
 * training history. A missing value means [BuiltInCatalogUpgrades.BASELINE_VERSION].
 */
interface BuiltInCatalogVersionStore {
    fun readVersion(): Int?

    fun writeVersion(version: Int)
}

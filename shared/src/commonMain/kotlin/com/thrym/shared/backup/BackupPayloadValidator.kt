package com.thrym.shared.backup

import com.thrym.shared.readinessdata.ReadinessDataValidator
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.progression.ProgressionSchemes
import com.thrym.shared.workout.SetContent
import com.thrym.shared.workout.SetLoad
import kotlin.math.abs

data class BackupValidationResult(
    val isValid: Boolean,
    val errors: List<String>
)

object BackupPayloadValidator {
    fun validate(payload: BackupPayloadV1, currentSchemaVersion: Int): BackupValidationResult {
        val errors = mutableListOf<String>()

        if (payload.formatVersion != 1) {
            errors += "Unsupported backup format version: ${payload.formatVersion}"
        }
        if (payload.schemaVersion <= 0) {
            errors += "Backup schema version must be positive: ${payload.schemaVersion}"
        }
        if (payload.schemaVersion > currentSchemaVersion) {
            errors += "Backup schema version ${payload.schemaVersion} is newer than app schema $currentSchemaVersion"
        }

        if (payload.exercises.isEmpty()) {
            errors += "Backup contains no exercises; refusing import to avoid wiping the exercise catalog"
        }

        checkDuplicateIds(errors, payload.exercises.map { it.id }, "exercise")
        checkDuplicateIds(errors, payload.workoutSessions.map { it.id }, "workout session")
        checkDuplicateIds(errors, payload.workoutSets.map { it.id }, "workout set")
        checkDuplicateIds(errors, payload.trainingPlans.map { it.id }, "training plan")
        checkDuplicateIds(errors, payload.planExercises.map { it.id }, "plan exercise")
        checkDuplicateIds(errors, payload.personalRecords.map { it.id }, "personal record")
        checkDuplicateIds(errors, payload.metaTrainingPlans.map { it.id }, "meta training plan")
        checkDuplicateIds(errors, payload.metaPlanItems.map { it.id }, "meta plan item")
        checkDuplicateIds(errors, payload.metaPlanSkips.map { it.id }, "meta plan skip")
        checkDuplicateIds(errors, payload.workoutPlanTargets.map { it.id }, "workout plan target")
        checkDuplicateIds(errors, payload.progressionSuggestions.map { it.id }, "progression suggestion")
        checkPositiveIds(errors, payload.exercises.map { it.id }, "exercise")
        checkPositiveIds(errors, payload.workoutSessions.map { it.id }, "workout session")
        checkPositiveIds(errors, payload.workoutSets.map { it.id }, "workout set")
        checkPositiveIds(errors, payload.trainingPlans.map { it.id }, "training plan")
        checkPositiveIds(errors, payload.planExercises.map { it.id }, "plan exercise")
        checkPositiveIds(errors, payload.personalRecords.map { it.id }, "personal record")
        checkPositiveIds(errors, payload.metaTrainingPlans.map { it.id }, "meta training plan")
        checkPositiveIds(errors, payload.metaPlanItems.map { it.id }, "meta plan item")
        checkPositiveIds(errors, payload.metaPlanSkips.map { it.id }, "meta plan skip")
        checkPositiveIds(errors, payload.workoutPlanTargets.map { it.id }, "workout plan target")
        checkPositiveIds(errors, payload.progressionSuggestions.map { it.id }, "progression suggestion")
        checkDuplicateIds(errors, payload.trainingMaxes.map { it.id }, "training max")
        checkPositiveIds(errors, payload.trainingMaxes.map { it.id }, "training max")

        if (payload.schemaVersion < 14 && (payload.planExercises.any { it.setTargets.isNotEmpty() } || payload.workoutPlanTargets.any { it.setTargets.isNotEmpty() })) {
            errors += "Individual set targets require backup schema 14"
        }
        // Per-exercise rest is a schema-16 field. Older payloads must not carry it.
        if (payload.schemaVersion < PLAN_REST_BACKUP_SCHEMA_VERSION &&
            (payload.planExercises.any { it.restSeconds != null } || payload.workoutPlanTargets.any { it.restSeconds != null })
        ) {
            errors += "Schema ${payload.schemaVersion} backup contains per-exercise rest times"
        }
        // The load distribution is a schema-17 field. Older payloads must not carry it.
        if (payload.schemaVersion < LOAD_DISTRIBUTION_BACKUP_SCHEMA_VERSION &&
            (payload.exercises.any { it.loadDistribution } || payload.workoutSets.any { it.hasLoadParts })
        ) {
            errors += "Schema ${payload.schemaVersion} backup contains load distributions"
        }
        if (payload.schemaVersion < TRAINING_MAX_BACKUP_SCHEMA_VERSION) checkNoSchema18Data(errors, payload)
        if (payload.schemaVersion < EXERCISE_SWAP_BACKUP_SCHEMA_VERSION) checkNoSchema19Data(errors, payload)
        // Imports drop inconsistent distributions before they get here
        // (withConsistentLoadDistributions); a remaining one is a programming error.
        payload.workoutSets.forEach { set ->
            if (!com.thrym.shared.workout.LoadDistribution.isConsistent(set)) {
                errors += "Workout set ${set.id} has a load distribution that does not add up to its weight"
            }
        }
        payload.planExercises.forEach { planExercise ->
            if (!com.thrym.shared.plans.PlanRestTime.isValidOrDefault(planExercise.restSeconds)) {
                errors += "Plan exercise ${planExercise.id} has an invalid rest time ${planExercise.restSeconds}"
            }
        }
        payload.workoutPlanTargets.forEach { target ->
            if (!com.thrym.shared.plans.PlanRestTime.isValidOrDefault(target.restSeconds)) {
                errors += "Workout plan target ${target.id} has an invalid rest time ${target.restSeconds}"
            }
        }
        if (payload.schemaVersion < PROGRESSION_SCHEMA_VERSION) {
            if (payload.workoutPlanTargets.isNotEmpty()) {
                errors += "Schema ${payload.schemaVersion} backup contains workout plan targets"
            }
            if (payload.progressionSuggestions.isNotEmpty()) {
                errors += "Schema ${payload.schemaVersion} backup contains progression suggestions"
            }
            payload.planExercises.forEach { planExercise ->
                if (planExercise.progression != BackupProgressionConfig()) {
                    errors += "Schema ${payload.schemaVersion} plan exercise ${planExercise.id} contains progression metadata"
                }
            }
            payload.workoutSets.forEach { set ->
                if (set.planTargetSnapshotId != null) {
                    errors += "Schema ${payload.schemaVersion} workout set ${set.id} contains a target snapshot link"
                }
            }
        }

        if (payload.schemaVersion < SESSION_DELOAD_BACKUP_SCHEMA_VERSION) {
            payload.workoutSessions.forEach { session ->
                if (session.isDeload != null) {
                    errors += "Schema ${payload.schemaVersion} workout session ${session.id} contains a deload context"
                }
            }
        }

        // Readiness data is a schema-13 side channel. A payload that claims an
        // older schema must not smuggle it in, and a newer payload is already
        // rejected above.
        if (payload.schemaVersion < READINESS_BACKUP_SCHEMA_VERSION &&
            (payload.readinessData.checkIns.isNotEmpty() || payload.readinessData.setIntentions.isNotEmpty())
        ) {
            errors += "Schema ${payload.schemaVersion} backup contains readiness data"
        }

        val exerciseIds = payload.exercises.map { it.id }.toSet()
        val sessionIds = payload.workoutSessions.map { it.id }.toSet()
        val planIds = payload.trainingPlans.map { it.id }.toSet()
        val metaPlanIds = payload.metaTrainingPlans.map { it.id }.toSet()
        val sessionsById = payload.workoutSessions.associateBy { it.id }
        val setsById = payload.workoutSets.associateBy { it.id }
        val targetsById = payload.workoutPlanTargets.associateBy { it.id }

        payload.workoutSets.forEach { set ->
            val rawSetType = set.setType
            val resolvedSetType = set.resolvedSetType()
            if (rawSetType != null && rawSetType !in SUPPORTED_BACKUP_SET_TYPES) {
                errors += "Workout set ${set.id} has unknown set type: $rawSetType"
            }
            if (payload.schemaVersion >= SET_TYPE_BACKUP_SCHEMA_VERSION && rawSetType == null) {
                errors += "Schema ${payload.schemaVersion} workout set ${set.id} is missing set type"
            }
            if (payload.schemaVersion < SET_TYPE_BACKUP_SCHEMA_VERSION &&
                rawSetType != null && rawSetType != NORMAL_SET_TYPE
            ) {
                errors += "Schema ${payload.schemaVersion} workout set ${set.id} contains set type $rawSetType"
            }
            if (set.hasConflictingWarmupFlag()) {
                errors += "Workout set ${set.id} has conflicting setType $rawSetType and isWarmup flag"
            }
            if (resolvedSetType !in SUPPORTED_BACKUP_SET_TYPES) {
                errors += "Workout set ${set.id} has unknown resolved set type: $resolvedSetType"
            }
            if (!SetContent.isConsistent(resolvedSetType, set.reps, set.weightKg, set.cardio)) {
                errors += "Workout set ${set.id} has invalid cardio values"
            }
        }

        val activeSessions = payload.workoutSessions.count { it.endTime == null }
        if (activeSessions > 1) {
            errors += "Backup contains more than one active session"
        }

        payload.workoutSets.forEach { set ->
            if (set.sessionId !in sessionIds) {
                errors += "Workout set ${set.id} references missing session ${set.sessionId}"
            }
            if (set.exerciseId !in exerciseIds) {
                errors += "Workout set ${set.id} references missing exercise ${set.exerciseId}"
            }
            set.planTargetSnapshotId?.let { snapshotId ->
                val target = targetsById[snapshotId]
                if (target == null) {
                    errors += "Workout set ${set.id} references missing target snapshot $snapshotId"
                } else if (target.sessionId != set.sessionId || target.exerciseId != set.exerciseId) {
                    errors += "Workout set ${set.id} does not match target snapshot $snapshotId"
                }
            }
        }

        payload.workoutSessions.forEach { session ->
            if (session.planId != null && session.planId !in planIds) {
                errors += "Workout session ${session.id} references missing plan ${session.planId}"
            }
            if (session.metaPlanId != null && session.metaPlanId !in metaPlanIds) {
                errors += "Workout session ${session.id} references missing meta plan ${session.metaPlanId}"
            }
        }

        checkDuplicateKeys(
            errors = errors,
            values = payload.planExercises,
            key = { it.planId to it.orderIndex },
            label = "plan exercise plan/order"
        )
        payload.planExercises.forEach { planExercise ->
            if (!PlannedSets.valid(planExercise.setTargets) ||
                !ProgressionSchemes.allowsPlanTargets(planExercise.progression.scheme, planExercise.targetSets, planExercise.setTargets)
            ) {
                errors += "Invalid individual set targets for plan exercise ${planExercise.id}"
            }
            checkReferences(errors, planExercise.setTargets, planExercise.exerciseId, exerciseIds, "Plan exercise ${planExercise.id}")
            if (planExercise.planId !in planIds) {
                errors += "Plan exercise ${planExercise.id} references missing plan ${planExercise.planId}"
            }
            if (planExercise.exerciseId !in exerciseIds) {
                errors += "Plan exercise ${planExercise.id} references missing exercise ${planExercise.exerciseId}"
            }
            validateTarget(
                errors = errors,
                target = BackupProgressionTarget(
                    sets = planExercise.targetSets,
                    reps = planExercise.targetReps,
                    weightKg = planExercise.targetWeightKg
                ),
                config = planExercise.progression,
                label = "Plan exercise ${planExercise.id}"
            )
        }

        payload.personalRecords.forEach { record ->
            if (record.exerciseId !in exerciseIds) {
                errors += "Personal record ${record.id} references missing exercise ${record.exerciseId}"
            }
        }

        checkDuplicateKeys(
            errors = errors,
            values = payload.metaPlanItems,
            key = { it.metaPlanId to it.orderIndex },
            label = "meta plan item meta plan/order"
        )
        payload.metaPlanItems.forEach { item ->
            if (item.metaPlanId !in metaPlanIds) {
                errors += "Meta plan item ${item.id} references missing meta plan ${item.metaPlanId}"
            }
            if (item.trainingPlanId !in planIds) {
                errors += "Meta plan item ${item.id} references missing training plan ${item.trainingPlanId}"
            }
        }

        // Historical skips may remain valid after rotation editing, so they only
        // need their parent plan IDs; they must not match a current item.
        payload.metaPlanSkips.forEach { skip ->
            if (skip.metaPlanId !in metaPlanIds) {
                errors += "Meta plan skip ${skip.id} references missing meta plan ${skip.metaPlanId}"
            }
            if (skip.trainingPlanId !in planIds) {
                errors += "Meta plan skip ${skip.id} references missing training plan ${skip.trainingPlanId}"
            }
        }

        checkDuplicateKeys(
            errors = errors,
            values = payload.workoutPlanTargets,
            key = { it.sessionId to it.orderIndex },
            label = "workout plan target session/order"
        )
        payload.workoutPlanTargets.forEach { target ->
            if (!PlannedSets.validInWorkout(target.setTargets) ||
                !ProgressionSchemes.allowsWorkoutTargets(target.progression.scheme, target.target.sets, target.setTargets)
            ) {
                errors += "Invalid individual set targets for workout target ${target.id}"
            }
            checkReferences(errors, target.setTargets, target.exerciseId, exerciseIds, "Workout plan target ${target.id}")
            if (target.orderIndex < 0) {
                errors += "Workout plan target ${target.id} has a negative order index"
            }
            val session = sessionsById[target.sessionId]
            if (session == null) {
                errors += "Workout plan target ${target.id} references missing session ${target.sessionId}"
            } else if (session.planId == null || session.planId != target.planId) {
                errors += "Workout plan target ${target.id} does not match session plan ${session.planId}"
            }
            if (target.planId !in planIds) {
                errors += "Workout plan target ${target.id} references missing plan ${target.planId}"
            }
            if (target.exerciseId !in exerciseIds) {
                errors += "Workout plan target ${target.id} references missing exercise ${target.exerciseId}"
            }
            validateTarget(
                errors = errors,
                target = target.target,
                config = target.progression,
                label = "Workout plan target ${target.id}"
            )
        }

        checkDuplicateKeys(
            errors = errors,
            values = payload.progressionSuggestions,
            key = { it.sourceTargetSnapshotId to it.sourceProgression.ruleRevision },
            label = "progression suggestion target/revision"
        )
        payload.progressionSuggestions.forEach { suggestion ->
            validateSuggestion(
                errors = errors,
                suggestion = suggestion,
                sessionsById = sessionsById,
                setsById = setsById,
                targetsById = targetsById,
                planIds = planIds,
                exerciseIds = exerciseIds
            )
        }

        validateReadinessData(errors, payload.readinessData, setsById.keys)
        validateTrainingMaxData(errors, payload, exerciseIds)
        validateExerciseSwapData(errors, payload, exerciseIds)

        return BackupValidationResult(
            isValid = errors.isEmpty(),
            errors = errors
        )
    }

    /** Training maxes, plan categories, cardio and the schemes based on them came with schema 18. */
    private fun checkNoSchema18Data(errors: MutableList<String>, payload: BackupPayloadV1) {
        fun reject(what: String) {
            errors += "Schema ${payload.schemaVersion} backup contains $what"
        }
        if (payload.trainingMaxes.isNotEmpty()) reject("training maxes")
        if (payload.planExercises.any { PlannedSets.usesTrainingMaxFields(it.setTargets) } ||
            payload.workoutPlanTargets.any { PlannedSets.usesTrainingMaxFields(it.setTargets) }
        ) {
            reject("set targets with percentages, weeks, AMRAP or cardio")
        }
        val schemes = payload.planExercises.map { it.progression.scheme } +
            payload.workoutPlanTargets.map { it.progression.scheme }
        if (schemes.any(ProgressionSchemes::isTrainingMax)) reject("training max progressions")
        if (payload.metaTrainingPlans.any { it.hasProgramPosition }) reject("program weeks")
        if (payload.trainingPlans.any { it.category != null } || payload.metaTrainingPlans.any { it.category != null }) {
            reject("plan categories")
        }
        if (payload.workoutSets.any { it.cardio != null } || payload.exercises.any { SetLoad.isCardio(it.category) }) {
            reject("cardio")
        }
    }

    /** History exclusions, exercise replacements and alternatives came with schema 19. */
    private fun checkNoSchema19Data(errors: MutableList<String>, payload: BackupPayloadV1) {
        fun reject(what: String) {
            errors += "Schema ${payload.schemaVersion} backup contains $what"
        }
        if (payload.workoutSets.any { it.excludedFromExerciseHistory }) reject("exercise history exclusions")
        if (payload.workoutPlanTargets.any { it.replacementExerciseId != null || it.replacementCountsForHistory != null }) {
            reject("exercise replacements")
        }
        if (payload.planExercises.any { it.alternativeExerciseIds.isNotEmpty() } ||
            payload.workoutPlanTargets.any { it.alternativeExerciseIds.isNotEmpty() }
        ) {
            reject("exercise alternatives")
        }
    }

    private fun validateTrainingMaxData(
        errors: MutableList<String>,
        payload: BackupPayloadV1,
        exerciseIds: Set<Long>
    ) {
        payload.trainingMaxes.forEach { max ->
            if (max.exerciseId !in exerciseIds) {
                errors += "Training max ${max.id} references missing exercise ${max.exerciseId}"
            }
            if (!PlannedSets.isValidTrainingMaxKg(max.valueKg)) errors += "Training max ${max.id} is out of range"
            if (max.recordedAt < 0L) errors += "Training max ${max.id} has a negative time"
        }
        payload.trainingPlans.forEach { plan ->
            if (!PlanCategory.isValid(plan.category)) errors += "Training plan ${plan.id} has an invalid category"
        }
        // A week beyond the program is no error: it is limited when the program is read.
        payload.metaTrainingPlans.forEach { plan ->
            if (!PlanCategory.isValid(plan.category)) errors += "Meta training plan ${plan.id} has an invalid category"
            if (plan.programCycle < 1 || plan.programWeek < 1) {
                errors += "Meta training plan ${plan.id} has an invalid program position"
            }
            if ((plan.programWeekStartedAt ?: 0L) < 0L || (plan.programCycleStartedAt ?: 0L) < 0L) {
                errors += "Meta training plan ${plan.id} has a negative program time"
            }
        }
    }

    /**
     * Replacements, history exclusions and alternatives (schema 19). Deliberately left out: an upper
     * limit of alternatives, archived exercises (the UI filters them) and the rule of one flag per
     * exercise and workout, which the store and the repository enforce.
     */
    private fun validateExerciseSwapData(
        errors: MutableList<String>,
        payload: BackupPayloadV1,
        exerciseIds: Set<Long>
    ) {
        val cardioIds = payload.exercises.filter { SetLoad.isCardio(it.category) }.map { it.id }.toSet()
        fun sameKind(a: Long, b: Long) = (a in cardioIds) == (b in cardioIds)

        payload.workoutSets.forEach { set ->
            val snapshotId = set.planTargetSnapshotId
            if (set.excludedFromExerciseHistory && snapshotId != null) {
                errors += "Workout set ${set.id} is linked to target snapshot $snapshotId and cannot be excluded from exercise history"
            }
        }
        payload.workoutPlanTargets.forEach { target ->
            val label = "Workout plan target ${target.id}"
            if ((target.replacementExerciseId == null) != (target.replacementCountsForHistory == null)) {
                errors += "$label has an incomplete replacement"
            }
            target.replacementExerciseId?.let { replacement ->
                when {
                    replacement == target.exerciseId -> errors += "$label is replaced by its own exercise"
                    replacement !in exerciseIds -> errors += "$label references missing replacement exercise $replacement"
                    target.exerciseId in exerciseIds && !sameKind(replacement, target.exerciseId) ->
                        errors += "$label is replaced by exercise $replacement of another kind"
                }
            }
        }
        checkDuplicateKeys(
            errors,
            payload.workoutPlanTargets.filter { it.replacementExerciseId != null },
            { it.sessionId to it.replacementExerciseId },
            "workout plan target session/replacement"
        )
        payload.planExercises.forEach { planExercise ->
            checkAlternatives(
                errors, planExercise.alternativeExerciseIds, planExercise.exerciseId, exerciseIds, ::sameKind,
                "Plan exercise ${planExercise.id}"
            )
        }
        payload.workoutPlanTargets.forEach { target ->
            checkAlternatives(
                errors, target.alternativeExerciseIds, target.exerciseId, exerciseIds, ::sameKind,
                "Workout plan target ${target.id}"
            )
        }
    }

    private fun checkAlternatives(
        errors: MutableList<String>,
        ids: List<Long>,
        ownExerciseId: Long,
        exerciseIds: Set<Long>,
        sameKind: (Long, Long) -> Boolean,
        label: String
    ) {
        ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.forEach { id ->
            errors += "$label lists exercise $id twice as an alternative"
        }
        ids.distinct().forEach { id ->
            when {
                id == ownExerciseId -> errors += "$label lists its own exercise as an alternative"
                id !in exerciseIds -> errors += "$label lists missing alternative exercise $id"
                ownExerciseId in exerciseIds && !sameKind(id, ownExerciseId) ->
                    errors += "$label lists alternative exercise $id of another kind"
            }
        }
    }

    private fun checkReferences(
        errors: MutableList<String>,
        targets: List<com.thrym.shared.plans.PlannedSet>,
        ownExerciseId: Long,
        exerciseIds: Set<Long>,
        label: String
    ) {
        PlannedSets.referencedExerciseIds(targets).forEach { id ->
            if (id == ownExerciseId) errors += "$label refers to the training max of its own exercise by id"
            if (id !in exerciseIds) errors += "$label refers to the training max of missing exercise $id"
        }
    }

    /**
     * Validates the additive readiness side channel and its references.
     *
     * The embedded document owns its own scale/date/duplicate rules; the backup
     * layer only additionally guarantees that every per-set intention points at a
     * workout set that is actually part of this payload. A dangling intention is a
     * hard error so an import cannot leave orphaned readiness rows behind.
     */
    private fun validateReadinessData(
        errors: MutableList<String>,
        readinessData: com.thrym.shared.readinessdata.ReadinessData,
        setIds: Set<Long>
    ) {
        val readinessValidation = ReadinessDataValidator.validate(readinessData)
        readinessValidation.errors.forEach { message ->
            errors += "Readiness data is invalid: $message"
        }
        readinessData.setIntentions.forEach { record ->
            if (record.setId !in setIds) {
                errors += "Set intention references missing workout set ${record.setId}"
            }
        }
    }

    private fun checkDuplicateIds(
        errors: MutableList<String>,
        ids: List<Long>,
        label: String
    ) {
        ids.groupingBy { it }
            .eachCount()
            .filterValues { it > 1 }
            .keys
            .sorted()
            .forEach { id ->
                errors += "Backup contains duplicate $label id: $id"
            }
    }

    private fun checkPositiveIds(
        errors: MutableList<String>,
        ids: List<Long>,
        label: String
    ) {
        ids.filter { it <= 0L }.sorted().forEach { id ->
            errors += "$label id must be positive: $id"
        }
    }

    private fun <T, K> checkDuplicateKeys(
        errors: MutableList<String>,
        values: List<T>,
        key: (T) -> K,
        label: String
    ) {
        values.groupingBy(key)
            .eachCount()
            .filterValues { it > 1 }
            .keys
            .forEach { duplicate ->
                errors += "Backup contains duplicate $label: $duplicate"
            }
    }

    private fun validateSuggestion(
        errors: MutableList<String>,
        suggestion: BackupProgressionSuggestion,
        sessionsById: Map<Long, BackupWorkoutSession>,
        setsById: Map<Long, BackupWorkoutSet>,
        targetsById: Map<Long, BackupWorkoutPlanTarget>,
        planIds: Set<Long>,
        exerciseIds: Set<Long>
    ) {
        if (suggestion.orderIndex < 0) {
            errors += "Progression suggestion ${suggestion.id} has a negative order index"
        }
        val session = sessionsById[suggestion.sourceSessionId]
        if (session == null) {
            errors += "Progression suggestion ${suggestion.id} references missing source session ${suggestion.sourceSessionId}"
        } else if (session.endTime == null) {
            errors += "Progression suggestion ${suggestion.id} references an active source session"
        }
        if (suggestion.planId !in planIds) {
            errors += "Progression suggestion ${suggestion.id} references missing plan ${suggestion.planId}"
        }
        if (suggestion.exerciseId !in exerciseIds) {
            errors += "Progression suggestion ${suggestion.id} references missing exercise ${suggestion.exerciseId}"
        }

        val sourceTarget = targetsById[suggestion.sourceTargetSnapshotId]
        if (sourceTarget == null) {
            errors += "Progression suggestion ${suggestion.id} references missing source target ${suggestion.sourceTargetSnapshotId}"
        } else if (
            suggestion.sourceSessionId != sourceTarget.sessionId ||
            suggestion.planId != sourceTarget.planId ||
            suggestion.exerciseId != sourceTarget.exerciseId ||
            suggestion.orderIndex != sourceTarget.orderIndex ||
            suggestion.supersetGroupId != sourceTarget.supersetGroupId ||
            suggestion.sourceTarget != sourceTarget.target ||
            suggestion.sourceProgression != sourceTarget.progression
        ) {
            errors += "Progression suggestion ${suggestion.id} does not match source target ${sourceTarget.id}"
        }

        validateTarget(
            errors = errors,
            target = suggestion.sourceTarget,
            config = suggestion.sourceProgression,
            label = "Progression suggestion ${suggestion.id} source"
        )
        suggestion.suggestedTarget?.let {
            validateTargetOnly(errors, it, "Progression suggestion ${suggestion.id} suggested target")
        }
        suggestion.finalTarget?.let {
            validateTargetOnly(errors, it, "Progression suggestion ${suggestion.id} final target")
        }
        if (ProgressionSchemes.hasNoTargetSuggestion(suggestion.sourceProgression.scheme)) {
            errors += "Progression suggestion ${suggestion.id} stores an outcome for a ${suggestion.sourceProgression.scheme} target"
        }

        val countedIds = suggestion.countedSetIds
        if (countedIds.any { it <= 0L }) {
            errors += "Progression suggestion ${suggestion.id} has non-positive evidence ids"
        }
        if (countedIds.distinct().size != countedIds.size) {
            errors += "Progression suggestion ${suggestion.id} has duplicate evidence ids"
        }
        countedIds.forEach { setId ->
            val set = setsById[setId]
            val belongs = set != null &&
                set.planTargetSnapshotId == suggestion.sourceTargetSnapshotId &&
                set.sessionId == suggestion.sourceSessionId &&
                set.exerciseId == suggestion.exerciseId
            when {
                // Pending rows are actionable and therefore must retain complete evidence.
                // Once a row is no longer pending (decided, informational, or stale), its
                // counted ids remain historical provenance; the referenced set may
                // legitimately have been deleted later without changing the source
                // target/configuration snapshot. A set of something else behind such an id is
                // the same case: Android gave ids of deleted sets out again after an import.
                !belongs && suggestion.status != "PENDING" -> Unit
                set == null -> {
                    errors += "Progression suggestion ${suggestion.id} references missing workout set $setId"
                }
                !com.thrym.shared.progression.isProgressionWorkSet(set.resolvedSetType(), suggestion.sourceProgression.ruleRevision) -> {
                    errors += "Progression suggestion ${suggestion.id} references ${set.resolvedSetType()} set $setId"
                }
                !belongs -> {
                    errors += "Workout set $setId does not belong to progression suggestion ${suggestion.id}"
                }
            }
        }

        if (suggestion.outcomeType !in OUTCOME_TYPES) {
            errors += "Unknown progression outcome type: ${suggestion.outcomeType}"
        }
        if (suggestion.reasonCode !in REASON_CODES) {
            errors += "Unknown progression reason code: ${suggestion.reasonCode}"
        }
        if (suggestion.streakEffect !in STREAK_EFFECTS) {
            errors += "Unknown progression streak effect: ${suggestion.streakEffect}"
        }
        if (suggestion.status !in STATUSES) {
            errors += "Unknown progression suggestion status: ${suggestion.status}"
        }
        suggestion.reasonArguments.forEach { (key, value) ->
            if (key !in REASON_ARGUMENT_KEYS) {
                errors += "Unknown progression reason argument: $key"
            }
            if (!value.isFinite()) {
                errors += "Progression reason argument $key must be finite"
            }
        }

        when (suggestion.outcomeType) {
            "PROPOSE_CHANGE" -> {
                if (suggestion.suggestedTarget == null) {
                    errors += "Proposed progression suggestion ${suggestion.id} has no suggested target"
                }
                if (suggestion.status !in DECISION_STATUSES) {
                    errors += "Proposed progression suggestion ${suggestion.id} has invalid status ${suggestion.status}"
                }
                if (countedIds.size != suggestion.sourceTarget.sets) {
                    errors += "Proposed progression suggestion ${suggestion.id} has incomplete evidence"
                }
            }
            "KEEP_TARGET" -> {
                if (suggestion.suggestedTarget != null) {
                    errors += "Kept progression suggestion ${suggestion.id} has a suggested target"
                }
                if (suggestion.status != "INFORMATIONAL") {
                    errors += "Kept progression suggestion ${suggestion.id} must be informational"
                }
                if (countedIds.size != suggestion.sourceTarget.sets) {
                    errors += "Kept progression suggestion ${suggestion.id} has incomplete evidence"
                }
            }
            "INSUFFICIENT_DATA" -> {
                if (suggestion.suggestedTarget != null) {
                    errors += "Insufficient-data suggestion ${suggestion.id} has a suggested target"
                }
                if (suggestion.status != "INFORMATIONAL") {
                    errors += "Insufficient-data suggestion ${suggestion.id} must be informational"
                }
            }
        }

        validateDecisionState(errors, suggestion)
    }

    private fun validateDecisionState(
        errors: MutableList<String>,
        suggestion: BackupProgressionSuggestion
    ) {
        if (suggestion.createdAtEpochMillis < 0L) {
            errors += "Progression suggestion ${suggestion.id} has a negative creation time"
        }
        val decidedAt = suggestion.decidedAtEpochMillis
        if (decidedAt != null && decidedAt < 0L) {
            errors += "Progression suggestion ${suggestion.id} has a negative decision time"
        }
        if (decidedAt != null && decidedAt < suggestion.createdAtEpochMillis) {
            errors += "Progression suggestion ${suggestion.id} was decided before creation"
        }

        when (suggestion.status) {
            "PENDING", "INFORMATIONAL" -> {
                if (decidedAt != null || suggestion.finalTarget != null) {
                    errors += "Undecided progression suggestion ${suggestion.id} contains decision data"
                }
            }
            "ACCEPTED" -> {
                if (decidedAt == null || suggestion.finalTarget == null) {
                    errors += "Accepted progression suggestion ${suggestion.id} lacks decision data"
                }
                if (suggestion.finalTarget != null &&
                    suggestion.wasEdited != (suggestion.finalTarget != suggestion.suggestedTarget)
                ) {
                    errors += "Accepted progression suggestion ${suggestion.id} has inconsistent edit state"
                }
            }
            "REJECTED", "STALE" -> {
                if (decidedAt == null || suggestion.finalTarget != null) {
                    errors += "Rejected or stale progression suggestion ${suggestion.id} has invalid decision data"
                }
            }
        }
        if (suggestion.status != "ACCEPTED" && suggestion.wasEdited) {
            errors += "Non-accepted progression suggestion ${suggestion.id} is marked edited"
        }
    }

    private fun validateTarget(
        errors: MutableList<String>,
        target: BackupProgressionTarget,
        config: BackupProgressionConfig,
        label: String
    ) {
        validateTargetOnly(errors, target, label)
        validateConfig(errors, target, config, label)
    }

    private fun validateTargetOnly(
        errors: MutableList<String>,
        target: BackupProgressionTarget,
        label: String
    ) {
        if (target.sets <= 0) errors += "$label target sets must be positive"
        if (target.reps <= 0) errors += "$label target reps must be positive"
        if (!SetLoad.isValidWeightKg(target.weightKg)) {
            errors += "$label target weight is out of range"
        }
    }

    private fun validateConfig(
        errors: MutableList<String>,
        target: BackupProgressionTarget,
        config: BackupProgressionConfig,
        label: String
    ) {
        if (config.scheme !in SCHEMES) {
            errors += "$label has unknown progression scheme ${config.scheme}"
            return
        }
        if (config.successThreshold !in 1..6 || (config.successThreshold != 1 &&
                (config.scheme != "LINEAR" || config.ruleRevision != 2))) {
            errors += "$label has invalid success threshold"
        }
        if (config.ruleRevision <= 0) {
            errors += "$label progression rule revision must be positive"
        }

        val incrementFieldsPresent = config.incrementValue != null &&
            config.incrementUnit != null &&
            config.incrementKg != null
        val incrementFieldsAllNull = config.incrementValue == null &&
            config.incrementUnit == null &&
            config.incrementKg == null
        val minMaxAllNull = config.minReps == null && config.maxReps == null
        val rpeAllNull = config.targetRpe == null && config.rpeTolerance == null

        if (config.scheme == "MANUAL") {
            if (config.ruleRevision != DEFAULT_RULE_REVISION) {
                errors += "$label manual progression must use rule revision $DEFAULT_RULE_REVISION"
            }
            if (!incrementFieldsAllNull || !minMaxAllNull ||
                config.targetTotalReps != null || !rpeAllNull
            ) {
                errors += "$label manual progression contains active fields"
            }
            if (config.stallThreshold != DEFAULT_STALL_THRESHOLD ||
                config.backoffPercent != DEFAULT_BACKOFF_PERCENT
            ) {
                errors += "$label manual progression does not use default failure policy"
            }
            return
        }

        if (!incrementFieldsPresent) {
            errors += "$label active progression lacks a complete increment"
        } else {
            val incrementValue = requireNotNull(config.incrementValue)
            val incrementUnit = requireNotNull(config.incrementUnit)
            val incrementKg = requireNotNull(config.incrementKg)
            if (!incrementValue.isFinite() || incrementValue <= 0.0) {
                errors += "$label increment value must be finite and positive"
            }
            if (incrementUnit !in UNITS) {
                errors += "$label has unknown increment unit $incrementUnit"
            }
            if (!incrementKg.isFinite() || incrementKg <= 0.0) {
                errors += "$label increment kilograms must be finite and positive"
            }
            if (incrementValue.isFinite() && incrementKg.isFinite() && incrementUnit in UNITS) {
                val converted = if (incrementUnit == "IMPERIAL") {
                    incrementValue / KG_TO_LB
                } else {
                    incrementValue
                }
                if (!converted.isFinite() || abs(converted - incrementKg) > STEP_STORAGE_TOLERANCE_KG) {
                    errors += "$label increment kilograms do not match the original unit"
                }
            }
            if (target.weightKg.isFinite() && incrementKg.isFinite() &&
                target.weightKg + incrementKg <= target.weightKg
            ) {
                errors += "$label increment does not increase target weight"
            }
        }
        if (config.stallThreshold !in 1..6) {
            errors += "$label stall threshold is outside 1..6"
        }
        if (!config.backoffPercent.isFinite() || config.backoffPercent !in 1.0..30.0) {
            errors += "$label backoff percent is outside 1..30"
        }

        when (config.scheme) {
            "LINEAR" -> {
                if (!minMaxAllNull || config.targetTotalReps != null || !rpeAllNull) {
                    errors += "$label linear progression contains fields for another scheme"
                }
            }
            "DOUBLE" -> {
                val minReps = config.minReps
                val maxReps = config.maxReps
                if (minReps == null || maxReps == null ||
                    minReps < 1 || minReps > target.reps ||
                    maxReps < target.reps || maxReps < minReps ||
                    config.targetTotalReps != null || !rpeAllNull
                ) {
                    errors += "$label has invalid double-progression rep bounds"
                }
            }
            "TOTAL_REPS" -> {
                if (config.targetTotalReps == null || config.targetTotalReps <= 0L ||
                    !minMaxAllNull || !rpeAllNull
                ) {
                    errors += "$label has invalid total-reps progression fields"
                }
            }
            "RPE_RIR" -> {
                val targetRpe = config.targetRpe
                val tolerance = config.rpeTolerance
                if (targetRpe == null || !targetRpe.isFinite() || targetRpe !in 1.0..10.0 ||
                    tolerance == null || !tolerance.isFinite() || tolerance !in 0.0..2.0 ||
                    !minMaxAllNull || config.targetTotalReps != null
                ) {
                    errors += "$label has invalid RPE/RIR progression fields"
                }
            }
            ProgressionSchemes.TM_CYCLE, ProgressionSchemes.TM_AMRAP -> {
                if (!minMaxAllNull || config.targetTotalReps != null || !rpeAllNull) {
                    errors += "$label training max progression contains fields for another scheme"
                }
                if (config.ruleRevision != DEFAULT_RULE_REVISION) {
                    errors += "$label training max progression must use rule revision $DEFAULT_RULE_REVISION"
                }
            }
        }
    }

    private val SCHEMES = setOf(
        "MANUAL", "LINEAR", "DOUBLE", "TOTAL_REPS", "RPE_RIR", ProgressionSchemes.TM_CYCLE, ProgressionSchemes.TM_AMRAP
    )
    private val UNITS = setOf("METRIC", "IMPERIAL")
    private val OUTCOME_TYPES = setOf("PROPOSE_CHANGE", "KEEP_TARGET", "INSUFFICIENT_DATA")
    private val REASON_CODES = setOf(
        "SUCCESS_CONFIRMATION_REQUIRED",
        "MIXED_LOADS",
        "REP_TARGET_ADVANCED",
        "LOAD_ADVANCED",
        "TOTAL_REPS_COMPLETED",
        "RPE_WITHIN_TARGET",
        "REPEAT_TARGET",
        "STALL_BACKOFF",
        "BACKOFF_FLOOR_REACHED",
        "MANUAL_WEIGHT_DEVIATION",
        "TOO_FEW_WORK_SETS",
        "RPE_MISSING",
        "RPE_INVALID",
        "CONFIG_INVALID",
        "RULE_REVISION_UNSUPPORTED",
        "SET_NUMBER_INVALID",
        "SET_VALUE_INVALID"
    )
    private val STREAK_EFFECTS = setOf("INCREMENT", "RESET", "IGNORE")
    private val STATUSES = setOf("PENDING", "ACCEPTED", "REJECTED", "STALE", "INFORMATIONAL")
    private val DECISION_STATUSES = setOf("PENDING", "ACCEPTED", "REJECTED", "STALE")
    private val REASON_ARGUMENT_KEYS = setOf(
        "successfulSessions", "requiredSuccesses", "failedSessions", "failureThreshold",
        "minWeightKg", "maxWeightKg", "countedWorkSets", "ignoredWarmupSets",
        "ignoredDropSets", "ignoredBackoffSets", "ignoredExtraSets", "failureMarkedSets",
        "expectedWeightKg",
        "actualWeightKg",
        "targetSets",
        "actualWorkSets",
        "targetReps",
        "actualReps",
        "achievedTotalReps",
        "targetTotalReps",
        "highestRpe",
        "targetRpe",
        "tolerance",
        "stepOriginalValue",
        "backoffPercent"
    )

    private const val PROGRESSION_SCHEMA_VERSION = 11
    private const val DEFAULT_STALL_THRESHOLD = 2
    private const val DEFAULT_BACKOFF_PERCENT = 10.0
    private const val DEFAULT_RULE_REVISION = 1
    private const val KG_TO_LB = 2.2046226218
    private const val STEP_STORAGE_TOLERANCE_KG = 0.000001
}

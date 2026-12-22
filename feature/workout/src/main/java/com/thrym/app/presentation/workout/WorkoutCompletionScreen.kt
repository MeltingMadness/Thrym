package com.thrym.app.presentation.workout

import com.thrym.app.presentation.trainingmax.TrainingMaxReview
import com.thrym.app.presentation.trainingmax.TrainingMaxReviewCard
import com.thrym.app.presentation.common.plainLoadText
import com.thrym.app.presentation.common.setLoadContentDescription
import com.thrym.app.presentation.common.setLoadTextWithDistribution
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.thrym.shared.gamification.SessionCelebration
import com.thrym.shared.recognition.CompletionFacts
import com.thrym.shared.recognition.CompletionHighlights
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.cardio.CardioFigure
import com.thrym.app.presentation.cardio.cardioFigures
import com.thrym.app.presentation.cardio.cardioLine
import com.thrym.app.presentation.cardio.cardioResult
import com.thrym.app.presentation.cardio.cardioSummary
import com.thrym.app.presentation.trainingmax.PlannedSetsLine
import com.thrym.app.presentation.common.tracksAddedLoad
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.common.rememberHapticFeedback
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.common.userMessageOrNull
import com.thrym.app.presentation.theme.accentText
import com.thrym.app.presentation.theme.semanticText
import com.thrym.feature.workout.R as WorkoutR
import com.thrym.core.designsystem.R
import com.thrym.app.domain.model.*
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.app.domain.util.AppLogger
import androidx.compose.runtime.saveable.Saver
import com.thrym.shared.workout.RecordSetInput
import com.thrym.shared.workout.ReplacementDecisionInput
import com.thrym.shared.workout.SessionRecords
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import org.koin.compose.koinInject

internal fun WorkoutPlanTarget.loggingSlots(): List<PlannedSet> = setTargets.ifEmpty {
    List(target.sets.coerceIn(0, 100)) { PlannedSet(reps = target.reps, weightKg = target.weightKg) }
}
internal fun ExerciseWithSets.openSlotCount(): Int {
    val slots = planTarget?.loggingSlots() ?: return 0
    return PlannedSets.matchedIndices(slots, sets.filter { it.isLogged }.map { it.setType.name }).count { it == null }
}

/**
 * Progress toward the sets of the plan target, which count every planned slot but the warm-ups: the
 * work sets, plus the sets that fill another such slot, e.g. a backoff set. Same as on iOS.
 */
internal fun ExerciseWithSets.completedTargetSets(): Int {
    val kinds = loggedSets.map { it.setType }
    val slots = planTarget?.loggingSlots().orEmpty()
    val filled = PlannedSets.matchedIndices(slots, kinds.map { it.name })
        .filterIndexed { index, match -> match != null && slots[index].isWorkSet }
    return (filled + kinds.indices.filter { kinds[it].isCountedWorkSet }).distinct().size
}

/** Percentages, weeks and cardio stay in the plan as they are, so there is nothing to take over for them. */
// A replaced slot was done with another exercise: its sets say nothing about the planned one.
private val ExerciseWithSets.takesPerformedValues: Boolean
    get() = replaced == null && !exercise.category.isCardio &&
        PlannedSets.takesPerformedValues((originalPlanTarget ?: planTarget)?.setTargets.orEmpty())

/** A planned set (counted from 0) whose performed values would change the plan. */
internal class PerformedPlanChange(val index: Int, val planned: PlannedSet, val performed: WorkoutSet)

/** What "Satzwerte übernehmen" would change in the plan for this exercise. */
internal fun ExerciseWithSets.performedPlanChanges(): List<PerformedPlanChange> {
    val slots = (originalPlanTarget ?: planTarget)?.loggingSlots() ?: return emptyList()
    val recorded = sets.filter { it.reps > 0 }
    return PlannedSets.matchedIndices(slots, recorded.map { it.setType.name }).mapIndexedNotNull { index, match ->
        val performed = recorded[match ?: return@mapIndexedNotNull null]
        val taken = PlannedSets.withPerformedValues(
            slots[index],
            PlannedSet(performed.setType.name, performed.reps, performed.weightKg)
        )
        PerformedPlanChange(index, slots[index], performed).takeIf { taken != slots[index] }
    }
}

/**
 * True when the workout has planned sets and none of them is open. A free workout has no last
 * set and never is. Ad-hoc rows and sets beyond the plan change nothing.
 */
internal fun List<ExerciseWithSets>.allPlannedSetsDone(): Boolean =
    sumOf { it.plannedSlotCount() } > 0 && sumOf { it.openSlotCount() } == 0

internal fun finishWorkoutIsPrimary(remaining: Int, confirmed: Int): Boolean =
    remaining == 0 && confirmed > 0

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutFinishSheet(
    rows: List<ExerciseWithSets>,
    planId: Long?,
    busy: Boolean,
    error: String?,
    onContinue: () -> Unit,
    onFinish: (List<ReplacementDecisionInput>) -> Unit,
    planRepository: TrainingPlanRepository = koinInject()
) {
    val remaining = rows.sumOf { it.openSlotCount() }
    val planned = rows.sumOf { it.plannedSlotCount() }
    val confirmed = rows.sumOf { row -> row.sessionSets.count { it.isLogged } }
    val finishPrimary = finishWorkoutIsPrimary(remaining, confirmed)
    val hasReplacedSlots = planId != null && rows.any { it.replaced != null }
    // The plan as it is now decides which choices a replaced slot has; null while it loads.
    val planLoad by produceState<FinishPlanLoad>(FinishPlanLoad.Loading, planId, hasReplacedSlots) {
        value = if (planId == null || !hasReplacedSlots) {
            FinishPlanLoad.Loaded(null)
        } else {
            try {
                FinishPlanLoad.Loaded(planRepository.getPlanById(planId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w("WorkoutFinishSheet", "Plan für ersetzte Übungen nicht lesbar: ${e.message}", e)
                FinishPlanLoad.Loaded(null)
            }
        }
    }
    val choices = (planLoad as? FinishPlanLoad.Loaded)?.let { replacedSlotChoices(rows, it.plan) }.orEmpty()
    var selection by rememberSaveable(stateSaver = DecisionSelectionSaver) { mutableStateOf(emptyMap<Long, String>()) }
    val selectedDecision = { choice: ReplacedSlotChoice ->
        selection[choice.targetId]?.let { name -> choice.options.firstOrNull { it.name == name } } ?: choice.options.first()
    }
    // With replaced slots the choices must be on screen before the workout can be finished: until
    // the plan is read the sheet shows a progress indicator in their place and cannot finish.
    val planPending = hasReplacedSlots && planLoad == FinishPlanLoad.Loading
    val finish = { onFinish(choices.map { ReplacementDecisionInput(it.targetId, selectedDecision(it)) }) }
    ModalBottomSheet(onDismissRequest = { if (!busy) onContinue() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(when {
                !finishPrimary -> R.string.workout_finish_dialog_title
                planned > 0 -> WorkoutR.string.workout_finish_all_done
                else -> WorkoutR.string.workout_finish_free_title
            }), style = MaterialTheme.typography.headlineSmall)
            Text(when {
                remaining > 0 -> pluralStringResource(R.plurals.workout_finish_remaining, remaining, remaining, planned - remaining, planned)
                confirmed == 0 -> stringResource(R.string.workout_finish_empty)
                planned > 0 -> pluralStringResource(WorkoutR.plurals.workout_finish_planned_done, planned, planned)
                else -> pluralStringResource(R.plurals.workout_finish_confirmed, confirmed, confirmed)
            })
            // The open sets and the replaced slots scroll, so the buttons stay reachable however long they get.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (remaining > 0) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rows.filter { it.openSlotCount() > 0 }.forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(row.cardName(), Modifier.weight(1f)); Text(stringResource(R.string.workout_finish_open_count, row.openSlotCount()))
                            }
                        }
                    }
                }
                if (planPending) {
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                }
                ReplacedExercisesSection(
                    choices = choices,
                    selected = selectedDecision,
                    enabled = !busy,
                    onSelect = { choice, decision -> selection = selection + (choice.targetId to decision.name) }
                )
                error?.let { Text(it, color = MaterialTheme.semanticText.danger) }
            }
            val finishLabel = stringResource(when {
                busy -> R.string.workout_finish_saving
                remaining > 0 -> R.string.workout_finish_confirm_partial
                else -> R.string.workout_finish_confirm
            })
            if (finishPrimary) {
                Button(onClick = finish, enabled = !busy && !planPending, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(finishLabel) }
                OutlinedButton(onClick = onContinue, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ThrymInteractiveColors.outlinedButton()) { Text(stringResource(R.string.workout_finish_dialog_cancel)) }
            } else {
                Button(onClick = onContinue, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.workout_finish_dialog_cancel)) }
                OutlinedButton(onClick = finish, enabled = !busy && !planPending, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ThrymInteractiveColors.outlinedButton()) { Text(finishLabel) }
            }
            Text(stringResource(R.string.workout_finish_footer), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The plan behind the finish sheet's choices; [Loaded] with null when there is none to read. */
private sealed interface FinishPlanLoad {
    data object Loading : FinishPlanLoad
    data class Loaded(val plan: TrainingPlan?) : FinishPlanLoad
}

/** The picked decision per replaced slot, as "targetId:DECISION", across a configuration change. */
private val DecisionSelectionSaver = Saver<Map<Long, String>, ArrayList<String>>(
    save = { selection -> ArrayList(selection.map { (id, name) -> "$id:$name" }) },
    restore = { saved ->
        saved.mapNotNull { entry ->
            val id = entry.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
            id to entry.substringAfter(':')
        }.toMap()
    }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutCompletionScreen(session: WorkoutSession, rows: List<ExerciseWithSets>, recordInputs: List<RecordSetInput>?, facts: CompletionFacts?, celebration: SessionCelebration?, gamificationEnabled: Boolean, unitSystem: UnitSystem,
    trainingMaxReview: TrainingMaxReview, loaded: Boolean, finishState: WorkoutFinishState, onClose: () -> Unit, onDetails: () -> Unit, onPlanEditor: () -> Unit,
    onProgression: () -> Unit, onRetryProgression: () -> Unit) {
    var showPlanChanges by rememberSaveable(session.id) { mutableStateOf(false) }
    var planApplied by rememberSaveable(session.id) { mutableStateOf(false) }
    val sets = rows.flatMap { it.sets }.filter { it.isLogged }.distinctBy { it.id }
    val remaining = rows.sumOf { it.openSlotCount() }
    // Records follow the workout's display order; the rows keep it also after a cold restore.
    val recordOrder = rows.filter { row -> row.sets.any { it.reps > 0 } }.map { it.exercise.id }.distinct()
    // Bodyweight exercises count their weight as an added load: only weight and reps records.
    val addedLoadIds = rows.filter { it.exercise.tracksAddedLoad }.map { it.exercise.id }.distinct()
    val recordSummary = remember(recordInputs, recordOrder, addedLoadIds) {
        recordInputs?.let { SessionRecords.summarize(session.id, recordOrder, it, addedLoadIds) }
    }
    // Round marks reached for the first time; they sit on the board but are no records.
    val categories = rows.associate { it.exercise.id to it.exercise.category.name }
    val marks = remember(recordInputs, categories, unitSystem) {
        recordInputs?.let { inputs -> sessionMarksByExercise(session.id, inputs, categories, unitSystem) }.orEmpty()
    }
    // The celebration comes first, once per workout and only with something to celebrate. It
    // waits for the records and facts, so the summary never flashes up before it.
    val highlights = remember(recordSummary, marks, facts) { CompletionHighlights.select(recordSummary, marks, facts) }
    var celebrationDone by rememberSaveable(session.id) { mutableStateOf(false) }
    // One haptic the first time the board shows records, not again after rotation or a restore,
    // and none when the celebration already had one.
    val haptic = rememberHapticFeedback()
    var recordsCelebrated by rememberSaveable(session.id) { mutableStateOf(false) }
    if (!celebrationDone) {
        if (!loaded) {
            Surface(Modifier.fillMaxSize(), color = if (isLiquidGlass()) Color.Transparent else MaterialTheme.colorScheme.background) {}
            return
        }
        if (gamificationEnabled && (celebration != null || !highlights.isEmpty)) {
            WorkoutCelebration(
                session = session,
                rows = rows,
                facts = facts,
                celebration = celebration,
                selection = highlights,
                unitSystem = unitSystem,
                onFinish = {
                    recordsCelebrated = true
                    celebrationDone = true
                }
            )
            return
        }
    }
    LaunchedEffect(recordSummary) {
        if (!recordsCelebrated && (recordSummary?.recordCount ?: 0) > 0) {
            recordsCelebrated = true
            haptic.confirm()
        }
    }
    // Before the logged sets: the next workout depends on these decisions.
    val trainingMaxes: @Composable () -> Unit = { TrainingMaxReviewCard(trainingMaxReview, unitSystem) }
    // Follow-up actions are the same in both appearances.
    val followUps: @Composable () -> Unit = {
        if (session.planId != null && rows.any { it.planTarget != null && it.takesPerformedValues }) {
            OutlinedButton(onClick = { showPlanChanges = true }, enabled = !planApplied, modifier = Modifier.fillMaxWidth(), colors = ThrymInteractiveColors.outlinedButton()) {
                Text(stringResource(if (planApplied) R.string.workout_summary_plan_changes_applied else R.string.workout_summary_review_plan_changes))
            }
        }
        when (finishState) {
            is WorkoutFinishState.ReviewReady -> if (!planApplied) OutlinedButton(onClick = onProgression, modifier = Modifier.fillMaxWidth(), colors = ThrymInteractiveColors.outlinedButton()) { Text(stringResource(R.string.workout_summary_review_progression)) }
            is WorkoutFinishState.Generating -> Text(stringResource(R.string.workout_summary_progression_generating), style = MaterialTheme.typography.bodySmall)
            is WorkoutFinishState.GenerationFailed -> OutlinedButton(onClick = onRetryProgression, modifier = Modifier.fillMaxWidth(), colors = ThrymInteractiveColors.outlinedButton()) { Text(stringResource(R.string.workout_summary_progression_retry)) }
            else -> Unit
        }
    }
    if (isLiquidGlass()) {
        GlassWorkoutCompletion(
            session = session,
            rows = rows,
            recordSummary = recordSummary,
            marks = marks,
            facts = facts,
            unitSystem = unitSystem,
            onClose = onClose,
            onDetails = onDetails,
            trainingMaxes = trainingMaxes,
            followUps = followUps
        )
        return
    }
    // One headline in the content instead of a second title in a top bar; "Fertig" is the
    // main action, the details are the secondary one.
    Scaffold(
        bottomBar = {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(stringResource(R.string.workout_summary_done))
                }
                OutlinedButton(onClick = onDetails, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ThrymInteractiveColors.outlinedButton()) {
                    Text(stringResource(R.string.workout_summary_open_details))
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(if (remaining > 0) R.string.workout_summary_headline_partial else R.string.workout_summary_headline_complete), style = MaterialTheme.typography.headlineMedium)
            Text(
                if (remaining > 0) {
                    pluralStringResource(R.plurals.workout_summary_partial_subtitle, sets.size, sets.size)
                } else {
                    listOfNotNull(
                        session.name.takeIf { it.isNotBlank() },
                        facts?.let { stringResource(R.string.recognition_training_number, it.trainingNumber) }
                    ).joinToString(" · ")
                }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SummaryMetric(
                    stringResource(R.string.workout_summary_duration),
                    if (session.durationSeconds < 60) {
                        stringResource(R.string.workout_summary_duration_under_minute)
                    } else {
                        stringResource(R.string.workout_summary_duration_minutes, (session.durationSeconds / 60).toInt())
                    },
                    Modifier.weight(1f)
                )
                SummaryMetric(stringResource(R.string.workout_summary_sets), sets.size.toString(), Modifier.weight(1f))
            }
            val figures = rows.workoutFigures(unitSystem)
            figures.main.forEach { SummaryMetric(it.label, it.value.text, Modifier.fillMaxWidth(), it.value.description) }
            figures.cardioNote?.let { CardioNote(it) }
            facts?.let { CompletionFactsBlock(it) }
            recordSummary?.let { CompletionRecordsCard(it, rows, unitSystem, marks) }
            trainingMaxes()
            rows.filter { it.sets.any { set -> set.isLogged } }.forEach { row ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(row.exercise.localizedName(), style = MaterialTheme.typography.titleMedium)
                    row.replaced?.let { ReplacedInsteadOfLine(it.original.localizedName()) }
                    row.summaryLines(unitSystem).forEach { line ->
                        Text(line.text, modifier = line.semantics())
                    }
                } }
            }
            followUps()
        }
    }
    if (showPlanChanges) {
        WorkoutPlanChangesSheet(session.id, rows, unitSystem, onDismiss = { showPlanChanges = false },
            onEditor = { showPlanChanges = false; onPlanEditor() }, onApplied = { planApplied = true; showPlanChanges = false })
    }
}

@Composable
private fun SummaryMetric(label: String, value: String, modifier: Modifier, description: String = value) {
    Card(modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, Modifier.semantics { contentDescription = description }, style = MaterialTheme.typography.headlineSmall)
        }
    }
}

/** What a workout came to, next to its duration. [cardioNote] is the cardio done besides the strength sets. */
internal class WorkoutFigures(val main: List<CardioFigure>, val cardioNote: PlannedSetsLine?)

/** The volume; for a workout of cardio only its time and distance instead of "0 kg". */
@Composable
internal fun List<ExerciseWithSets>.workoutFigures(unitSystem: UnitSystem): WorkoutFigures {
    val strings = rememberUiStrings()
    val cardio = cardioSummary(map { it.exercise to it.sets }, unitSystem)
    if (cardio?.isOnlyCardio == true) return WorkoutFigures(strings.cardioFigures(cardio), cardioNote = null)
    val volume = WeightFormatting.formatVolume(
        flatMap { it.sets }.distinctBy { it.id }.workVolumeKg(),
        unitSystem
    )
    return WorkoutFigures(
        main = listOf(CardioFigure(stringResource(R.string.workout_summary_volume), PlannedSetsLine(volume, volume))),
        cardioNote = cardio?.let(strings::cardioLine)
    )
}

@Composable
internal fun CardioNote(note: PlannedSetsLine, modifier: Modifier = Modifier) {
    Text(
        text = note.text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = modifier.semantics { contentDescription = note.description }
    )
}

/** The logged sets of an exercise for the summary, counted by their place: the stored numbers have gaps after a deletion. */
@Composable
internal fun ExerciseWithSets.summaryLines(unitSystem: UnitSystem): List<SummarySetLine> {
    val strings = rememberUiStrings()
    return loggedSets.mapIndexed { index, set ->
        val block = set.cardio ?: return@mapIndexed summarySetLine(set, index + 1, unitSystem, exercise.tracksAddedLoad)
        val result = strings.cardioResult(block, cardioProfile, unitSystem)
        val number = stringResource(R.string.cardio_block_n, index + 1)
        SummarySetLine("$number · ${result.text}", "$number, ${result.description}")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkoutPlanChangesSheet(sessionId: Long, rows: List<ExerciseWithSets>, unitSystem: UnitSystem,
    onDismiss: () -> Unit, onEditor: () -> Unit, onApplied: () -> Unit, repository: TrainingPlanRepository = koinInject()) {
    var choice by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val planChangeFailedText = stringResource(R.string.workout_plan_changes_error)
    val strings = rememberUiStrings()
    // Null until loaded, so a row the coach has already adjusted never flashes up.
    val coachAdjusted by produceState<Set<Long>?>(null, sessionId) { value = repository.coachAdjustedTargetIds(sessionId) }
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.workout_plan_changes_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.workout_plan_changes_intro))
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val adjusted = coachAdjusted
                rows.filter { row ->
                    row.planTarget != null && row.takesPerformedValues && adjusted != null && row.planTarget.id !in adjusted
                }.forEach { row ->
                    row.performedPlanChanges().forEach { change ->
                        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                            Text(stringResource(R.string.workout_plan_changes_set_title, row.exercise.localizedName(), change.index + 1), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.workout_plan_changes_plan_line, plainLoadText(change.planned.weightKg, unitSystem), change.planned.reps))
                            Text(stringResource(R.string.workout_plan_changes_today_line, plainLoadText(change.performed.weightKg, unitSystem), change.performed.reps), color = MaterialTheme.accentText)
                        } }
                    }
                }
                val options = listOf(
                    stringResource(R.string.workout_plan_changes_option_keep) to stringResource(R.string.workout_plan_changes_option_keep_hint),
                    stringResource(R.string.workout_plan_changes_option_apply) to stringResource(R.string.workout_plan_changes_option_apply_hint),
                    stringResource(R.string.workout_plan_changes_option_editor) to stringResource(R.string.workout_plan_changes_option_editor_hint)
                )
                options.forEachIndexed { index, option ->
                    Surface(Modifier.fillMaxWidth().clickable(enabled = !busy) { choice = index },
                        shape = MaterialTheme.shapes.medium,
                        color = if (choice == index) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, if (choice == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = choice == index, onClick = null)
                            Column(Modifier.padding(start = 12.dp)) { Text(option.first, style = MaterialTheme.typography.titleSmall); Text(option.second, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                Text(stringResource(R.string.workout_plan_changes_open_items), style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.semanticText.danger) }
            }
            Button(onClick = {
                when(choice) {
                    0 -> onDismiss()
                    2 -> onEditor()
                    else -> scope.launch {
                        busy = true
                        try { repository.applyPerformedSetTargets(sessionId); onApplied() }
                        catch (e: Exception) { if (e is CancellationException) throw e; error = e.userMessageOrNull(strings) ?: planChangeFailedText }
                        finally { busy = false }
                    }
                }
            }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(
                    stringResource(
                        if (busy) {
                            R.string.workout_finish_saving
                        } else {
                            listOf(
                                R.string.workout_plan_changes_confirm_keep,
                                R.string.workout_plan_changes_confirm_apply,
                                R.string.workout_plan_changes_confirm_editor
                            )[choice]
                        }
                    )
                )
            }
        }
    }
}

/** A set line of the summary; [description] spells out a load distribution for TalkBack. */
internal data class SummarySetLine(val text: String, val description: String?) {
    fun semantics(): Modifier =
        description?.let { spoken -> Modifier.semantics { contentDescription = spoken } } ?: Modifier
}

/** "Set 1 · 50 kg (20 · 20 · 10) × 10 reps"; spoken with the three positions written out. */
@Composable
internal fun summarySetLine(set: WorkoutSet, number: Int, unitSystem: UnitSystem, addedLoad: Boolean): SummarySetLine {
    val text = pluralStringResource(
        R.plurals.workout_summary_set_line,
        set.reps,
        number,
        setLoadTextWithDistribution(set, unitSystem, addedLoad),
        set.reps
    )
    val description = setLoadContentDescription(set, unitSystem, addedLoad)?.let { load ->
        pluralStringResource(R.plurals.workout_summary_set_line, set.reps, number, load, set.reps)
    }
    return SummarySetLine(text, description)
}

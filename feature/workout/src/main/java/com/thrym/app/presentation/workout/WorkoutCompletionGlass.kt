package com.thrym.app.presentation.workout

import com.thrym.feature.workout.R as UxR
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.util.DateFormatting
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.theme.AthleticLabel
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.theme.GlassLevel
import com.thrym.app.presentation.theme.liquidGlass
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import com.thrym.shared.recognition.CompletionFacts
import com.thrym.shared.recognition.StrengthMark
import com.thrym.shared.workout.SessionRecordSummary
/**
 * Workout summary in Liquid Glass: "Geschafft.", three lenses (duration, volume, exercises),
 * the record board on tinted glass, the logged sets, and "Fertig" as the bright main action.
 * The training maxes and the follow-up actions (plan changes, progression) are the same as in Ember and come in as slots.
 */
@Composable
internal fun GlassWorkoutCompletion(
    session: WorkoutSession,
    rows: List<ExerciseWithSets>,
    recordSummary: SessionRecordSummary?,
    marks: Map<Long, List<StrengthMark>>,
    facts: CompletionFacts?,
    unitSystem: UnitSystem,
    onClose: () -> Unit,
    onDetails: () -> Unit,
    trainingMaxes: @Composable () -> Unit,
    followUps: @Composable () -> Unit
) {
    val sets = rows.flatMap { it.sets }.filter { it.isLogged }.distinctBy { it.id }
    val remaining = rows.sumOf { it.openSlotCount() }
    val trainedRows = rows.filter { row -> row.sets.any { it.isLogged } }
    val trainedCount = rows.trainedExerciseCount()
    val figures = rows.workoutFigures(unitSystem)

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = listOfNotNull(
                        session.startTime.format(DateFormatting.weekdayDayMonth(currentLocale())),
                        session.name.takeIf { it.isNotBlank() },
                        facts?.let { stringResource(R.string.recognition_training_number, it.trainingNumber) }
                    ).joinToString(" · ").uppercase(currentLocale()),
                    style = AthleticLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(
                        if (remaining > 0) R.string.workout_summary_headline_partial else WorkoutR.string.workout_glass_done_headline
                    ),
                    fontSize = if (remaining > 0) 34.sp else 54.sp,
                    lineHeight = if (remaining > 0) 38.sp else 56.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-1.5).sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() }
                )
                if (remaining > 0) {
                    Text(
                        pluralStringResource(R.plurals.workout_summary_partial_subtitle, sets.size, sets.size),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val minutes = (session.durationSeconds / 60).toInt()
                CompletionLens(
                    value = if (session.durationSeconds < 60) "< 1" else minutes.toString(),
                    unit = stringResource(WorkoutR.string.workout_glass_unit_minutes),
                    label = stringResource(R.string.workout_summary_duration),
                    modifier = Modifier.weight(1f)
                )
                figures.main.forEach { figure ->
                    // "45 min" as a large and a small line; without a space it stays in one piece.
                    val parts = figure.value.text.split(' ', '\u00A0')
                    CompletionLens(
                        value = parts.dropLast(1).joinToString(" ").ifEmpty { figure.value.text },
                        unit = if (parts.size > 1) parts.last() else "",
                        label = figure.label,
                        modifier = Modifier.weight(1f),
                        // "Distance in kilometers: 5" already says what it is.
                        description = figure.value.description.takeIf { it.startsWith(figure.label) } ?: "${figure.label}, ${figure.value.description}"
                    )
                }
                // With time and distance of pure cardio the row is full.
                if (figures.main.size < 2) CompletionLens(
                    value = trainedCount.toString(),
                    unit = pluralStringResource(WorkoutR.plurals.workout_glass_exercise_unit, trainedCount),
                    label = stringResource(WorkoutR.string.workout_glass_exercises_label),
                    modifier = Modifier.weight(1f)
                )
            }
            figures.cardioNote?.let { CardioNote(it, Modifier.align(Alignment.CenterHorizontally)) }

            facts?.let { CompletionFactsBlock(it) }
            recordSummary?.let { CompletionRecordsCard(it, rows, unitSystem, marks) }
            trainingMaxes()

            trainedRows.forEach { row ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(GlassLevel.STANDARD, RoundedCornerShape(26.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(row.exercise.localizedName(), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    row.replaced?.let { ReplacedInsteadOfLine(it.original.localizedName()) }
                    row.summaryLines(unitSystem).forEach { line ->
                        Text(
                            line.text,
                            modifier = line.semantics(),
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            followUps()
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .liquidGlass(GlassLevel.STANDARD, RoundedCornerShape(27.dp))
                    .clickable(role = Role.Button, onClick = onDetails),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.workout_summary_open_details), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
            }
            GlassPrimaryButton(text = stringResource(R.string.workout_summary_done), enabled = true, onClick = onClose)
        }
    }
}

@Composable
private fun CompletionLens(
    value: String,
    unit: String,
    label: String,
    modifier: Modifier,
    description: String = stringResource(UxR.string.workout_completion_metric_cd, label, value, unit)
) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .aspectRatio(1f)
                .liquidGlass(GlassLevel.STANDARD, CircleShape),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = value,
                fontSize = if (value.length > 5) 22.sp else 28.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1
            )
            if (unit.isNotEmpty()) Text(unit, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Text(label.uppercase(currentLocale()), style = AthleticLabel, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

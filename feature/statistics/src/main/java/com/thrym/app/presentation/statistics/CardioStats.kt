package com.thrym.app.presentation.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.DateFormatting
import com.thrym.app.presentation.cardio.cardioDistance
import com.thrym.app.presentation.cardio.cardioRate
import com.thrym.app.presentation.cardio.cardioResult
import com.thrym.app.presentation.cardio.spokenCardioTime
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.common.toSharedUnit
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.trainingmax.PlannedSetsLine
import com.thrym.core.designsystem.R
import com.thrym.shared.cardio.CardioBest
import com.thrym.shared.cardio.CardioExerciseStats
import com.thrym.shared.cardio.CardioFigures
import com.thrym.shared.cardio.CardioProfile
import com.thrym.shared.cardio.CardioTime
import java.time.LocalDate

private const val SHOWN_SESSIONS = 10

/**
 * The page of a cardio exercise: its bests and the last workouts. There is no weight, no e1RM and
 * no record, so these take the place of everything the page of a strength exercise shows.
 */
internal fun LazyListScope.cardioStats(exercise: Exercise, stats: CardioExerciseStats, unitSystem: UnitSystem) {
    if (stats.sessions.isEmpty()) {
        item(key = "cardio_empty") {
            Text(
                text = stringResource(R.string.cardio_stats_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    item(key = "cardio_bests") { CardioBestsCard(exercise, stats, unitSystem) }
    item(key = "cardio_sessions") { CardioSessionsCard(exercise, stats, unitSystem) }
}

@Composable
private fun CardioBestsCard(exercise: Exercise, stats: CardioExerciseStats, unitSystem: UnitSystem) {
    val figures = rememberUiStrings().cardioBests(stats, CardioProfile.forExercise(exercise.name), unitSystem)
    val date = DateFormatting.dateFull(currentLocale())
    StatsCard(Modifier.testTag("cardio_bests")) {
        figures.forEachIndexed { index, figure ->
            if (index > 0) HorizontalDivider()
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(
                    text = figure.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = figure.value.text,
                    style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { contentDescription = figure.value.description }
                )
                listOfNotNull(date.format(LocalDate.ofEpochDay(figure.epochDay)), figure.note).forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun CardioSessionsCard(exercise: Exercise, stats: CardioExerciseStats, unitSystem: UnitSystem) {
    val strings = rememberUiStrings()
    val profile = CardioProfile.forExercise(exercise.name)
    val date = DateFormatting.dateFull(currentLocale())
    StatsCard(Modifier.testTag("cardio_sessions")) {
        Text(
            text = stringResource(R.string.cardio_stats_sessions),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        stats.sessions.take(SHOWN_SESSIONS).forEachIndexed { index, session ->
            if (index > 0) HorizontalDivider()
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(
                    text = date.format(LocalDate.ofEpochDay(session.epochDay)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                session.blocks.forEach { block ->
                    val line = strings.cardioResult(block, profile, unitSystem)
                    Text(
                        text = line.text,
                        style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.semantics { contentDescription = line.description }
                    )
                }
            }
        }
    }
}

@Composable
private fun StatsCard(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    ThrymSurfaceCard(modifier = modifier.fillMaxWidth(), tone = ThrymSurfaceTone.MUTED) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(thrymDimens.spacingMd),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

internal data class CardioBestFigure(val title: String, val value: PlannedSetsLine, val epochDay: Long, val note: String? = null)

/** Longest time, longest distance and best average pace or speed; what was never reached is left out. */
internal fun UiStrings.cardioBests(
    stats: CardioExerciseStats,
    profile: CardioProfile,
    unitSystem: UnitSystem
): List<CardioBestFigure> {
    val unit = unitSystem.toSharedUnit()
    val days = stats.sessions.associate { it.sessionId to it.epochDay }
    fun CardioBest.figure(title: Int, value: PlannedSetsLine, note: String? = null) =
        CardioBestFigure(get(title), value, days.getValue(sessionId), note)
    return listOfNotNull(
        stats.longestTime?.let { best ->
            CardioFigures.seconds(best.block)?.let {
                best.figure(R.string.cardio_stats_longest_time, PlannedSetsLine(CardioTime.format(it), spokenCardioTime(it)))
            }
        },
        stats.longestDistance?.let { best ->
            best.block.distanceMeters?.let {
                best.figure(R.string.cardio_stats_longest_distance, cardioDistance(it, profile.distanceUnit(unit)))
            }
        },
        stats.bestPace?.let { best ->
            CardioFigures.rate(best.block, profile, unit)?.let { rate ->
                best.figure(
                    if (rate.unit.isSpeed) R.string.cardio_stats_best_speed else R.string.cardio_stats_best_pace,
                    cardioRate(rate),
                    get(R.string.cardio_stats_best_hint, cardioDistance(profile.minimumPaceDistanceMeters, profile.distanceUnit(unit)).text)
                )
            }
        }
    )
}

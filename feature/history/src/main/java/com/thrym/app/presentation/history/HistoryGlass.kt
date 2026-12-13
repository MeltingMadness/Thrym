package com.thrym.app.presentation.history

import com.thrym.app.presentation.trainingmax.PlannedSetsLine
import com.thrym.app.presentation.common.rememberUiStrings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thrym.app.domain.model.AppearanceStyle
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.presentation.common.GlassSearchField
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.common.formatDayMonthRange
import com.thrym.app.presentation.theme.AthleticLabel
import com.thrym.app.presentation.theme.GlassLevel
import com.thrym.app.presentation.theme.LocalAppearanceStyle
import com.thrym.app.presentation.theme.liquidGlass
import com.thrym.core.designsystem.R
import com.thrym.feature.history.R as HistoryR
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.WeekFields

@Composable
internal fun isLiquidGlass(): Boolean = LocalAppearanceStyle.current == AppearanceStyle.LIQUID_GLASS

/** Large title instead of the top bar in Liquid Glass. */
@Composable
internal fun GlassHistoryHeader() {
    Text(
        text = stringResource(R.string.history_title),
        style = MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = 4.dp)
            .semantics { heading() }
    )
}

/** Search as a glass pill; same behavior as the Ember text field. */
@Composable
internal fun GlassHistorySearchField(query: String, onQueryChange: (String) -> Unit) {
    GlassSearchField(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = stringResource(HistoryR.string.history_search_placeholder),
        clearLabel = stringResource(HistoryR.string.history_search_clear)
    )
}

/**
 * Week header: name of the week, number of trainings, date range and total time, and mini
 * bars Monday to Sunday (height = training minutes of the day). The bars count every
 * training of the week, also when a filter hides some of them in the list below.
 */
@Composable
internal fun GlassWeekHeader(
    weekStart: LocalDate,
    summary: HistoryWeekSummary?,
    today: LocalDate,
    modifier: Modifier = Modifier
) {
    val currentWeek = today.historyWeekStart()
    val weekName = when (weekStart) {
        currentWeek -> stringResource(HistoryR.string.history_glass_week_current)
        currentWeek.minusWeeks(1) -> stringResource(HistoryR.string.history_glass_week_last)
        else -> stringResource(HistoryR.string.history_glass_week_number, weekStart.get(WeekFields.ISO.weekOfWeekBasedYear()))
    }
    val locale = currentLocale()
    // "Feb 10 – 16" (en) / "10.–16. Feb." (de)
    val range = remember(weekStart, locale) { formatDayMonthRange(weekStart, weekStart.plusDays(6), locale) }
    val count = summary?.workoutCount ?: 0
    val minutes = summary?.totalMinutes ?: 0

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .liquidGlass(GlassLevel.STANDARD, RoundedCornerShape(28.dp))
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(weekName.uppercase(locale), style = AthleticLabel, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                pluralStringResource(HistoryR.plurals.history_glass_week_workouts, count, count),
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                listOf(range, formatMinutes(minutes)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        WeekMiniBars(summary?.minutesPerDay ?: List(7) { 0 }, today = today, weekStart = weekStart)
    }
}

@Composable
private fun WeekMiniBars(minutesPerDay: List<Int>, today: LocalDate, weekStart: LocalDate) {
    val max = (minutesPerDay.maxOrNull() ?: 0).coerceAtLeast(1)
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        DayOfWeek.entries.forEachIndexed { index, day ->
            val value = minutesPerDay.getOrElse(index) { 0 }
            val isToday = weekStart.plusDays(index.toLong()) == today
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.height(40.dp).width(8.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().height(40.dp).background(track, RoundedCornerShape(4.dp)))
                    if (value > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height((40f * value / max).coerceAtLeast(6f).dp)
                                .background(primary, RoundedCornerShape(4.dp))
                        )
                    }
                }
                Text(
                    day.getDisplayName(TextStyle.NARROW, currentLocale()),
                    fontSize = 12.sp,
                    fontWeight = if (isToday) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = if (isToday) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun formatMinutes(minutes: Int): String =
    if (minutes >= 60) {
        stringResource(HistoryR.string.history_glass_hours_minutes, minutes / 60, minutes % 60)
    } else {
        stringResource(HistoryR.string.history_glass_minutes, minutes)
    }

/** One training as a glass row: date lens, name and key figures. */
@Composable
internal fun GlassHistoryRow(
    item: WorkoutHistoryItem,
    unitSystem: UnitSystem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val start = item.session.startTime
    Row(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlass(GlassLevel.STANDARD, RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier
                .size(50.dp)
                .liquidGlass(GlassLevel.STANDARD, CircleShape),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(start.dayOfMonth.toString(), fontSize = 18.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                start.dayOfWeek.getDisplayName(TextStyle.SHORT, currentLocale()).removeSuffix(".").uppercase(currentLocale()),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                item.session.name.ifBlank { stringResource(R.string.history_title) },
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val figures = buildList {
                add(
                    if (item.session.durationSeconds < 60) stringResource(HistoryR.string.history_glass_under_minute)
                    else formatMinutes((item.session.durationSeconds / 60).toInt())
                )
                add(pluralStringResource(HistoryR.plurals.history_glass_exercises, item.exerciseCount, item.exerciseCount))
            }.map { PlannedSetsLine(it, it) } + rememberUiStrings().historyFigures(item, unitSystem)
            Text(
                figures.joinToString(" · ") { it.text },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // Time and distance of cardio need more room than a volume.
                maxLines = if (item.cardio == null) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { contentDescription = figures.joinToString(", ") { it.description } }
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

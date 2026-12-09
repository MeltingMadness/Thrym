package com.thrym.app.presentation.dashboard

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingFlat
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.theme.AthleticNumber
import com.thrym.app.presentation.theme.IconSize
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.glassmorphism
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.theme.thrymSurfaceRoles
import com.thrym.core.designsystem.R as DesignR
import com.thrym.feature.dashboard.R
import com.thrym.shared.analytics.RollingVolumeComparison
import com.thrym.shared.analytics.RollingVolumeDisplayMode
import com.thrym.shared.analytics.RollingVolumeFilter
import com.thrym.shared.analytics.RollingVolumePlanKind
import com.thrym.shared.analytics.RollingVolumePlanOption
import com.thrym.shared.analytics.RollingVolumeRange
import com.thrym.shared.analytics.RollingVolumeTrend
import com.thrym.shared.analytics.TrainingRollingVolumeWindow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.round

/**
 * Rolling volume in statistics: one card with a plan filter, the period as chips (30, 60, 90,
 * 365 days, all time) and the main figure as chips (Ø per week, total, change).
 *
 * Every mode also shows the comparison with the period right before (arrow and percent) and
 * the number of work sets. All numbers come from the shared core; the card only picks the
 * window and formats it, so switching period or mode never recalculates.
 */
@Composable
fun RollingVolumeCard(
    state: DashboardRollingVolumeState,
    unitSystem: UnitSystem,
    onRangeSelected: (RollingVolumeRange) -> Unit,
    onModeSelected: (RollingVolumeDisplayMode) -> Unit,
    onFilterSelected: (RollingVolumeFilter) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dims = thrymDimens
    val surfaces = thrymSurfaceRoles
    Card(
        modifier = modifier
            .fillMaxWidth()
            .glassmorphism(backgroundColor = surfaces.elevated.copy(alpha = 0.72f)),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Column(
            modifier = Modifier.padding(dims.spacingMd),
            verticalArrangement = Arrangement.spacedBy(dims.spacingSm)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.dashboard_rolling_volume_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                val options = state.result?.planOptions.orEmpty()
                if (options.isNotEmpty() || state.filter != RollingVolumeFilter.ALL) {
                    PlanFilterChip(filter = state.filter, options = options, onFilterSelected = onFilterSelected)
                }
            }

            val error = state.error
            val result = state.result
            when {
                error != null -> {
                    Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetry, colors = ThrymInteractiveColors.textButton()) {
                        Text(stringResource(DesignR.string.common_retry))
                    }
                }
                result == null -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                else -> {
                    ChipRow {
                        RollingVolumeRange.entries.forEach { range ->
                            FilterChip(
                                selected = state.view.range == range,
                                onClick = { onRangeSelected(range) },
                                label = { Text(rangeLabel(range), maxLines = 1) },
                                colors = ThrymInteractiveColors.filterChip()
                            )
                        }
                    }
                    ChipRow {
                        RollingVolumeDisplayMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.view.mode == mode,
                                onClick = { onModeSelected(mode) },
                                label = { Text(modeLabel(mode), maxLines = 1) },
                                colors = ThrymInteractiveColors.filterChip()
                            )
                        }
                    }
                    val window = result.window(state.view.range)
                    if (result.firstTrainingDate == null || window == null) {
                        Text(
                            text = stringResource(R.string.dashboard_rolling_volume_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        WindowContent(window = window, mode = state.view.mode, unitSystem = unitSystem)
                    }
                }
            }

            Text(
                text = stringResource(R.string.dashboard_rolling_volume_explanation),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WindowContent(
    window: TrainingRollingVolumeWindow,
    mode: RollingVolumeDisplayMode,
    unitSystem: UnitSystem
) {
    val dims = thrymDimens
    val locale = currentLocale()
    val days = window.range.days
    val changeText = window.changePercent?.let { formatSignedPercent(it) }

    val mainValue = when (mode) {
        RollingVolumeDisplayMode.PER_WEEK -> WeightFormatting.formatVolume(window.perWeekKg, unitSystem, locale)
        RollingVolumeDisplayMode.TOTAL -> WeightFormatting.formatVolume(window.volumeKg, unitSystem, locale)
        RollingVolumeDisplayMode.CHANGE -> changeText ?: "—"
    }
    val caption = when (mode) {
        RollingVolumeDisplayMode.PER_WEEK -> stringResource(R.string.dashboard_rolling_volume_caption_per_week)
        RollingVolumeDisplayMode.TOTAL -> stringResource(R.string.dashboard_rolling_volume_caption_total)
        RollingVolumeDisplayMode.CHANGE -> if (days == null) {
            stringResource(R.string.dashboard_rolling_volume_caption_change_all_time)
        } else {
            pluralStringResource(R.plurals.dashboard_rolling_volume_caption_change, days, days)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(dims.spacing2)) {
        Text(
            text = mainValue,
            style = AthleticNumber,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "$caption · ${periodText(window)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    ComparisonRow(window = window, mode = mode, changeText = changeText, unitSystem = unitSystem)

    Text(
        text = pluralStringResource(R.plurals.dashboard_rolling_volume_work_sets, window.workSets, window.workSets) +
            " · " + pluralStringResource(R.plurals.dashboard_ui_training_count, window.sessions, window.sessions),
        style = MaterialTheme.typography.bodyMedium
    )

    val deloadText = when {
        window.containsDeload && window.previousContainsDeload -> R.string.dashboard_rolling_volume_deload_both
        window.containsDeload -> R.string.dashboard_rolling_volume_deload_current
        window.previousContainsDeload -> R.string.dashboard_rolling_volume_deload_previous
        else -> null
    }
    if (deloadText != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(dims.spacingXs), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.semanticText.warning,
                modifier = Modifier.size(IconSize.sm)
            )
            Text(
                text = stringResource(deloadText),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.semanticText.warning
            )
        }
    }
}

/** Arrow and percent against the previous period, or why there is none. Never "0 %". */
@Composable
private fun ComparisonRow(
    window: TrainingRollingVolumeWindow,
    mode: RollingVolumeDisplayMode,
    changeText: String?,
    unitSystem: UnitSystem
) {
    val dims = thrymDimens
    val trend = window.trend
    val days = window.range.days
    if (window.comparison != RollingVolumeComparison.AVAILABLE || trend == null || changeText == null || days == null) {
        val reason = when (window.comparison) {
            RollingVolumeComparison.NO_PREVIOUS_PERIOD -> R.string.dashboard_rolling_volume_no_previous_period
            RollingVolumeComparison.EMPTY_PREVIOUS_PERIOD -> R.string.dashboard_rolling_volume_empty_previous
            else -> R.string.dashboard_rolling_volume_incomplete_history
        }
        Text(
            text = "— " + stringResource(reason),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    val (icon, color, label) = when (trend) {
        RollingVolumeTrend.UP -> Triple(
            Icons.AutoMirrored.Filled.TrendingUp,
            MaterialTheme.semanticText.success,
            R.string.dashboard_rolling_volume_trend_up
        )
        RollingVolumeTrend.STABLE -> Triple(
            Icons.AutoMirrored.Filled.TrendingFlat,
            MaterialTheme.colorScheme.onSurfaceVariant,
            R.string.dashboard_rolling_volume_trend_stable
        )
        RollingVolumeTrend.DOWN -> Triple(
            Icons.AutoMirrored.Filled.TrendingDown,
            MaterialTheme.semanticText.warning,
            R.string.dashboard_rolling_volume_trend_down
        )
    }
    val trendLabel = stringResource(label)
    val text = if (mode == RollingVolumeDisplayMode.CHANGE) {
        // The main figure already is the percentage; the row names the value it compares with.
        stringResource(
            R.string.dashboard_rolling_volume_previous_value,
            WeightFormatting.formatVolume(window.previousVolumeKg ?: 0.0, unitSystem, currentLocale())
        )
    } else {
        pluralStringResource(R.plurals.dashboard_rolling_volume_vs_previous, days, changeText, days)
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(dims.spacingXs),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "$trendLabel, $text" }
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(IconSize.sm))
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

@Composable
private fun PlanFilterChip(
    filter: RollingVolumeFilter,
    options: List<RollingVolumePlanOption>,
    onFilterSelected: (RollingVolumeFilter) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { RollingVolumeFilter.of(it) == filter }
    val label = selected?.let { planOptionLabel(it) } ?: stringResource(R.string.dashboard_rolling_volume_plan_all)
    val filterLabel = stringResource(R.string.dashboard_rolling_volume_plan_label)
    Box {
        FilterChip(
            selected = filter != RollingVolumeFilter.ALL,
            onClick = { expanded = true },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, contentDescription = null) },
            colors = ThrymInteractiveColors.filterChip(),
            modifier = Modifier.semantics { contentDescription = "$filterLabel: $label" }
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            PlanMenuItem(
                text = stringResource(R.string.dashboard_rolling_volume_plan_all),
                selected = filter == RollingVolumeFilter.ALL
            ) {
                expanded = false
                onFilterSelected(RollingVolumeFilter.ALL)
            }
            options.forEach { option ->
                val optionFilter = RollingVolumeFilter.of(option)
                PlanMenuItem(text = planOptionLabel(option), selected = optionFilter == filter) {
                    expanded = false
                    onFilterSelected(optionFilter)
                }
            }
        }
    }
}

@Composable
private fun PlanMenuItem(text: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        onClick = onClick,
        trailingIcon = if (selected) {
            { Icon(Icons.Default.Check, contentDescription = null) }
        } else {
            null
        }
    )
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(thrymDimens.spacingXs)
    ) {
        content()
    }
}

@Composable
private fun planOptionLabel(option: RollingVolumePlanOption): String = when (option.kind) {
    RollingVolumePlanKind.PLAN -> option.name
    RollingVolumePlanKind.META_PLAN -> stringResource(R.string.dashboard_rolling_volume_plan_meta, option.name)
}

@Composable
private fun rangeLabel(range: RollingVolumeRange): String = range.days
    ?.let { pluralStringResource(R.plurals.dashboard_rolling_volume_days, it, it) }
    ?: stringResource(R.string.dashboard_rolling_volume_all_time)

@Composable
private fun modeLabel(mode: RollingVolumeDisplayMode): String = stringResource(
    when (mode) {
        RollingVolumeDisplayMode.PER_WEEK -> R.string.dashboard_rolling_volume_mode_per_week
        RollingVolumeDisplayMode.TOTAL -> R.string.dashboard_rolling_volume_mode_total
        RollingVolumeDisplayMode.CHANGE -> R.string.dashboard_rolling_volume_mode_change
    }
)

/** "1 Sep 2026 – 30 Sep 2026", or "since 21 Aug 2025" for all time, in the UI locale. */
@Composable
private fun periodText(window: TrainingRollingVolumeWindow): String {
    val locale = currentLocale()
    val format = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    val start = window.startDate?.let { LocalDate.parse(it).format(format) }.orEmpty()
    val end = LocalDate.parse(window.endDate).format(format)
    return if (window.range == RollingVolumeRange.ALL_TIME) {
        stringResource(R.string.dashboard_rolling_volume_period_since, start)
    } else {
        stringResource(R.string.dashboard_rolling_volume_date_range, start, end)
    }
}

/** Signed change in the UI locale: "+6.2%" (en), "+6,2 %" (de), no trailing ".0". */
@Composable
private fun formatSignedPercent(changePercent: Double): String {
    val rounded = round(changePercent * 10) / 10
    val sign = if (rounded > 0) "+" else ""
    val number = WeightFormatting.formatNumber(rounded, maxFractionDigits = 1, locale = currentLocale())
    return stringResource(DesignR.string.common_percent_value, sign + number)
}

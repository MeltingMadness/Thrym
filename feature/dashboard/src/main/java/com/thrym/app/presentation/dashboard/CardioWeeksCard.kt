package com.thrym.app.presentation.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisLabelComponent
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.columnModel
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.thrym.app.domain.util.DateFormatting
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.cardio.spokenCardioTime
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.theme.glassmorphism
import com.thrym.app.presentation.theme.semantic
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.theme.thrymSurfaceRoles
import com.thrym.core.designsystem.R
import com.thrym.shared.cardio.CardioWeek
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Cardio minutes of the last weeks, oldest first and the running week last. [weeks] is null if
 * loading failed; the caller leaves the card out while there is no cardio.
 */
@Composable
fun CardioWeeksCard(weeks: List<CardioWeek>?, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("cardio_weeks")
            .glassmorphism(backgroundColor = thrymSurfaceRoles.elevated.copy(alpha = 0.72f)),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Column(
            modifier = Modifier.padding(thrymDimens.spacingMd),
            verticalArrangement = Arrangement.spacedBy(thrymDimens.spacingSm)
        ) {
            Text(
                text = stringResource(R.string.cardio_weeks_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (weeks == null) {
                Text(
                    text = stringResource(R.string.cardio_load_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.semanticText.danger
                )
            } else {
                CardioWeeksChart(weeks)
                Text(
                    text = stringResource(R.string.cardio_weeks_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CardioWeeksChart(weeks: List<CardioWeek>) {
    val strings = rememberUiStrings()
    val locale = currentLocale()
    val modelProducer = remember { CartesianChartModelProducer() }
    val minutes = remember(weeks) { weeks.map { it.minutes.toDouble() } }
    val axis = remember(minutes) { VolumeChartAxis.forValues(minutes) } ?: return
    val labels = remember(weeks, locale) {
        val format = DateFormatting.dayMonth(locale)
        weeks.map { format.format(LocalDate.ofEpochDay(it.weekStartEpochDay)) }
    }
    val spoken = weeks.mapIndexed { index, week ->
        stringResource(R.string.cardio_weeks_bar_cd, labels[index], strings.spokenCardioTime(week.minutes * 60))
    }.joinToString(". ")
    val current = weeks.last().minutes
    val currentSpoken = stringResource(R.string.cardio_weeks_current, strings.spokenCardioTime(current * 60))

    LaunchedEffect(minutes) {
        withContext(Dispatchers.Default) {
            modelProducer.runTransaction { columnModel { series(minutes) } }
        }
    }
    Text(
        text = stringResource(
            R.string.cardio_weeks_current,
            stringResource(R.string.cardio_value_minutes, WeightFormatting.formatNumber(current.toDouble(), 0, locale))
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { contentDescription = currentSpoken }
    )
    // Vico's own label colour follows the system theme, not the one chosen in the app.
    val axisLabel = rememberAxisLabelComponent(
        style = TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    )
    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberColumnCartesianLayer(
                columnProvider = ColumnCartesianLayer.ColumnProvider.series(
                    rememberLineComponent(
                        fill = Fill(MaterialTheme.semantic.teal),
                        thickness = 16.dp,
                        shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                    )
                ),
                rangeProvider = remember(axis) { CartesianLayerRangeProvider.fixed(minY = 0.0, maxY = axis.max) }
            ),
            startAxis = VerticalAxis.rememberStart(
                label = axisLabel,
                valueFormatter = CartesianValueFormatter { _, value, _ -> WeightFormatting.formatNumber(value, 0, locale) },
                itemPlacer = remember(axis) { VerticalAxis.ItemPlacer.step({ axis.step }) }
            ),
            bottomAxis = HorizontalAxis.rememberBottom(
                label = axisLabel,
                valueFormatter = CartesianValueFormatter { _, value, _ -> labels.getOrNull(value.toInt()).orEmpty().ifEmpty { " " } }
            )
        ),
        modelProducer = modelProducer,
        // All weeks at once: the running one is at the end and must not hide behind a scroll.
        scrollState = rememberVicoScrollState(scrollEnabled = false),
        zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .clearAndSetSemantics { contentDescription = spoken }
    )
}

package com.thrym.app.presentation.plans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.thrym.app.presentation.common.ThrymScreenScaffold
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.common.ThrymTopBar
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as PlansR
import com.thrym.shared.plans.templates.PlanTemplate
import com.thrym.shared.plans.templates.PlanTemplateCatalog

/** The ready-made programs of [PlanTemplateCatalog], filtered by training days per week. */
@Composable
fun PlanTemplateListScreen(
    onBack: () -> Unit,
    onOpenTemplate: (templateId: String) -> Unit
) {
    val dims = thrymDimens
    var selectedDays by rememberSaveable { mutableStateOf<Int?>(null) }
    val listState = rememberLazyListState()
    val templates = PlanTemplateCatalog.templates.filter { template ->
        selectedDays?.let(template::suitsDaysPerWeek) ?: true
    }

    ThrymScreenScaffold(
        topBar = {
            ThrymTopBar(
                title = { Text(stringResource(PlansR.string.plan_template_list_title)) },
                navigationIcon = { PlanTemplateBackButton(onBack) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            DaysFilter(
                selected = selectedDays,
                onSelect = { days ->
                    selectedDays = days
                    listState.requestScrollToItem(0)
                }
            )
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("plan_template_list"),
                contentPadding = PaddingValues(dims.spacingMd),
                verticalArrangement = Arrangement.spacedBy(dims.spacingSm)
            ) {
                items(templates, key = { it.id }) { template ->
                    PlanTemplateCard(template = template, onClick = { onOpenTemplate(template.id) })
                }
                item(key = "footer") {
                    Text(
                        text = stringResource(PlansR.string.plan_template_list_footer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = dims.spacingXs, vertical = dims.spacingSm)
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlanTemplateBackButton(onBack: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onBack, enabled = enabled) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.nav_back)
        )
    }
}

/** One row of chips that scrolls sideways, as in the exercise library. */
@Composable
private fun DaysFilter(selected: Int?, onSelect: (Int?) -> Unit) {
    val dims = thrymDimens
    val groupLabel = stringResource(PlansR.string.plan_template_filter_group_cd)
    val options = PlanTemplateCatalog.templates.minOf { it.minDaysPerWeek }..PlanTemplateCatalog.templates.maxOf { it.maxDaysPerWeek }
    Row(
        modifier = Modifier
            .semantics { contentDescription = groupLabel }
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = dims.spacingMd),
        horizontalArrangement = Arrangement.spacedBy(dims.spacingXs)
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(stringResource(R.string.common_all)) },
            colors = ThrymInteractiveColors.filterChip()
        )
        options.forEach { days ->
            FilterChip(
                selected = selected == days,
                onClick = { onSelect(days) },
                label = { Text(pluralStringResource(PlansR.plurals.plan_template_days, days, days)) },
                colors = ThrymInteractiveColors.filterChip(),
                modifier = Modifier.testTag("plan_template_days_$days")
            )
        }
    }
}

@Composable
private fun PlanTemplateCard(template: PlanTemplate, onClick: () -> Unit) {
    val dims = thrymDimens
    val title = stringResource(template.texts.title)
    val summary = stringResource(template.texts.summary)
    val openLabel = stringResource(PlansR.string.plan_template_card_open_action)
    val description = listOf(title, summary, template.daysPerWeekText(), template.levelText(), template.goalText())
        .joinToString(", ")
    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        tone = ThrymSurfaceTone.ELEVATED
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("plan_template_${template.id}")
                .clickable(role = Role.Button, onClickLabel = openLabel, onClick = onClick)
                .padding(dims.spacingLg),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    // One element that says "3 to 6 days a week" instead of "3–6 days".
                    .clearAndSetSemantics { contentDescription = description },
                verticalArrangement = Arrangement.spacedBy(dims.spacing2)
            ) {
                Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(text = summary, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = listOf(template.daysText(), template.levelText(), template.goalText()).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

package com.thrym.app.presentation.plans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.thrym.app.domain.repository.InstalledPlanTemplate
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as PlansR
import java.io.Serializable

/**
 * A template that was just added, for the plans tab to show. Serializable because it travels on
 * a navigation entry's SavedStateHandle. [planId] is the plan of a template with one workout.
 */
data class AddedPlanTemplate(val title: String, val metaPlanId: Long?, val planId: Long) : Serializable {
    constructor(installed: InstalledPlanTemplate) :
        this(installed.title, installed.metaPlanId, installed.trainingPlanIds.first())
}

/** Row under the switch between plans and meta plans that leads to the templates. */
@Composable
internal fun DiscoverTemplatesRow(onClick: () -> Unit) {
    val dims = thrymDimens
    ThrymSurfaceCard(modifier = Modifier.fillMaxWidth(), tone = ThrymSurfaceTone.MUTED) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("plan_templates_discover")
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(horizontal = dims.spacingLg, vertical = dims.spacingMd),
            horizontalArrangement = Arrangement.spacedBy(dims.spacingMd),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Explore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(PlansR.string.plan_template_discover_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(PlansR.string.plan_template_discover_subtitle),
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

/** "+" of the plans tab: start from a template or from nothing. */
@Composable
internal fun AddPlanButton(mode: PlansMode, onFromTemplate: () -> Unit, onFromScratch: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val plans = mode == PlansMode.PLANS
    Box {
        FloatingActionButton(
            onClick = { open = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = stringResource(if (plans) R.string.plans_add_cd else R.string.meta_plans_add_cd)
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(PlansR.string.plan_template_menu_from_template)) },
                onClick = {
                    open = false
                    onFromTemplate()
                }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (plans) PlansR.string.plan_template_menu_empty_plan else PlansR.string.plan_template_menu_build_yourself
                        )
                    )
                },
                onClick = {
                    open = false
                    onFromScratch()
                }
            )
        }
    }
}

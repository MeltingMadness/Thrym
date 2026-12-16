package com.thrym.app.presentation.plans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.feature.plans.R as PlansR

/**
 * The alternatives of one plan exercise: a chip per alternative whose ✕ removes it, and "+" for the
 * picker. The chip itself does nothing, so a tap meant for scrolling does not lose an alternative. Shown for every row, also while the list is empty. Archived alternatives stay greyed out
 * with a hint until they are removed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlanAlternativesSection(
    rowIndex: Int,
    alternatives: List<PlanAlternativeUi>,
    onAdd: () -> Unit,
    onRemove: (Long) -> Unit,
) {
    val dims = thrymDimens
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(PlansR.string.plan_alternatives_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() }
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(dims.spacingXs),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            alternatives.forEach { alt ->
                val name = alt.exercise?.localizedName() ?: stringResource(PlansR.string.plan_unknown_exercise)
                // Still enabled when archived, otherwise it could not be removed any more.
                val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                InputChip(
                    selected = false,
                    // Only the ✕ removes, as on iOS.
                    onClick = {},
                    label = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(dims.spacingXs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(name)
                            if (alt.isArchived) {
                                Text(
                                    stringResource(PlansR.string.plan_alternative_archived),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    },
                    trailingIcon = {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(PlansR.string.plan_alternative_remove_cd, name),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { onRemove(alt.exerciseId) }
                                .padding(dims.spacingXs)
                                .size(InputChipDefaults.IconSize)
                        )
                    },
                    colors = if (alt.isArchived) {
                        InputChipDefaults.inputChipColors(labelColor = muted, trailingIconColor = muted)
                    } else {
                        InputChipDefaults.inputChipColors()
                    },
                    modifier = Modifier.testTag("plan_alternative_${rowIndex}_${alt.exerciseId}")
                )
            }
            IconButton(onClick = onAdd, modifier = Modifier.testTag("plan_alternatives_add_$rowIndex")) {
                Icon(Icons.Default.Add, contentDescription = stringResource(PlansR.string.plan_alternatives_add_cd))
            }
        }
    }
}

package com.thrym.app.presentation.plans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.thrym.app.presentation.cardio.CardioFields
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.trainingmax.QuietText
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as PlansR
import com.thrym.shared.cardio.CardioDraft
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioProfile

/** What a cardio exercise asks for in a plan: a number of blocks and, if wanted, a target for each. */
@Composable
internal fun PlanCardioTarget(
    item: PlanExerciseUi,
    cardio: CardioTargetUi,
    hasBlocksError: Boolean,
    onBlocksChange: (String) -> Unit,
    onBlocksFocusLost: () -> Unit,
    onHasTargetChange: (Boolean) -> Unit,
    onDraftChange: (CardioDraft) -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(thrymDimens.spacingXs)) {
        TargetNumericInput(
            value = item.targetSetsInput,
            onValueChange = onBlocksChange,
            label = { Text(stringResource(PlansR.string.cardio_blocks_label)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = if (hasBlocksError) Modifier.fillMaxWidth() else Modifier.width(96.dp),
            singleLine = true,
            isError = hasBlocksError,
            errorText = stringResource(R.string.cardio_invalid_blocks, CardioPlan.MAX_BLOCKS),
            onFocusLost = onBlocksFocusLost
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cardio_target_toggle")
                .toggleable(value = cardio.hasTarget, role = Role.Switch, onValueChange = onHasTargetChange)
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(PlansR.string.cardio_target_toggle),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            Switch(checked = cardio.hasTarget, onCheckedChange = null)
        }
        if (cardio.hasTarget) {
            Text(
                text = stringResource(PlansR.string.cardio_target_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            if (cardio.isMixed && !cardio.isEdited) QuietText(stringResource(PlansR.string.cardio_target_mixed))
            CardioFields(
                draft = cardio.draft,
                profile = CardioProfile.forExercise(item.exercise.name),
                unitSystem = cardio.unitSystem,
                onChange = onDraftChange,
                problem = cardio.problem
            )
            QuietText(stringResource(PlansR.string.cardio_target_hint))
        }
    }
}

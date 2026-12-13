package com.thrym.app.presentation.plans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R

/** [metaPlanNames] are the meta plans whose rotation loses this plan. */
@Composable
internal fun DeletePlanDialog(
    planName: String,
    metaPlanNames: List<String>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        title = { Text(stringResource(R.string.plans_delete_title)) },
        text = {
            DialogText(
                stringResource(R.string.plans_delete_text, planName),
                metaPlanNames.takeIf { it.isNotEmpty() }
                    ?.let { stringResource(R.string.plans_delete_text_rotation, it.joinToString(", ")) }
            )
        },
        confirmButton = { DialogButton(stringResource(R.string.common_delete), onConfirm, destructive = true) },
        dismissButton = { DialogButton(stringResource(R.string.common_cancel), onDismiss) }
    )
}

/**
 * Asks whether the plans of the meta plan go as well. Only plans no other meta plan uses can be
 * deleted with it; without any there is just the one way.
 */
@Composable
internal fun DeleteMetaPlanDialog(
    item: MetaPlanListItemUi,
    onConfirm: (deletePlans: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val exclusive = item.exclusivePlanCount
    val shared = item.workouts.size - exclusive
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        title = { Text(stringResource(R.string.meta_plans_delete_title)) },
        text = {
            DialogText(
                stringResource(R.string.meta_plans_delete_text, item.metaPlan.name),
                if (exclusive > 0) pluralStringResource(R.plurals.meta_plans_delete_text_return, exclusive, exclusive) else null,
                if (shared > 0) pluralStringResource(R.plurals.meta_plans_delete_text_shared, shared, shared) else null
            )
        },
        confirmButton = {
            if (exclusive == 0) {
                DialogButton(stringResource(R.string.common_delete), { onConfirm(false) }, destructive = true)
            } else {
                // Three long labels do not fit next to each other on a phone.
                Column(horizontalAlignment = Alignment.End) {
                    DialogButton(stringResource(R.string.meta_plans_delete_only), { onConfirm(false) }, destructive = true)
                    DialogButton(
                        pluralStringResource(R.plurals.meta_plans_delete_with_plans, exclusive, exclusive),
                        { onConfirm(true) },
                        destructive = true
                    )
                    DialogButton(stringResource(R.string.common_cancel), onDismiss)
                }
            }
        },
        dismissButton = if (exclusive == 0) {
            { DialogButton(stringResource(R.string.common_cancel), onDismiss) }
        } else {
            null
        }
    )
}

/** Paragraphs that scroll when a small display or a large font leaves too little room. */
@Composable
private fun DialogText(vararg paragraphs: String?) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(thrymDimens.spacingSm)
    ) {
        paragraphs.filterNotNull().forEach { Text(it) }
    }
}

@Composable
private fun DialogButton(label: String, onClick: () -> Unit, destructive: Boolean = false) {
    TextButton(onClick = onClick, colors = ThrymInteractiveColors.textButton()) {
        if (destructive) {
            Text(label, color = MaterialTheme.semanticText.danger, textAlign = TextAlign.End)
        } else {
            Text(label, textAlign = TextAlign.End)
        }
    }
}

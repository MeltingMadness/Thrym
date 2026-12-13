package com.thrym.app.presentation.plans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.thrym.app.presentation.common.DropdownField
import com.thrym.app.presentation.common.ThrymTextField
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as PlansR
import com.thrym.shared.backup.PlanCategory
import com.thrym.shared.plans.PlanCategories
import com.thrym.shared.plans.PlanCategoryGroup
import java.text.Collator
import java.util.Locale

/** The categories in alphabetical order of the UI language. */
internal fun sortedCategories(names: List<String>, locale: Locale): List<String> =
    names.sortedWith(Collator.getInstance(locale))

fun categoryGroups(categories: List<String?>, locale: Locale): List<PlanCategoryGroup> =
    PlanCategories.groups(categories, sortedCategories(PlanCategories.names(categories), locale))

/** Headings only stand in a list that has a category at all. */
val List<PlanCategoryGroup>.hasHeadings: Boolean get() = any { it.name != null }

/** Where the entry at [index] of the ungrouped list stands in the list with its headings. */
fun List<PlanCategoryGroup>.positionOf(index: Int): Int {
    var position = 0
    for (group in this) {
        if (hasHeadings) position++
        val inGroup = group.indices.indexOf(index)
        if (inGroup >= 0) return position + inGroup
        position += group.indices.size
    }
    return -1
}

/** Heading of a category in the list, [name] null for the entries without one. */
@Composable
internal fun PlanCategoryHeading(name: String?, onRename: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = thrymDimens.spacingXs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name ?: stringResource(PlansR.string.plan_category_uncategorized),
            style = MaterialTheme.typography.titleMedium,
            color = if (name == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).semantics { heading() }
        )
        if (name != null) {
            val description = stringResource(PlansR.string.plan_category_rename_cd, name)
            TextButton(
                onClick = onRename,
                colors = ThrymInteractiveColors.textButton(),
                modifier = Modifier.testTag("plan_category_rename").semantics { contentDescription = description }
            ) { Text(stringResource(PlansR.string.plan_category_rename)) }
        }
    }
}

/** The category of the plan or meta plan being edited; opens the choice. */
@Composable
internal fun PlanCategoryField(entryName: String, category: String?, categories: List<String>, onChange: (String?) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    DropdownField(
        label = stringResource(R.string.exercises_category_label),
        value = category ?: stringResource(PlansR.string.plan_category_none),
        onClick = { isOpen = true },
        modifier = Modifier.testTag("plan_category_field")
    )
    if (isOpen) {
        ChooseCategoryDialog(
            entryName = entryName,
            selected = category,
            // A name typed a moment ago belongs to no saved entry yet.
            categories = PlanCategories.names(categories + category),
            onChoose = {
                isOpen = false
                onChange(it)
            },
            onDismiss = { isOpen = false }
        )
    }
}

/** An existing category, none, or a new one with a name. Existing ones apply with the tap. */
@Composable
internal fun ChooseCategoryDialog(
    entryName: String,
    selected: String?,
    categories: List<String>,
    onChoose: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    var isNew by rememberSaveable { mutableStateOf(false) }
    if (isNew) {
        CategoryNameDialog(
            title = stringResource(PlansR.string.plan_category_new),
            initialName = "",
            hint = { stringResource(PlansR.string.plan_category_name_hint) },
            onConfirm = onChoose,
            onDismiss = onDismiss
        )
        return
    }
    val locale = currentLocale()
    val sorted = remember(categories, locale) { sortedCategories(categories, locale) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        title = {
            Text(
                if (entryName.isBlank()) stringResource(R.string.exercises_category_label)
                else stringResource(PlansR.string.plan_category_for, entryName.trim())
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Column(Modifier.selectableGroup()) {
                    (listOf<String?>(null) + sorted).forEach { category ->
                        CategoryOption(
                            label = category ?: stringResource(PlansR.string.plan_category_none),
                            selected = PlanCategories.isSame(category, selected),
                            onClick = { onChoose(category) }
                        )
                    }
                }
                TextButton(
                    onClick = { isNew = true },
                    colors = ThrymInteractiveColors.textButton(),
                    // In line with the options above.
                    contentPadding = PaddingValues(horizontal = 0.dp),
                    modifier = Modifier.testTag("plan_category_new")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.padding(end = thrymDimens.spacingSm))
                    Text(stringResource(PlansR.string.plan_category_new))
                }
            }
        },
        confirmButton = {},
        dismissButton = { CategoryDialogButton(stringResource(R.string.common_cancel), onDismiss) }
    )
}

@Composable
private fun CategoryOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = thrymDimens.spacingSm))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Renames [name] for all its entries; the name of another of the [categories] merges the two. */
@Composable
internal fun RenameCategoryDialog(
    name: String,
    categories: List<String>,
    appliesTo: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    CategoryNameDialog(
        title = stringResource(PlansR.string.plan_category_rename_title),
        initialName = name,
        hint = { typed ->
            val other = categories.firstOrNull { PlanCategories.isSame(it, typed) && !PlanCategories.isSame(it, name) }
            if (other == null) appliesTo else stringResource(PlansR.string.plan_category_merge_hint, other)
        },
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}

@Composable
private fun CategoryNameDialog(
    title: String,
    initialName: String,
    hint: @Composable (typed: String) -> String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var showsEmptyError by rememberSaveable { mutableStateOf(false) }
    val normalized = PlanCategory.normalized(name)
    val isTooLong = !PlanCategory.isValid(normalized)
    val error = when {
        isTooLong -> stringResource(PlansR.string.plan_category_too_long, PlanCategory.MAX_LENGTH)
        showsEmptyError && normalized == null -> stringResource(PlansR.string.plan_category_empty)
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        title = { Text(title) },
        text = {
            // In here, because the dialog composes its content later than its caller.
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (initialName.isEmpty()) focus.requestFocus() }
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(thrymDimens.spacingXs)
            ) {
                ThrymTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(PlansR.string.plan_category_name)) },
                    description = stringResource(PlansR.string.plan_category_name),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("plan_category_name")
                )
                Text(
                    text = error ?: hint(name),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (error == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.semanticText.danger,
                    // The hint changes to "both are merged" while typing, which TalkBack should say.
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        },
        confirmButton = {
            CategoryDialogButton(stringResource(R.string.common_save), {
                when {
                    normalized == null -> showsEmptyError = true
                    !isTooLong -> onConfirm(normalized)
                }
            })
        },
        dismissButton = { CategoryDialogButton(stringResource(R.string.common_cancel), onDismiss) }
    )
}

@Composable
private fun CategoryDialogButton(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, colors = ThrymInteractiveColors.textButton()) { Text(label) }
}

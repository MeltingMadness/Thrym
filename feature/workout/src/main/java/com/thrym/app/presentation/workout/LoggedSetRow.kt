package com.thrym.app.presentation.workout

import android.os.SystemClock
import com.thrym.feature.workout.R as UxR
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.thrym.app.presentation.theme.accentText
import com.thrym.core.designsystem.R
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.HapticFeedbackHelper
import com.thrym.app.presentation.common.label
import com.thrym.app.presentation.common.setLoadContentDescription
import com.thrym.app.presentation.common.setLoadText
import com.thrym.app.presentation.common.setLoadTextWithDistribution
import com.thrym.shared.workout.LoadDistribution
import com.thrym.shared.workout.LoadDistributionFormatter
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.workout.SessionSetBadge
import com.thrym.shared.workout.SetLoad
import androidx.compose.material3.Surface
import com.thrym.app.presentation.theme.AthleticNumber
import com.thrym.app.presentation.theme.ButtonSize
import com.thrym.app.presentation.theme.IconSize
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.theme.semantic
import com.thrym.app.presentation.theme.semanticText

@Composable
internal fun LoggedSetRow(
    /** Keeps an open correction and its values. */
    entries: SetEntries,
    set: com.thrym.app.domain.model.WorkoutSet,
    /** Record marker of the set, "PR" or a reached mark; null without a record. */
    badge: SessionSetBadge? = null,
    /** Position shown in the badge; plan rows pass their slot so gaps after a delete do not show. */
    displayNumber: Int = set.setNumber,
    /**
     * Stored answer, or `null` when nothing is stored / the readiness channel was not read.
     * `null` leaves the edit sheet without a preselected chip, while [SetIntention.UNKNOWN]
     * is an explicit "no answer" that is likewise never rendered as data.
     */
    intention: SetIntention?,
    intentionFailed: Boolean = false,
    intensitySystem: com.thrym.app.domain.model.IntensitySystem,
    unitSystem: UnitSystem,
    /** Bodyweight exercise: the weight is the added load ("Bodyweight + 10 kg"). */
    addedLoad: Boolean = false,
    /** Category of the exercise (stored code); it decides whether the edit card asks for assistance. */
    category: String,
    /** The exercise's load distribution switch; the edit card then shows the three fields. */
    loadDistribution: Boolean = false,
    plateCalculatorEnabled: Boolean,
    availablePlates: List<Double>,
    barbellWeightKg: Double,
    isUpdating: Boolean,
    updateSuccessCount: Int,
    onUpdateSet: (Long, Int, Double, String, SetIntention?, LoadParts?) -> Unit,
    /** With the number this row shows. */
    onDeleteSet: (Long, Int) -> Unit,
    haptic: com.thrym.app.presentation.common.HapticFeedbackHelper,
    /** Simple workout view: a table row, and a correction without type, intention and plates. */
    simple: SimpleSetInput? = null
) {
    val dims = thrymDimens
    val tracksIntensity = intensitySystem != com.thrym.app.domain.model.IntensitySystem.OFF
    // The simple view corrects fewer values, so a correction does not move from view to view.
    val entryRow = if (simple == null) "set-${set.id}" else simple.rowKey
    val isEditing = entries.isOpen(entryRow)
    // Corrections saved before this one, so that only its own closes the fields.
    var savedBefore by remember(set.id) { mutableIntStateOf(updateSuccessCount) }
    val startEditing = {
        savedBefore = updateSuccessCount
        entries.open(entryRow)
        haptic.confirm()
    }
    val weightText = remember(set.id, set.weightKg, unitSystem) {
        formatWeightValue(set.weightKg, unitSystem)
    }
    val intensityText = remember(set.id, set.rpe, intensitySystem) {
        formatIntensity(set.rpe, intensitySystem)
    }
    val intensityInputText = remember(set.id, set.rpe, intensitySystem) {
        formatIntensityInput(set.rpe, intensitySystem)
    }

    LaunchedEffect(updateSuccessCount) {
        if (updateSuccessCount > savedBefore && isEditing) {
            entries.close(entryRow)
            haptic.confirm()
        }
    }

    if (isEditing) {
        val assistance = SetLoad.entersAssistance(category, set.weightKg)
        val showsLoadFields = (loadDistribution && !assistance) || set.loadParts != null
        ActiveSetCockpitCard(
            typed = entries.of(entryRow, unitSystem),
            setNumber = displayNumber,
            setType = set.setType,
            isExtraOrAdHoc = false,
            isEditMode = true,
            defaultWeight = weightText,
            defaultWeightKg = set.weightKg,
            weightPlaceholder = weightText,
            defaultReps = set.reps.toString(),
            repsPlaceholder = set.reps.toString(),
            defaultIntensity = intensityInputText,
            intensityPlaceholder = intensityInputText,
            defaultIntention = intention,
            intentionFailed = intentionFailed,
            intensitySystem = intensitySystem,
            unitSystem = unitSystem,
            addedLoad = addedLoad,
            assistance = assistance && !showsLoadFields,
            // A stored distribution stays editable after the switch was turned off; a set
            // without one starts with its total in "mid".
            loadDistribution = showsLoadFields,
            defaultLoadParts = LoadDistribution.partsOrMid(set.weightKg, set.loadParts),
            // Left as prefilled, the fields of a set without distribution save only its total.
            storedLoadParts = set.loadParts,
            locked = isUpdating,
            plateCalculatorEnabled = plateCalculatorEnabled,
            availablePlates = availablePlates,
            barbellWeightKg = barbellWeightKg,
            haptic = haptic,
            onLog = { reps, weightKg, _, intensityStr, _, chosenIntention, loadParts ->
                // No parts from the three fields: they stayed as prefilled on a set without
                // distribution, so its total stays exactly as stored.
                val total = if (showsLoadFields && loadParts == null) set.weightKg else weightKg
                onUpdateSet(set.id, reps, total, intensityStr, chosenIntention, loadParts)
            },
            onCancelEdit = { entries.close(entryRow) },
            onDelete = {
                haptic.reject()
                entries.close(entryRow)
                onDeleteSet(set.id, displayNumber)
            },
            simple = simple
        )
    } else if (simple != null) {
        SimpleLoggedSetRow(
            number = displayNumber,
            set = set,
            badge = badge,
            assistanceColumn = simple.assistanceColumn,
            unitSystem = unitSystem,
            addedLoad = addedLoad,
            onEdit = {
                // The second tap of a double tap on the check lands here.
                if (simple.tapGuard.isSettled(SystemClock.uptimeMillis())) startEditing()
            }
        )
    } else {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = dims.spacingXs)
                .clickable(onClickLabel = stringResource(R.string.workout_edit_set_action), onClick = startEditing),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Completed set number badge
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(
                            color = MaterialTheme.semantic.success.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = setTypeLabel(displayNumber, set.setType),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.semanticText.success
                    )
                }

                // Set Weight and Reps
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val repsUnit = pluralStringResource(R.plurals.common_reps_unit, set.reps)
                        val loadDescription = setLoadContentDescription(set, unitSystem, addedLoad)
                        val setValueDescription = loadDescription?.let {
                            stringResource(UxR.string.workout_bodyweight_set_value, it, set.reps, repsUnit)
                        }
                        Text(
                            text = when {
                                // "50 kg (20 · 20 · 10) × 10 reps"
                                LoadDistributionFormatter.shownParts(set.loadParts) != null -> stringResource(
                                    UxR.string.workout_bodyweight_set_value,
                                    setLoadTextWithDistribution(set, unitSystem, addedLoad),
                                    set.reps,
                                    repsUnit
                                )
                                set.weightKg <= 0.0 || addedLoad ->
                                    stringResource(UxR.string.workout_bodyweight_set_value, setLoadText(set.weightKg, unitSystem, addedLoad), set.reps, repsUnit)
                                else ->
                                    stringResource(UxR.string.workout_weighted_set_value, weightText, WeightFormatting.unitLabel(unitSystem), set.reps, repsUnit)
                            },
                            style = AthleticNumber,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .then(
                                    if (setValueDescription != null) {
                                        Modifier.semantics { contentDescription = setValueDescription }
                                    } else {
                                        Modifier
                                    }
                                )
                        )
                        if (set.isWarmup) {
                            Text(
                                text = stringResource(UxR.string.workout_parenthesized_label, stringResource(R.string.workout_warmup_chip)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontStyle = FontStyle.Italic
                            )
                        }
                    }

                    // Under the value, so that a long value does not wrap next to it.
                    badge?.let { RecordMarker(it, Modifier.padding(top = 2.dp)) }

                    // Only a known answer is shown; a set without a record stays UNKNOWN
                    // instead of displaying "Nicht angegeben" as if it were data.
                    if (intention != null && intention != SetIntention.UNKNOWN) {
                        val intentionLabel = stringResource(intention.labelRes())
                        val intentionDescription = stringResource(
                            R.string.workout_set_intention_chip_cd,
                            intentionLabel
                        )
                        Text(
                            text = intentionLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.accentText,
                            fontStyle = FontStyle.Italic,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics {
                                contentDescription = intentionDescription
                            }
                        )
                    }
                }

                // RPE chip
                if (tracksIntensity && intensityText.isNotEmpty()) {
                    val accentColor = rpeColor(set.rpe) ?: MaterialTheme.colorScheme.primary
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = accentColor.copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.3f))
                    ) {
                        Text(
                            text = stringResource(UxR.string.workout_intensity_value, intensitySystem.label(), intensityText),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = rpeTextColor(set.rpe) ?: MaterialTheme.accentText,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                // Tapping the row edits the set (delete lives in edit mode).
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )

            }
        }
    }
}

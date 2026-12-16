package com.thrym.app.presentation.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.shared.workout.SessionExerciseOrder
import com.thrym.shared.workout.SessionOrderRow
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.theme.ButtonSize
import com.thrym.app.presentation.theme.IconSize
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.theme.semantic
import com.thrym.app.presentation.theme.semanticText

/**
 * One block of the workout list: a single exercise or a superset that moves as a whole.
 * [key] is the shared unit key from [SessionExerciseOrder] and stays the same when the block moves.
 */
data class ExerciseRenderGroup(
    val key: String,
    val supersetGroupId: Int?,
    val exercises: List<ExerciseWithSets>
)

/**
 * The superset member to log next after a set of [key]: the following member with open planned
 * sets, after the last member the first one again for the next round. Null outside a superset or
 * when no other member has an open set.
 */
internal fun List<ExerciseRenderGroup>.nextSupersetMember(key: WorkoutExerciseKey): WorkoutExerciseKey? {
    val group = firstOrNull { group ->
        group.supersetGroupId != null && group.exercises.any { it.key == key }
    } ?: return null
    val index = group.exercises.indexOfFirst { it.key == key }
    val count = group.exercises.size
    return (1 until count)
        .map { group.exercises[(index + it) % count] }
        .firstOrNull { it.openSlotCount() > 0 }
        ?.key
}

/** The block that holds [stableKey] (see [stableListKey]), or -1. */
internal fun List<ExerciseRenderGroup>.indexOfExercise(stableKey: String?): Int =
    if (stableKey == null) -1 else indexOfFirst { group -> group.exercises.any { it.key.stableListKey() == stableKey } }

/**
 * The block the workout marks as current ("Übung x von n", the rail): the exercise just added
 * from the picker ([addedFocusKey]) while it is there, else the plan's focus block
 * ([planFocusIndex], the first one with open planned sets). -1 if there is none.
 */
internal fun List<ExerciseRenderGroup>.currentGroupIndex(planFocusIndex: Int, addedFocusKey: String?): Int =
    indexOfExercise(addedFocusKey).takeIf { it >= 0 } ?: planFocusIndex

/**
 * Card expansion after [targetKey] was added from the picker: its block opens, and every other
 * card that is open now ([isExpanded] by block index) closes, so the next set is not logged on
 * the previous exercise by mistake. Closed cards get no entry, so a later plan focus still opens
 * by default; their sets stay as they are, and a tap on the head opens them again.
 */
internal fun List<ExerciseRenderGroup>.expansionForAddedFocus(
    targetKey: String,
    overrides: Map<String, Boolean>,
    isExpanded: (ExerciseWithSets, Int) -> Boolean
): Map<String, Boolean> {
    val targetIndex = indexOfExercise(targetKey)
    if (targetIndex < 0) return overrides
    val changes = flatMapIndexed { index, group ->
        group.exercises.mapNotNull { exercise ->
            val key = exercise.key.stableListKey()
            when {
                index == targetIndex -> key to true
                isExpanded(exercise, index) -> key to false
                else -> null
            }
        }
    }
    return overrides + changes
}

/**
 * Rows of the active workout in the default order: planned snapshots by `(orderIndex, id)`, then
 * ad-hoc exercises in insertion order. An exercise that replaces a slot right now has no row of
 * its own. Built from the eagerly held plan targets, so a move never works on a stale list.
 */
internal fun sessionOrderRows(
    targets: List<WorkoutPlanTarget>,
    addedExercises: List<Exercise>
): List<SessionOrderRow> {
    val planned = targets
        .sortedWith(compareBy(WorkoutPlanTarget::orderIndex, WorkoutPlanTarget::id))
        .map { target ->
            SessionOrderRow(
                key = WorkoutExerciseKey.Planned(target.id).stableListKey(),
                supersetGroupId = target.supersetGroupId,
                planned = true
            )
        }
    val replacementIds = targets.mapNotNullTo(HashSet()) { it.replacementExerciseId }
    val adHoc = addedExercises.distinctBy { it.id }.filterNot { it.id in replacementIds }.map { exercise ->
        SessionOrderRow(
            key = WorkoutExerciseKey.AdHoc(exercise.id).stableListKey(),
            supersetGroupId = null,
            planned = false
        )
    }
    return planned + adHoc
}

/**
 * Arranges [rowsInDefaultOrder] by the stored session order and maps the units back to list
 * groups. Superset runs are formed from the default order, so a stored order can move a block
 * but never split or merge it.
 */
internal fun arrangeExerciseGroups(
    rowsInDefaultOrder: List<ExerciseWithSets>,
    storedKeys: List<String>
): List<ExerciseRenderGroup> {
    val rowsByKey = rowsInDefaultOrder.associateBy { it.key.stableListKey() }
    val rows = rowsInDefaultOrder.map { row ->
        SessionOrderRow(
            key = row.key.stableListKey(),
            supersetGroupId = row.supersetGroupId,
            planned = row.key is WorkoutExerciseKey.Planned
        )
    }
    return SessionExerciseOrder.arrange(rows, storedKeys).map { unit ->
        ExerciseRenderGroup(
            key = unit.key,
            supersetGroupId = unit.supersetGroupId,
            exercises = unit.memberKeys.mapNotNull(rowsByKey::get)
        )
    }
}

internal fun WorkoutExerciseKey.stableListKey(): String = when (this) {
    is WorkoutExerciseKey.Planned -> "planned-$snapshotId"
    is WorkoutExerciseKey.AdHoc -> "adhoc-$exerciseId"
}

@Composable
internal fun supersetTintColor(supersetGroupId: Int?, indexInSuperset: Int): Color? {
    if (supersetGroupId == null || indexInSuperset < 0) return null
    return when (indexInSuperset % 3) {
        0 -> MaterialTheme.semantic.violet
        1 -> MaterialTheme.semantic.sky
        else -> MaterialTheme.semantic.rose
    }
}

/**
 * A superset member's accent: a short bar in the list's left margin, beside the card, in the
 * member's tint (the same as its rest timer). The card keeps its plain surface, so the accent
 * never has to follow the corners of a glass or Ember card. Expects the list's 16 dp start padding.
 */
internal fun Modifier.supersetStripe(color: Color?): Modifier =
    if (color == null) {
        this
    } else {
        drawBehind {
            val width = 3.dp.toPx()
            val inset = 14.dp.toPx()
            if (size.height <= 2 * inset) return@drawBehind
            drawRoundRect(
                color = color,
                topLeft = Offset(-(7.dp.toPx() + width), inset),
                size = Size(width, size.height - 2 * inset),
                cornerRadius = CornerRadius(width / 2)
            )
        }
    }

/**
 * How far the list scrolls so that the next superset member's set entry ([entryTop] to
 * [entryBottom], in list coordinates) ends just above the visible bottom ([viewportBottom]), with
 * the card's head above it where it fits. An entry taller than the viewport aligns its top instead.
 */
internal fun supersetEntryScrollDistance(
    entryTop: Float,
    entryBottom: Float,
    viewportTop: Float,
    viewportBottom: Float
): Float = if (entryBottom - entryTop > viewportBottom - viewportTop) {
    entryTop - viewportTop
} else {
    entryBottom - viewportBottom
}

/** The superset jump: one calm glide, the same 550 ms ease in and out as on iOS. */
internal const val SUPERSET_SCROLL_MILLIS = 550

/** Short follow-up glide when the entry moved during the jump. */
internal const val SUPERSET_CORRECTION_MILLIS = 200

@Composable
internal fun supersetTintTextColor(supersetGroupId: Int?, indexInSuperset: Int): Color? {
    if (supersetGroupId == null || indexInSuperset < 0) return null
    return when (indexInSuperset % 3) {
        0 -> MaterialTheme.semanticText.violet
        1 -> MaterialTheme.semanticText.sky
        else -> MaterialTheme.semanticText.rose
    }
}

/**
 * Up and down arrows of one block in the workout list. [canMoveUp] and [canMoveDown] refer to
 * all blocks, planned and ad-hoc.
 */
internal class ExerciseMoveControls(
    val canMoveUp: Boolean,
    val canMoveDown: Boolean,
    val onMoveUp: () -> Unit,
    val onMoveDown: () -> Unit
)

@Composable
internal fun ExerciseMoveButtons(
    controls: ExerciseMoveControls,
    moveUpDescription: String,
    moveDownDescription: String
) {
    // No tint on the icons: the button's content color also yields the dimmed disabled state.
    val colors = IconButtonDefaults.iconButtonColors(
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
    IconButton(
        onClick = controls.onMoveUp,
        enabled = controls.canMoveUp,
        colors = colors,
        modifier = Modifier.size(ButtonSize.iconButton)
    ) {
        Icon(
            imageVector = Icons.Default.ArrowUpward,
            contentDescription = moveUpDescription,
            modifier = Modifier.size(IconSize.md)
        )
    }
    IconButton(
        onClick = controls.onMoveDown,
        enabled = controls.canMoveDown,
        colors = colors,
        modifier = Modifier.size(ButtonSize.iconButton)
    ) {
        Icon(
            imageVector = Icons.Default.ArrowDownward,
            contentDescription = moveDownDescription,
            modifier = Modifier.size(IconSize.md)
        )
    }
}

@Composable
internal fun SupersetHeader(
    groupId: Int,
    exerciseCount: Int,
    exerciseNames: String,
    moveControls: ExerciseMoveControls? = null
) {
    val dims = thrymDimens
    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        tone = ThrymSurfaceTone.ACCENT,
        border = BorderStroke(1.dp, MaterialTheme.semantic.violet.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = dims.spacingSm,
                    end = if (moveControls != null) dims.spacingXs else dims.spacingSm
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = dims.spacingXs),
                verticalArrangement = Arrangement.spacedBy(dims.spacing2)
            ) {
                Text(
                    text = pluralStringResource(
                        id = R.plurals.workout_superset_header,
                        count = exerciseCount,
                        groupId,
                        exerciseCount
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.semanticText.violet
                )
                Text(
                    text = exerciseNames,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // The arrows move the whole superset; its member cards have none.
            moveControls?.let { controls ->
                ExerciseMoveButtons(
                    controls = controls,
                    moveUpDescription = stringResource(WorkoutR.string.workout_superset_move_up_cd, groupId),
                    moveDownDescription = stringResource(WorkoutR.string.workout_superset_move_down_cd, groupId)
                )
            }
        }
    }
}

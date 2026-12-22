package com.thrym.app.presentation.common

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R

/**
 * The chip chosen above a list of exercises. Cardio is a filter of its own: its exercises train no
 * single muscle group, so they never show up under one.
 */
sealed interface ExerciseFilter {
    data object All : ExerciseFilter
    data object Cardio : ExerciseFilter
    data class Muscle(val group: MuscleGroup) : ExerciseFilter

    fun matches(exercise: Exercise): Boolean = when (this) {
        All -> true
        Cardio -> exercise.category.isCardio
        is Muscle -> !exercise.category.isCardio && exercise.primaryMuscleGroup == group
    }

    companion object {
        private const val SAVED_ALL = ""
        // The name of the category and not of a muscle group, so the two cannot be mixed up.
        private val savedCardio = ExerciseCategory.CARDIO.name

        /** Keeps the chosen chip over rotation and process death. */
        val Saver: Saver<ExerciseFilter, String> = Saver(
            save = { filter ->
                when (filter) {
                    All -> SAVED_ALL
                    Cardio -> savedCardio
                    is Muscle -> filter.group.name
                }
            },
            restore = { saved ->
                when (saved) {
                    SAVED_ALL -> All
                    savedCardio -> Cardio
                    else -> Muscle(MuscleGroup.valueOf(saved))
                }
            }
        )
    }
}

/** "All", "Cardio" (if the list can hold such exercises) and the muscle groups, scrolling sideways. */
@Composable
fun ExerciseFilterChips(
    selected: ExerciseFilter,
    onSelect: (ExerciseFilter) -> Unit,
    modifier: Modifier = Modifier,
    offersCardio: Boolean = true
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()).then(modifier),
        horizontalArrangement = Arrangement.spacedBy(thrymDimens.spacingXs)
    ) {
        FilterChip(
            selected = selected == ExerciseFilter.All,
            onClick = { onSelect(ExerciseFilter.All) },
            label = { Text(stringResource(R.string.common_all)) },
            colors = ThrymInteractiveColors.filterChip()
        )
        if (offersCardio) {
            FilterChip(
                selected = selected == ExerciseFilter.Cardio,
                onClick = { onSelect(ExerciseFilter.Cardio) },
                label = { Text(ExerciseCategory.CARDIO.label()) },
                colors = ThrymInteractiveColors.filterChip(),
                modifier = Modifier.testTag("exercise_filter_cardio")
            )
        }
        MuscleGroup.selectable.forEach { group ->
            val filter = ExerciseFilter.Muscle(group)
            FilterChip(
                selected = selected == filter,
                onClick = { onSelect(filter) },
                label = { Text(group.label()) },
                colors = ThrymInteractiveColors.filterChip()
            )
        }
    }
}

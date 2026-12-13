package com.thrym.app.presentation.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * Which meta plans show their workouts, in the plans tab and in the start sheet.
 *
 * Everything is collapsed, except that a single meta plan is open. Only what the user toggled is
 * kept, so the default still applies to the others when a meta plan is added or deleted.
 */
@Stable
class MetaPlanExpansion internal constructor(choices: Map<Long, Boolean>) {
    private var choices by mutableStateOf(choices)

    constructor() : this(emptyMap())

    fun isExpanded(metaPlanId: Long, metaPlanCount: Int): Boolean =
        choices[metaPlanId] ?: (metaPlanCount == 1)

    fun toggle(metaPlanId: Long, metaPlanCount: Int) {
        choices = choices + (metaPlanId to !isExpanded(metaPlanId, metaPlanCount))
    }

    fun expand(metaPlanId: Long) {
        choices = choices + (metaPlanId to true)
    }

    companion object {
        /** Saves id and state alternately; `1` is expanded. */
        val Saver: Saver<MetaPlanExpansion, Any> = listSaver(
            save = { state -> state.choices.flatMap { (id, expanded) -> listOf(id, if (expanded) 1L else 0L) } },
            restore = { saved -> MetaPlanExpansion(saved.chunked(2).associate { (id, expanded) -> id to (expanded == 1L) }) }
        )
    }
}

@Composable
fun rememberMetaPlanExpansion(): MetaPlanExpansion =
    rememberSaveable(saver = MetaPlanExpansion.Saver) { MetaPlanExpansion() }

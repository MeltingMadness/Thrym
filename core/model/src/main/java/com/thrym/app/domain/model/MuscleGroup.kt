package com.thrym.app.domain.model

import com.thrym.shared.model.MuscleGroupOrder

/**
 * Persisted code; UI labels come from `labelRes()` in core/designsystem.
 *
 * The constants mirror `com.thrym.shared.model.MuscleGroup` name for name. New groups are
 * appended, never inserted, and nothing is renamed: the names are stored in Room and backups.
 */
enum class MuscleGroup {
    BRUST,
    RUECKEN,

    /**
     * Legacy group from before the legs were split into [QUADRIZEPS] and [BEINBIZEPS]. Old data
     * keeps it (custom exercises, check-ins, backups), but nothing offers it for a new choice.
     */
    BEINE,
    SCHULTERN,
    BIZEPS,
    TRIZEPS,
    GESAESS,
    CORE,
    UNTERARME,
    WADEN,
    QUADRIZEPS,
    BEINBIZEPS;

    /** Whether editors, filters and the check-in offer this group for a new choice. */
    val isSelectable: Boolean get() = this != BEINE

    companion object {
        /** Every group in display order, as the shared core and iOS list them. */
        val displayOrder: List<MuscleGroup> by lazy { MuscleGroupOrder.DISPLAY.map { valueOf(it.name) } }

        /** Groups offered for a new choice (editor, filters, check-in), in display order. */
        val selectable: List<MuscleGroup> by lazy { displayOrder.filter { it.isSelectable } }

        fun safeValueOf(name: String, fallback: MuscleGroup = BRUST): MuscleGroup =
            try {
                valueOf(name)
            } catch (_: IllegalArgumentException) {
                fallback
            }
    }
}

package com.thrym.shared.model

/**
 * Which muscle groups the apps offer and in which order they list them. One source for Android,
 * iOS (as `MuscleGroupOrder.shared`) and the shared analytics, so filters, editors, the check-in
 * and the weekly volume list the same groups in the same order.
 *
 * The order groups the body: upper body, arms, legs, core. It is independent of the order of the
 * [MuscleGroup] constants, which only ever grows at the end.
 */
object MuscleGroupOrder {
    /** Every group in display order. The legacy [MuscleGroup.BEINE] sits with the leg groups. */
    val DISPLAY: List<MuscleGroup> = listOf(
        MuscleGroup.BRUST,
        MuscleGroup.RUECKEN,
        MuscleGroup.SCHULTERN,
        MuscleGroup.BIZEPS,
        MuscleGroup.TRIZEPS,
        MuscleGroup.UNTERARME,
        MuscleGroup.BEINE,
        MuscleGroup.QUADRIZEPS,
        MuscleGroup.BEINBIZEPS,
        MuscleGroup.GESAESS,
        MuscleGroup.WADEN,
        MuscleGroup.CORE,
    )

    /** Groups offered for a new choice (editor, filters, check-in), in display order. */
    val SELECTABLE: List<MuscleGroup> = DISPLAY.filter { it.isSelectable }

    /** [DISPLAY] as stored codes, for Swift. */
    val DISPLAY_CODES: List<String> = DISPLAY.map { it.name }

    /** [SELECTABLE] as stored codes, for Swift. */
    val SELECTABLE_CODES: List<String> = SELECTABLE.map { it.name }

    /** Whether [code] names a group that is offered for a new choice; unknown codes are not. */
    fun isSelectableCode(code: String): Boolean = code.trim().uppercase() in SELECTABLE_CODES

    init {
        check(DISPLAY.toSet() == MuscleGroup.entries.toSet() && DISPLAY.size == MuscleGroup.entries.size) {
            "MuscleGroupOrder.DISPLAY must list every MuscleGroup exactly once"
        }
    }
}

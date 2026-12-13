package com.thrym.shared.plans

/**
 * Names of the sub-plans of a meta-plan where the meta-plan is already named.
 *
 * The plan import and the plan templates name the sub-plans of a meta-plan `<meta-plan> · <day>`, e.g.
 * `Herbstblock · Tag 1: Beine` in the meta-plan `Herbstblock`. Where a screen already shows the
 * meta-plan's name (the "up next" card of the home screen), the prefix only repeats it and pushes
 * the day out of view. Both platforms shorten the title through [subPlanTitle].
 */
object MetaPlanNames {
    private const val SEPARATOR = " · "

    /** Name of the plan for one day of a new meta-plan, see [subPlanTitle]. */
    fun subPlanName(metaPlanName: String, dayName: String): String = metaPlanName + SEPARATOR + dayName

    /**
     * [planName] without a leading `<metaPlanName> · `, or [planName] itself if it does not
     * start with it, nothing would remain or there is no meta-plan.
     */
    fun subPlanTitle(planName: String, metaPlanName: String?): String {
        if (metaPlanName.isNullOrBlank()) return planName
        val prefix = metaPlanName + SEPARATOR
        val rest = if (planName.startsWith(prefix)) planName.substring(prefix.length).trim() else ""
        return rest.ifEmpty { planName }
    }
}

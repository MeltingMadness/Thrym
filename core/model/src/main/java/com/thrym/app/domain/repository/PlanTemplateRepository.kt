package com.thrym.app.domain.repository

import com.thrym.app.domain.model.UnitSystem
import com.thrym.shared.plans.templates.PlanTemplateNames

/** Adds the programs of `PlanTemplateCatalog` (`:shared`) to the user's plans. */
interface PlanTemplateRepository {
    /**
     * Creates the plans of the template [templateId] as independent copies, all or nothing.
     * [names] are the texts to store, in the app language; [unitSystem] decides between kg and
     * lb steps.
     *
     * @throws IllegalArgumentException for an unknown template, a blank title or a missing day name
     */
    suspend fun installTemplate(
        templateId: String,
        names: PlanTemplateNames,
        unitSystem: UnitSystem
    ): InstalledPlanTemplate
}

/**
 * [title] is the stored name, numbered if the plain one was taken. [metaPlanId] is null for a
 * template with one workout; [trainingPlanIds] are the new plans in training order.
 */
data class InstalledPlanTemplate(
    val title: String,
    val metaPlanId: Long?,
    val trainingPlanIds: List<Long>
)

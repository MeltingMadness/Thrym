package com.thrym.app.domain.util

import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.shared.plans.MetaPlanMember

/**
 * The items of all meta plans as input of [com.thrym.shared.plans.MetaPlanMembership]: in the order
 * of each meta plan and only with plans from [existingPlanIds].
 */
fun List<MetaTrainingPlan>.toMetaPlanMembers(existingPlanIds: Set<Long>): List<MetaPlanMember> =
    flatMap { metaPlan ->
        metaPlan.items
            .sortedBy { it.orderIndex }
            .filter { it.trainingPlanId in existingPlanIds }
            .map { MetaPlanMember(metaPlanId = metaPlan.id, trainingPlanId = it.trainingPlanId) }
    }

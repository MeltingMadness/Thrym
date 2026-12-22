package com.thrym.shared.ios

import com.thrym.shared.plans.SupersetGroups

/**
 * [SupersetGroups] for the Swift plan editor. Swift gets a list with nulls only as `[Any]`, so here
 * [NONE] stands for an exercise without a superset.
 */
object IosSupersetGroups {
    const val NONE: Int = 0

    fun normalized(groupIds: List<Int>): List<Int> =
        SupersetGroups.normalized(groupIds.map { it.takeIf { id -> id != NONE } }).map { it ?: NONE }
}

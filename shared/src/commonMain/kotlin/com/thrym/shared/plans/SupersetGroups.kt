package com.thrym.shared.plans

/** Superset groups of a plan's rows in their order; null is an exercise on its own. */
object SupersetGroups {
    /**
     * The groups as the workout runs them: only neighbours with the same id form a superset. A group
     * of one exercise is dissolved, parts that were moved apart become own supersets, and the ids
     * count up from 1 in plan order.
     */
    fun normalized(groupIds: List<Int?>): List<Int?> {
        val result = MutableList<Int?>(groupIds.size) { null }
        var nextId = 1
        var start = 0
        while (start < groupIds.size) {
            var end = start + 1
            while (end < groupIds.size && groupIds[end] == groupIds[start]) end++
            if (groupIds[start] != null && end - start > 1) {
                for (index in start until end) result[index] = nextId
                nextId++
            }
            start = end
        }
        return result
    }

    /**
     * Whether two versions of the same plan row agree on being part of a superset. The ids are only
     * labels: saving a plan numbers them anew, also for supersets nobody touched.
     */
    fun sameKind(first: Int?, second: Int?): Boolean = (first == null) == (second == null)
}

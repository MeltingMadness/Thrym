package com.thrym.shared.workout

/** Set numbers count per plan slot, and per exercise for sets without a slot; both platforms share the rule. */
object SetNumbers {
    /**
     * [wanted], or the next number after all [taken] ones if it is already used. A set brought back
     * by undo can find its number given to a newer set; with a duplicate the coach evaluates nothing.
     */
    fun freeNumber(wanted: Int, taken: List<Int>): Int =
        if (wanted in taken) taken.max() + 1 else wanted
}

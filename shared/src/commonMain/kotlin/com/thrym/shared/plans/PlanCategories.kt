package com.thrym.shared.plans

import com.thrym.shared.backup.PlanCategory

/** Entries under one heading; [name] null is "without category". [indices] point into the list given. */
data class PlanCategoryGroup(val name: String?, val indices: List<Int>)

/**
 * Categories of plans and of meta-plans. Both kinds are separate lists, every function here works
 * on one of them. A category exists because an entry carries its name, so an unused one is gone.
 * Upper and lower case do not make two categories.
 */
object PlanCategories {
    /**
     * [input] as it is stored: trimmed, null if nothing is left, and with the spelling of
     * [others] if the category exists there already.
     *
     * @throws IllegalArgumentException if it is longer than [PlanCategory.MAX_LENGTH]
     */
    fun resolve(input: String?, others: List<String?>): String? {
        val name = PlanCategory.normalized(input) ?: return null
        require(PlanCategory.isValid(name)) { "Category is longer than ${PlanCategory.MAX_LENGTH} characters" }
        return names(others).firstOrNull { isSame(it, name) } ?: name
    }

    /** The categories in use, each once. The platform sorts them in the order of its language. */
    fun names(categories: List<String?>): List<String> =
        categories.mapNotNull(PlanCategory::normalized).distinctBy(::key)

    fun isSame(first: String?, second: String?): Boolean =
        PlanCategory.normalized(first)?.let(::key) == PlanCategory.normalized(second)?.let(::key)

    /**
     * The entries with [categories] under their headings, in the order of [sortedNames] (from
     * [names]) and those without a category last. The order inside a group stays. Without any
     * category there is one group without a name: the list then shows no headings at all.
     */
    fun groups(categories: List<String?>, sortedNames: List<String>): List<PlanCategoryGroup> {
        val indicesByKey = categories.indices.groupBy { index -> PlanCategory.normalized(categories[index])?.let(::key) }
        val named = (sortedNames + names(categories)).distinctBy(::key)
            .mapNotNull { name -> indicesByKey[key(name)]?.let { PlanCategoryGroup(name, it) } }
        return named + listOfNotNull(indicesByKey[null]?.let { PlanCategoryGroup(null, it) })
    }

    /**
     * [categories] after renaming [from] to [to]. If another category has the new name already,
     * both become one, spelled like that one. Changing only upper and lower case is a rename too.
     *
     * @throws IllegalArgumentException if [to] is blank or too long
     */
    fun renamed(categories: List<String?>, from: String, to: String): List<String?> {
        val target = requireNotNull(resolve(to, categories.filterNot { isSame(it, from) })) { "Category must not be blank" }
        return categories.map { if (it != null && isSame(it, from)) target else it }
    }

    private fun key(name: String): String = name.trim().lowercase()
}

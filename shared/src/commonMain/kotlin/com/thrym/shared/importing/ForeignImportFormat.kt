package com.thrym.shared.importing

/**
 * The export formats of other apps that Thrym can read. [appName] is the app's own name; it is a
 * proper name and stays untranslated in both languages.
 */
enum class ForeignImportFormat(val appName: String) {
    /** Liftin's CSV export: one row per set, header `Date;Duration;Routine;Exercise;…`. */
    LIFTIN_CSV("Liftin"),

    /** Alpha Progression's "Workouts" CSV: one block per workout, a `#;KG;REPS` table per exercise. */
    ALPHA_PROGRESSION_CSV("Alpha Progression"),

    /**
     * Alpha Progression's "Plans" CSV: one block per training plan with its days and planned
     * exercises. Read by [AlphaProgressionPlanCsvParser]; it creates plans, not workouts.
     */
    ALPHA_PROGRESSION_PLANS_CSV("Alpha Progression"),

    /** Boostcamp's workout history as JSON (from the web app; Boostcamp has no official export). */
    BOOSTCAMP_JSON("Boostcamp"),
    ;

    companion object {
        /** The app names for the "not supported" message, in a stable order, each once. */
        val supportedAppNames: List<String> get() = entries.map { it.appName }.distinct()
    }
}

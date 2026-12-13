package com.thrym.app.presentation.plans

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.thrym.feature.plans.R
import com.thrym.shared.plans.templates.PlanTemplate
import com.thrym.shared.plans.templates.PlanTemplateEquipment
import com.thrym.shared.plans.templates.PlanTemplateGoal
import com.thrym.shared.plans.templates.PlanTemplateLevel
import com.thrym.shared.plans.templates.PlanTemplateNames

/** The texts of one template. [credit] is null for common splits nobody is credited for. */
data class PlanTemplateTexts(
    @param:StringRes val title: Int,
    @param:StringRes val summary: Int,
    @param:StringRes val about: Int,
    @param:StringRes val progress: Int,
    @param:StringRes val credit: Int? = null
) {
    companion object {
        /**
         * By the id of the template in `PlanTemplateCatalog` (`:shared`), which holds no texts.
         * They are in `plan_template_program_strings.xml`.
         */
        val byTemplateId: Map<String, PlanTemplateTexts> = mapOf(
            "ganzkoerper_2" to PlanTemplateTexts(
                title = R.string.plan_template_ganzkoerper_2_title,
                summary = R.string.plan_template_ganzkoerper_2_summary,
                about = R.string.plan_template_ganzkoerper_2_about,
                progress = R.string.plan_template_ganzkoerper_2_progress
            ),
            "ganzkoerper_3" to PlanTemplateTexts(
                title = R.string.plan_template_ganzkoerper_3_title,
                summary = R.string.plan_template_ganzkoerper_3_summary,
                about = R.string.plan_template_ganzkoerper_3_about,
                progress = R.string.plan_template_ganzkoerper_3_progress
            ),
            "fuenf_mal_fuenf" to PlanTemplateTexts(
                title = R.string.plan_template_fuenf_mal_fuenf_title,
                summary = R.string.plan_template_fuenf_mal_fuenf_summary,
                about = R.string.plan_template_fuenf_mal_fuenf_about,
                progress = R.string.plan_template_fuenf_mal_fuenf_progress
            ),
            "wkm" to PlanTemplateTexts(
                title = R.string.plan_template_wkm_title,
                summary = R.string.plan_template_wkm_summary,
                about = R.string.plan_template_wkm_about,
                progress = R.string.plan_template_wkm_progress,
                credit = R.string.plan_template_wkm_credit
            ),
            "gzclp" to PlanTemplateTexts(
                title = R.string.plan_template_gzclp_title,
                summary = R.string.plan_template_gzclp_summary,
                about = R.string.plan_template_gzclp_about,
                progress = R.string.plan_template_gzclp_progress,
                credit = R.string.plan_template_gzclp_credit
            ),
            "ppl_3" to PlanTemplateTexts(
                title = R.string.plan_template_ppl_3_title,
                summary = R.string.plan_template_ppl_3_summary,
                about = R.string.plan_template_ppl_3_about,
                progress = R.string.plan_template_ppl_3_progress
            ),
            "ppl_kurzhantel" to PlanTemplateTexts(
                title = R.string.plan_template_ppl_kurzhantel_title,
                summary = R.string.plan_template_ppl_kurzhantel_summary,
                about = R.string.plan_template_ppl_kurzhantel_about,
                progress = R.string.plan_template_ppl_kurzhantel_progress,
                credit = R.string.plan_template_ppl_kurzhantel_credit
            ),
            "bodyweight" to PlanTemplateTexts(
                title = R.string.plan_template_bodyweight_title,
                summary = R.string.plan_template_bodyweight_summary,
                about = R.string.plan_template_bodyweight_about,
                progress = R.string.plan_template_bodyweight_progress,
                credit = R.string.plan_template_bodyweight_credit
            ),
            "ok_uk_4" to PlanTemplateTexts(
                title = R.string.plan_template_ok_uk_4_title,
                summary = R.string.plan_template_ok_uk_4_summary,
                about = R.string.plan_template_ok_uk_4_about,
                progress = R.string.plan_template_ok_uk_4_progress,
                credit = R.string.plan_template_ok_uk_4_credit
            ),
            "phul" to PlanTemplateTexts(
                title = R.string.plan_template_phul_title,
                summary = R.string.plan_template_phul_summary,
                about = R.string.plan_template_phul_about,
                progress = R.string.plan_template_phul_progress,
                credit = R.string.plan_template_phul_credit
            ),
            "po_beine_4" to PlanTemplateTexts(
                title = R.string.plan_template_po_beine_4_title,
                summary = R.string.plan_template_po_beine_4_summary,
                about = R.string.plan_template_po_beine_4_about,
                progress = R.string.plan_template_po_beine_4_progress
            ),
            "ppl_ok_uk_5" to PlanTemplateTexts(
                title = R.string.plan_template_ppl_ok_uk_5_title,
                summary = R.string.plan_template_ppl_ok_uk_5_summary,
                about = R.string.plan_template_ppl_ok_uk_5_about,
                progress = R.string.plan_template_ppl_ok_uk_5_progress
            ),
            "phat" to PlanTemplateTexts(
                title = R.string.plan_template_phat_title,
                summary = R.string.plan_template_phat_summary,
                about = R.string.plan_template_phat_about,
                progress = R.string.plan_template_phat_progress,
                credit = R.string.plan_template_phat_credit
            ),
            "split_5" to PlanTemplateTexts(
                title = R.string.plan_template_split_5_title,
                summary = R.string.plan_template_split_5_summary,
                about = R.string.plan_template_split_5_about,
                progress = R.string.plan_template_split_5_progress
            ),
            "ppl_6" to PlanTemplateTexts(
                title = R.string.plan_template_ppl_6_title,
                summary = R.string.plan_template_ppl_6_summary,
                about = R.string.plan_template_ppl_6_about,
                progress = R.string.plan_template_ppl_6_progress,
                credit = R.string.plan_template_ppl_6_credit
            ),
            "arnold_6" to PlanTemplateTexts(
                title = R.string.plan_template_arnold_6_title,
                summary = R.string.plan_template_arnold_6_summary,
                about = R.string.plan_template_arnold_6_about,
                progress = R.string.plan_template_arnold_6_progress
            ),
            "fuenf_drei_eins_einsteiger" to PlanTemplateTexts(
                title = R.string.plan_template_fuenf_drei_eins_einsteiger_title,
                summary = R.string.plan_template_fuenf_drei_eins_einsteiger_summary,
                about = R.string.plan_template_fuenf_drei_eins_einsteiger_about,
                progress = R.string.plan_template_fuenf_drei_eins_einsteiger_progress,
                credit = R.string.plan_template_fuenf_drei_eins_einsteiger_credit
            ),
            "fuenf_drei_eins_volumen" to PlanTemplateTexts(
                title = R.string.plan_template_fuenf_drei_eins_volumen_title,
                summary = R.string.plan_template_fuenf_drei_eins_volumen_summary,
                about = R.string.plan_template_fuenf_drei_eins_volumen_about,
                progress = R.string.plan_template_fuenf_drei_eins_volumen_progress,
                credit = R.string.plan_template_fuenf_drei_eins_volumen_credit
            ),
            "nsuns_4" to PlanTemplateTexts(
                title = R.string.plan_template_nsuns_4_title,
                summary = R.string.plan_template_nsuns_4_summary,
                about = R.string.plan_template_nsuns_4_about,
                progress = R.string.plan_template_nsuns_4_progress,
                credit = R.string.plan_template_nsuns_4_credit
            )
        )

        /** Names of the workouts by their day code; several templates share one. */
        val dayNameByCode: Map<String, Int> = mapOf(
            "workout_a" to R.string.plan_template_day_workout_a,
            "workout_b" to R.string.plan_template_day_workout_b,
            "workout_c" to R.string.plan_template_day_workout_c,
            "te_1" to R.string.plan_template_day_te_1,
            "te_2" to R.string.plan_template_day_te_2,
            "day_1" to R.string.plan_template_day_day_1,
            "day_2" to R.string.plan_template_day_day_2,
            "day_3" to R.string.plan_template_day_day_3,
            "day_4" to R.string.plan_template_day_day_4,
            "full_body" to R.string.plan_template_day_full_body,
            "push" to R.string.plan_template_day_push,
            "pull" to R.string.plan_template_day_pull,
            "legs" to R.string.plan_template_day_legs,
            "upper" to R.string.plan_template_day_upper,
            "lower" to R.string.plan_template_day_lower,
            "push_a" to R.string.plan_template_day_push_a,
            "push_b" to R.string.plan_template_day_push_b,
            "pull_a" to R.string.plan_template_day_pull_a,
            "pull_b" to R.string.plan_template_day_pull_b,
            "legs_a" to R.string.plan_template_day_legs_a,
            "legs_b" to R.string.plan_template_day_legs_b,
            "upper_a" to R.string.plan_template_day_upper_a,
            "upper_b" to R.string.plan_template_day_upper_b,
            "lower_a" to R.string.plan_template_day_lower_a,
            "lower_b" to R.string.plan_template_day_lower_b,
            "upper_power" to R.string.plan_template_day_upper_power,
            "lower_power" to R.string.plan_template_day_lower_power,
            "upper_hypertrophy" to R.string.plan_template_day_upper_hypertrophy,
            "lower_hypertrophy" to R.string.plan_template_day_lower_hypertrophy,
            "legs_hypertrophy" to R.string.plan_template_day_legs_hypertrophy,
            "back_shoulders" to R.string.plan_template_day_back_shoulders,
            "chest_arms" to R.string.plan_template_day_chest_arms,
            "chest_back" to R.string.plan_template_day_chest_back,
            "shoulders_arms" to R.string.plan_template_day_shoulders_arms,
            "chest" to R.string.plan_template_day_chest,
            "back" to R.string.plan_template_day_back,
            "shoulders" to R.string.plan_template_day_shoulders,
            "arms" to R.string.plan_template_day_arms,
            "press" to R.string.plan_template_day_press,
            "deadlift" to R.string.plan_template_day_deadlift,
            "bench" to R.string.plan_template_day_bench,
            "squat" to R.string.plan_template_day_squat
        )
    }
}

internal val PlanTemplate.texts: PlanTemplateTexts get() = PlanTemplateTexts.byTemplateId.getValue(id)

/** The names the plans of this template get, in the current app language. */
@Composable
internal fun PlanTemplate.localizedNames(): PlanTemplateNames = PlanTemplateNames(
    title = stringResource(texts.title),
    days = workouts.associate {
        it.dayCode to stringResource(PlanTemplateTexts.dayNameByCode.getValue(it.dayCode))
    }
)

/** "3–6 days" for the narrow line of a card. */
@Composable
internal fun PlanTemplate.daysText(): String =
    if (minDaysPerWeek == maxDaysPerWeek) {
        pluralStringResource(R.plurals.plan_template_days, maxDaysPerWeek, maxDaysPerWeek)
    } else {
        pluralStringResource(R.plurals.plan_template_days_range, maxDaysPerWeek, minDaysPerWeek, maxDaysPerWeek)
    }

/** "3 to 6 days a week", also what TalkBack says for [daysText]. */
@Composable
internal fun PlanTemplate.daysPerWeekText(): String =
    if (minDaysPerWeek == maxDaysPerWeek) {
        pluralStringResource(R.plurals.plan_template_days_per_week, maxDaysPerWeek, maxDaysPerWeek)
    } else {
        stringResource(R.string.plan_template_days_per_week_range, minDaysPerWeek, maxDaysPerWeek)
    }

@Composable
internal fun PlanTemplate.levelText(): String = when {
    minLevel == maxLevel -> minLevel.label()
    minLevel == PlanTemplateLevel.BEGINNER && maxLevel == PlanTemplateLevel.INTERMEDIATE ->
        stringResource(R.string.plan_template_level_beginner_intermediate)
    else -> "${minLevel.label()}–${maxLevel.label()}"
}

@Composable
private fun PlanTemplateLevel.label(): String = stringResource(
    when (this) {
        PlanTemplateLevel.BEGINNER -> R.string.plan_template_level_beginner
        PlanTemplateLevel.INTERMEDIATE -> R.string.plan_template_level_intermediate
        PlanTemplateLevel.ADVANCED -> R.string.plan_template_level_advanced
    }
)

@Composable
internal fun PlanTemplate.goalText(): String = stringResource(
    when {
        goals.size > 1 -> R.string.plan_template_goal_strength_hypertrophy
        PlanTemplateGoal.STRENGTH in goals -> R.string.plan_template_goal_strength
        else -> R.string.plan_template_goal_hypertrophy
    }
)

@Composable
internal fun PlanTemplate.equipmentText(): String = stringResource(
    when (equipment) {
        PlanTemplateEquipment.GYM -> R.string.plan_template_equipment_gym
        PlanTemplateEquipment.HOME -> R.string.plan_template_equipment_home
    }
)

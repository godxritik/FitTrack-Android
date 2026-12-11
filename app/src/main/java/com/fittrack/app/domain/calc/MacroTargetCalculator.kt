package com.fittrack.app.domain.calc

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.Checks
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.fail
import com.fittrack.app.domain.common.fixed
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.MacroOverrides

/** Macro planning defaults. These are configurable adult fitness starting estimates. */
data class MacroPolicy(
    val proteinGPerKgLose: Double = 1.8,
    val proteinGPerKgMaintain: Double = 1.4,
    val proteinGPerKgGain: Double = 1.6,
    val fatPercentOfCalories: Double = 25.0,
    val fibrePer1000Kcal: Double = 14.0,
) {
    fun proteinGPerKg(goal: Goal): Double = when (goal) {
        Goal.LOSE -> proteinGPerKgLose
        Goal.MAINTAIN -> proteinGPerKgMaintain
        Goal.GAIN -> proteinGPerKgGain
    }
}

enum class MacroKind { PROTEIN, CARBOHYDRATE, FAT, FIBRE }

data class MacroTargets(
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val fibreG: Double,
    val sources: Map<MacroKind, TargetSource>,
    val explanation: List<String>,
)

/**
 * Macro targets for planning. These are separate from consumption and are never derived from it.
 * Individual requirements vary, so treat the output as a planning estimate.
 *
 * Energy factors: protein 4 kcal/g, carbohydrate 4 kcal/g, fat 9 kcal/g. Carbohydrate is the
 * remainder of the calorie budget after protein and fat.
 */
object MacroTargetCalculator {

    fun calculate(
        calorieTarget: Double,
        weightKg: Double,
        goal: Goal,
        overrides: MacroOverrides = MacroOverrides(),
        policy: MacroPolicy = MacroPolicy(),
    ): CalcResult<MacroTargets> {
        listOfNotNull(
            Checks.positive("calorieTarget", calorieTarget),
            Checks.positive("weightKg", weightKg),
            overrides.proteinG?.let { Checks.nonNegative("proteinG", it) },
            overrides.carbsG?.let { Checks.nonNegative("carbsG", it) },
            overrides.fatG?.let { Checks.nonNegative("fatG", it) },
            overrides.fibreG?.let { Checks.nonNegative("fibreG", it) },
        ).let { if (it.isNotEmpty()) return CalcResult.Failure(it) }

        val protein = overrides.proteinG ?: (policy.proteinGPerKg(goal) * weightKg)
        val fat = overrides.fatG ?: (policy.fatPercentOfCalories / 100.0 * calorieTarget / 9.0)
        val proteinAndFatKcal = protein * 4.0 + fat * 9.0
        if (proteinAndFatKcal > calorieTarget) {
            return fail(
                IssueCode.INCOMPATIBLE_TARGET,
                "macroTargets",
                "protein and fat targets exceed the calorie target",
            )
        }
        val carbs = if (overrides.carbsG != null) {
            val total = proteinAndFatKcal + overrides.carbsG * 4.0
            if (total > calorieTarget + TOLERANCE_KCAL) {
                return fail(
                    IssueCode.INCOMPATIBLE_TARGET,
                    "carbsG",
                    "manual macro targets exceed the calorie target",
                )
            }
            overrides.carbsG
        } else {
            (calorieTarget - proteinAndFatKcal) / 4.0
        }
        val fibre = overrides.fibreG ?: (policy.fibrePer1000Kcal * calorieTarget / 1000.0)

        val sources = mapOf(
            MacroKind.PROTEIN to if (overrides.proteinG != null) TargetSource.MANUAL else TargetSource.AUTO,
            MacroKind.CARBOHYDRATE to if (overrides.carbsG != null) TargetSource.MANUAL else TargetSource.AUTO,
            MacroKind.FAT to if (overrides.fatG != null) TargetSource.MANUAL else TargetSource.AUTO,
            MacroKind.FIBRE to if (overrides.fibreG != null) TargetSource.MANUAL else TargetSource.AUTO,
        )
        val explanation = listOf(
            "Protein ${protein.fixed(1)} g = ${policy.proteinGPerKg(goal).fixed(1)} g/kg × ${weightKg.fixed(1)} kg (configurable planning default).",
            "Fat ${fat.fixed(1)} g = ${policy.fatPercentOfCalories.fixed(0)} % of ${calorieTarget.fixed(0)} kcal ÷ 9 kcal/g.",
            "Carbohydrate ${carbs.fixed(1)} g = remaining calories ÷ 4 kcal/g.",
            "Fibre ${fibre.fixed(1)} g = ${policy.fibrePer1000Kcal.fixed(0)} g per 1,000 kcal.",
            "Planning estimates only; individual requirements may differ.",
        )
        return CalcResult.Success(MacroTargets(protein, carbs, fat, fibre, sources, explanation))
    }

    private const val TOLERANCE_KCAL = 1e-6
}

package com.fittrack.app.domain.calc

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.progress.WeightLog
import java.time.LocalDate

enum class WeightSource {
    /** Latest entry in the weight history. */
    HISTORY,

    /** No history entries; the weight recorded when the profile was created. */
    PROFILE_BASELINE,
}

data class EffectiveWeight(val kg: Double, val source: WeightSource, val measuredOn: LocalDate?)

/** Why the automatic target is unavailable, in terms the UI can explain. */
enum class AutoUnavailableReason {
    /** No applicable BMR equation has been selected for this sex value (DECISIONS C-08). */
    NO_APPLICABLE_EQUATION,

    /** Outside the supported adult age range. */
    AGE_OUTSIDE_RANGE,

    /** Height, weight or the goal adjustment are outside the supported range. */
    INPUT_OUTSIDE_RANGE,
}

/**
 * Everything the profile and target screens show, computed once by the domain so screens never
 * repeat calculations.
 */
data class ProfileTargetSummary(
    val effectiveWeight: EffectiveWeight,
    /** Automatic estimate, null when unavailable. Present for reference even in manual mode. */
    val automatic: CalorieTargetResult?,
    val automaticUnavailable: AutoUnavailableReason?,
    /** The target in force (automatic or manual), or null if none can be determined. */
    val active: CalorieTargetResult?,
    val activeIssues: List<DomainIssue>,
    val activeWarnings: List<DomainIssue>,
    val macros: CalcResult<MacroTargets>?,
)

/**
 * Combines profile, weight history and the M2 calculators. It adds no formulas of its own:
 * BMR/TDEE come from [TargetCalculator] and macros from [MacroTargetCalculator].
 */
class ProfileTargetsCalculator(
    private val targets: TargetCalculator,
    private val macroPolicy: MacroPolicy = MacroPolicy(),
) {

    /**
     * What can be known before the profile is complete: whether sex or age alone already rule out
     * the automatic target. Uses the calculator policy, so the UI never repeats the age range.
     */
    fun earlyUnavailability(sex: Sex?, birthDate: LocalDate?, today: LocalDate): AutoUnavailableReason? {
        if (sex == Sex.OTHER) return AutoUnavailableReason.NO_APPLICABLE_EQUATION
        val age = birthDate?.let { TargetCalculator.ageYears(it, today) } ?: return null
        return if (age !in targets.policy.adultAgeRange) AutoUnavailableReason.AGE_OUTSIDE_RANGE else null
    }

    fun effectiveWeight(profile: Profile, history: WeightLog?): EffectiveWeight {
        val latest = history?.latest()
        return if (latest != null) {
            EffectiveWeight(latest.weightKg, WeightSource.HISTORY, latest.date)
        } else {
            EffectiveWeight(profile.weightKg, WeightSource.PROFILE_BASELINE, null)
        }
    }

    fun summarize(profile: Profile, history: WeightLog?): ProfileTargetSummary {
        val weight = effectiveWeight(profile, history)
        val effective = profile.withEffectiveWeight(weight.kg)

        val automaticResult = targets.automatic(effective)
        val automatic = automaticResult.getOrNull()
        val unavailable = if (automatic == null) reason(effective, automaticResult) else null

        val activeResult = when (profile.calorieMode) {
            TargetMode.AUTO -> automaticResult
            TargetMode.MANUAL -> targets.manual(effective)
        }
        val active = activeResult.getOrNull()
        val macros = active?.let {
            MacroTargetCalculator.calculate(it.calorieTarget, weight.kg, profile.goal, profile.macroOverrides, macroPolicy)
        }
        return ProfileTargetSummary(
            effectiveWeight = weight,
            automatic = automatic,
            automaticUnavailable = unavailable,
            active = active,
            activeIssues = (activeResult as? CalcResult.Failure)?.issues.orEmpty(),
            activeWarnings = activeResult.warnings,
            macros = macros,
        )
    }

    private fun reason(profile: Profile, result: CalcResult<CalorieTargetResult>): AutoUnavailableReason {
        if (profile.sex == Sex.OTHER) return AutoUnavailableReason.NO_APPLICABLE_EQUATION
        val fields = (result as? CalcResult.Failure)?.issues.orEmpty().mapNotNull { it.field }
        return if ("birthDate" in fields) AutoUnavailableReason.AGE_OUTSIDE_RANGE else AutoUnavailableReason.INPUT_OUTSIDE_RANGE
    }
}

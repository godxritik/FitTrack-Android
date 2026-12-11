package com.fittrack.app.domain.calc

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.Checks
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.fail
import com.fittrack.app.domain.common.fixed
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.profile.TargetMode
import java.time.Clock
import java.time.LocalDate
import java.time.Period

/**
 * Configurable calorie-target policy. Every value is a starting estimate, not a medical
 * recommendation.
 */
data class TargetPolicy(
    /** Fat-loss deficit subtracted from TDEE (proposal). */
    val deficitKcal: Double = 400.0,
    /** Weight-gain surplus added to TDEE (proposal). */
    val surplusKcal: Double = 300.0,
    /** Automatic BMR is limited to these adult ages. */
    val adultAgeRange: IntRange = 18..80,
    val heightCmRange: ClosedFloatingPointRange<Double> = 100.0..250.0,
    val weightKgRange: ClosedFloatingPointRange<Double> = 30.0..300.0,
    val manualTargetRangeKcal: ClosedFloatingPointRange<Double> = 500.0..10000.0,
    /** Allowed size of a user-configured deficit or surplus (Profile.goalAdjustmentKcal). M3 proposal. */
    val goalAdjustmentRangeKcal: ClosedFloatingPointRange<Double> = 0.0..1000.0,
    /** Targets below these values are flagged for review; they are not rejected. */
    val reviewFloorMaleKcal: Double = 1500.0,
    val reviewFloorFemaleKcal: Double = 1200.0,
)

enum class TargetSource { AUTO, MANUAL }

/**
 * Result of a target calculation. BMR and TDEE are estimates (Mifflin–St Jeor), not measured
 * energy expenditure. Null means that value does not apply (for example a manual target with no
 * valid automatic inputs).
 */
data class CalorieTargetResult(
    val calorieTarget: Double,
    val source: TargetSource,
    val bmrKcal: Double?,
    val tdeeKcal: Double?,
    /** Negative for fat loss, positive for gain, zero for maintenance, null for manual targets. */
    val goalAdjustmentKcal: Double?,
    val explanation: List<String>,
)

/**
 * BMR, TDEE and calorie targets.
 *
 * Exercise is never added here. TDEE is built from an activity multiplier that already includes
 * habitual exercise, so logged workouts must not be added on top (PRD §4.3, AC-18).
 */
class TargetCalculator(
    private val clock: Clock,
    val policy: TargetPolicy = TargetPolicy(),
) {

    /** Uses the profile's mode: automatic or manual. */
    fun resolve(profile: Profile): CalcResult<CalorieTargetResult> = when (profile.calorieMode) {
        TargetMode.AUTO -> automatic(profile)
        TargetMode.MANUAL -> manual(profile)
    }

    fun automatic(profile: Profile): CalcResult<CalorieTargetResult> {
        val asOf = LocalDate.now(clock)
        if (profile.sex == Sex.OTHER) {
            return fail(
                IssueCode.OUT_OF_SUPPORTED_RANGE,
                "sex",
                "no validated BMR equation exists for this sex value; enter a manual calorie target",
            )
        }
        val age = ageYears(profile.birthDate, asOf)
            ?: return fail(IssueCode.INVALID_INPUT, "birthDate", "birth date must not be in the future")
        if (age !in policy.adultAgeRange) {
            return fail(
                IssueCode.OUT_OF_SUPPORTED_RANGE,
                "birthDate",
                "automatic calculation is limited to adults aged ${policy.adultAgeRange.first} to ${policy.adultAgeRange.last}; enter a manual calorie target",
            )
        }
        val inputIssues = listOfNotNull(
            Checks.range("heightCm", profile.heightCm, policy.heightCmRange),
            Checks.range("weightKg", profile.weightKg, policy.weightKgRange),
        )
        if (inputIssues.isNotEmpty()) return CalcResult.Failure(inputIssues)

        val bmr = mifflinStJeor(profile.sex, age, profile.heightCm, profile.weightKg)
        val tdee = bmr * profile.activityLevel.multiplier
        val custom = profile.goalAdjustmentKcal
        if (custom != null && profile.goal != Goal.MAINTAIN) {
            Checks.range("goalAdjustmentKcal", custom, policy.goalAdjustmentRangeKcal)?.let { return CalcResult.Failure(listOf(it)) }
        }
        val adjustment = when (profile.goal) {
            Goal.LOSE -> -(custom ?: policy.deficitKcal)
            Goal.MAINTAIN -> 0.0
            Goal.GAIN -> custom ?: policy.surplusKcal
        }
        val target = tdee + adjustment
        val explanation = listOf(
            "BMR ≈ ${bmr.fixed(0)} kcal (Mifflin–St Jeor, estimated, not measured).",
            "TDEE ≈ ${tdee.fixed(0)} kcal = BMR × ${profile.activityLevel.multiplier.fixed(3)} (activity multiplier; it already includes habitual exercise, so logged workouts are not added).",
            "Goal adjustment: ${adjustmentText(profile.goal, adjustment)}.",
            "Calorie target ≈ ${target.fixed(0)} kcal.",
        )
        return CalcResult.Success(
            CalorieTargetResult(target, TargetSource.AUTO, bmr, tdee, adjustment, explanation),
            reviewWarnings(profile.sex, target),
        )
    }

    fun manual(profile: Profile): CalcResult<CalorieTargetResult> {
        val value = profile.manualCalorieTarget
            ?: return fail(IssueCode.MISSING_REQUIRED_DATA, "manualCalorieTarget", "manual calorie mode needs a target value")
        Checks.range("manualCalorieTarget", value, policy.manualTargetRangeKcal)
            ?.let { return CalcResult.Failure(listOf(it)) }
        val reference = automatic(profile).getOrNull()
        val explanation = buildList {
            add("Manual calorie target ${value.fixed(0)} kcal (user-entered).")
            if (reference != null) {
                add("Automatic values shown for reference only: BMR ≈ ${reference.bmrKcal?.fixed(0)} kcal, TDEE ≈ ${reference.tdeeKcal?.fixed(0)} kcal.")
            }
        }
        return CalcResult.Success(
            CalorieTargetResult(
                calorieTarget = value,
                source = TargetSource.MANUAL,
                bmrKcal = reference?.bmrKcal,
                tdeeKcal = reference?.tdeeKcal,
                goalAdjustmentKcal = null,
                explanation = explanation,
            ),
            reviewWarnings(profile.sex, value),
        )
    }

    private fun adjustmentText(goal: Goal, adjustment: Double): String = when (goal) {
        Goal.LOSE -> "deficit ${(-adjustment).fixed(0)} kcal (configurable starting estimate)"
        Goal.MAINTAIN -> "none (maintenance)"
        Goal.GAIN -> "surplus ${adjustment.fixed(0)} kcal (configurable starting estimate)"
    }

    private fun reviewWarnings(sex: Sex, target: Double): List<DomainIssue> {
        val floor = if (sex == Sex.MALE) policy.reviewFloorMaleKcal else policy.reviewFloorFemaleKcal
        return if (target < floor) {
            listOf(
                DomainIssue(
                    IssueCode.SUSPICIOUS_DATA,
                    "calorieTarget",
                    "calorie target is below the review threshold of ${floor.fixed(0)} kcal; review before use",
                ),
            )
        } else {
            emptyList()
        }
    }

    companion object {
        /** Whole years between [birthDate] and [asOf], or null if the birth date is in the future. */
        fun ageYears(birthDate: LocalDate, asOf: LocalDate): Int? {
            if (birthDate.isAfter(asOf)) return null
            return Period.between(birthDate, asOf).years
        }

        /** Mifflin–St Jeor BMR in kcal/day. [Sex.OTHER] has no equation and is rejected by the caller. */
        fun mifflinStJeor(sex: Sex, ageYears: Int, heightCm: Double, weightKg: Double): Double {
            val base = 10.0 * weightKg + 6.25 * heightCm - 5.0 * ageYears
            return when (sex) {
                Sex.MALE -> base + 5.0
                Sex.FEMALE -> base - 161.0
                Sex.OTHER -> throw IllegalArgumentException("no Mifflin–St Jeor equation for this sex value")
            }
        }
    }
}

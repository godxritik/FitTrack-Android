package com.fittrack.app.domain.calc
import com.fittrack.app.domain.model.workout.CompendiumActivity

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.Checks
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.fail
import com.fittrack.app.domain.common.fixed
import com.fittrack.app.domain.common.map
import com.fittrack.app.domain.model.workout.CalorieEstimate
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.DurationSource
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.Intensity
import com.fittrack.app.domain.model.workout.WorkoutSet
import kotlin.math.max

/**
 * Duration-estimation settings. Both values are configurable planning defaults.
 */
data class EstimationPolicy(
    /** Seconds per repetition, including setup and the lift itself. Planning default. */
    val secondsPerRep: Double = 3.0,
    /** Upper bound for any single exercise block. */
    val maxDurationMinutes: Double = 1440.0,
)

/**
 * Input for a single exercise block.
 *
 * [measuredMinutes] is used whenever it is given. Otherwise the duration is estimated from [sets]
 * (see [MetCalorieEstimator.estimatedDurationMinutes]). [bodyWeightKg] is the user's body weight;
 * null is reported as missing data, never replaced by a default.
 */
data class EstimateRequest(
    val category: ExerciseCategory,
    val intensity: Intensity,
    val bodyWeightKg: Double?,
    val mode: CalorieMode,
    val measuredMinutes: Double? = null,
    val sets: List<WorkoutSet> = emptyList(),
    val restSec: Int? = null,
    val transitionSec: Int? = null,
    /** Calorie reference for a library exercise (2024 Compendium). Null uses the category planning table. */
    val activity: CompendiumActivity? = null,
)

/**
 * MET-based estimator.
 *
 * Formulas (DECISIONS C-01, approved 2026-12-11, duration in minutes):
 * - gross kcal = MET × 3.5 × bodyWeightKg / 200 × durationMinutes
 * - net kcal   = max(0, MET − 1) × 3.5 × bodyWeightKg / 200 × durationMinutes
 * Full precision is kept internally; values are rounded only for display.
 *
 * The estimate depends on MET, body weight and duration only. Sets, repetitions and lifted weight
 * affect the estimate only through the duration estimate, never directly, so heavier loads do
 * not raise calories by themselves.
 */
class MetCalorieEstimator(
    private val table: MetReferenceTable = MetReferenceTable.V1,
    private val policy: EstimationPolicy = EstimationPolicy(),
) {

    fun estimate(request: EstimateRequest): CalcResult<CalorieEstimate> {
        val weight = request.bodyWeightKg
            ?: return fail(IssueCode.MISSING_REQUIRED_DATA, "bodyWeightKg", "body weight is required to estimate calories")
        Checks.range("bodyWeightKg", weight, 20.0..400.0)?.let { return CalcResult.Failure(listOf(it)) }
        val activity = request.activity
        val reference = if (activity != null) {
            MetReferenceEntry(
                request.category, request.intensity, activity.met,
                if (activity.assumesRestIncluded) MetBasis.SESSION_INCLUDING_REST else MetBasis.ACTIVE_TIME_ONLY,
            )
        } else {
            table.lookup(request.category, request.intensity)
                ?: return fail(IssueCode.INSUFFICIENT_WORKOUT_INFO, "intensity", "no MET reference for this category and intensity")
        }

        return resolveDuration(request, reference.basis == MetBasis.SESSION_INCLUDING_REST).map { plan ->
            val gross = grossKcal(reference.met, weight, plan.minutes)
            val net = netKcal(reference.met, weight, plan.minutes)
            val warnings = listOf(
                if (activity != null) "MET ${activity.met} is the Compendium 2024 value for code ${activity.code} (${activity.description})." else "MET values are category-intensity planning defaults, not exercise-specific (${table.version}).",
            )
            CalorieEstimate(
                metTableVersion = if (activity != null) CompendiumMet.VERSION else table.version,
                activityCode = activity?.code,
                category = request.category,
                intensity = request.intensity,
                met = reference.met,
                weightKg = weight,
                durationHours = plan.minutes / 60.0,
                durationSource = plan.source,
                grossKcal = gross,
                netKcal = net,
                mode = request.mode,
                kcal = if (request.mode == CalorieMode.GROSS) gross else net,
                formula = FORMULA,
                assumptions = plan.notes + reference.basisNote(),
                warnings = warnings,
            )
        }
    }

    /**
     * Estimated duration from sets: Σ reps × seconds per rep, plus rest between sets (no rest after
     * the final set), plus optional transition time. Returns an insufficient-information failure
     * rather than guessing when repetitions or rest are missing.
     */
    fun estimatedDurationMinutes(
        category: ExerciseCategory,
        sets: List<WorkoutSet>,
        restSec: Int?,
        transitionSec: Int? = null,
    ): CalcResult<Double> {
        if (category == ExerciseCategory.CARDIO) {
            return fail(IssueCode.INSUFFICIENT_WORKOUT_INFO, "measuredMinutes", "cardio duration must be measured")
        }
        if (sets.isEmpty()) {
            return fail(IssueCode.INSUFFICIENT_WORKOUT_INFO, "sets", "no sets recorded, so duration cannot be estimated")
        }
        if (sets.any { (it.reps ?: 0) < 1 }) {
            return fail(IssueCode.INSUFFICIENT_WORKOUT_INFO, "reps", "repetitions are missing for at least one set")
        }
        if (sets.size > 1 && restSec == null) {
            return fail(IssueCode.INSUFFICIENT_WORKOUT_INFO, "restSec", "rest between sets is needed to estimate duration")
        }
        transitionSec?.let { Checks.nonNegative("transitionSec", it.toDouble())?.let { issue -> return CalcResult.Failure(listOf(issue)) } }
        val repSeconds = sets.sumOf { (it.reps ?: 0) * policy.secondsPerRep }
        val restTotal = (sets.size - 1) * (restSec ?: 0)
        val minutes = (repSeconds + restTotal + (transitionSec ?: 0)) / 60.0
        if (minutes > policy.maxDurationMinutes) {
            return fail(IssueCode.OUT_OF_SUPPORTED_RANGE, "sets", "estimated duration exceeds the supported maximum")
        }
        return CalcResult.Success(minutes)
    }

    private data class DurationPlan(val minutes: Double, val source: DurationSource, val notes: List<String>)

    private fun resolveDuration(request: EstimateRequest, restIncludedByBasis: Boolean): CalcResult<DurationPlan> {
        val measured = request.measuredMinutes
        if (measured != null) {
            Checks.positive("measuredMinutes", measured)?.let { return CalcResult.Failure(listOf(it)) }
            Checks.range("measuredMinutes", measured, 0.0..policy.maxDurationMinutes)?.let { return CalcResult.Failure(listOf(it)) }
            val notes = if (restIncludedByBasis) {
                listOf("Measured duration is assumed to include rest periods, matching the MET basis.")
            } else {
                emptyList()
            }
            return CalcResult.Success(DurationPlan(measured, DurationSource.MEASURED, notes))
        }
        return estimatedDurationMinutes(request.category, request.sets, request.restSec, request.transitionSec).map { minutes ->
            val rest = request.restSec ?: 0
            val notes = buildList {
                add("Duration estimated from ${request.sets.size} set(s) × repetitions at ${policy.secondsPerRep.fixed(1)} s per repetition.")
                if (request.sets.size > 1) add("Rest of $rest s between sets; no rest after the final set.")
                if (restIncludedByBasis) add("Estimated duration includes rest periods, matching the MET basis.")
            }
            DurationPlan(minutes, DurationSource.ESTIMATED, notes)
        }
    }

    private fun MetReferenceEntry.basisNote(): List<String> = when (basis) {
        MetBasis.SESSION_INCLUDING_REST -> listOf("MET assumes the duration includes rest periods between sets.")
        MetBasis.ACTIVE_TIME_ONLY -> listOf("MET assumes active time only.")
    }

    companion object {
        const val FORMULA =
            "gross kcal = MET × 3.5 × body weight (kg) / 200 × duration (min); net kcal = max(0, MET − 1) × 3.5 × body weight (kg) / 200 × duration (min)"

        fun grossKcal(met: Double, bodyWeightKg: Double, minutes: Double): Double =
            met * 3.5 * bodyWeightKg / 200.0 * minutes

        fun netKcal(met: Double, bodyWeightKg: Double, minutes: Double): Double =
            max(0.0, met - 1.0) * 3.5 * bodyWeightKg / 200.0 * minutes
    }
}

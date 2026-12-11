package com.fittrack.app.domain.calc

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.flatMap
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.ExerciseRef
import com.fittrack.app.domain.model.workout.Intensity
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.model.workout.WorkoutSet
import com.fittrack.app.domain.model.workout.BodyPart
import com.fittrack.app.domain.validation.WorkoutValidator
import java.time.Instant
import java.time.LocalDate

/** Everything the user states for one exercise block. Nothing is defaulted. */
data class WorkoutRequest(
    val id: String,
    val date: LocalDate,
    val loggedAt: Instant,
    val zoneId: String,
    val bodyPart: BodyPart,
    val exercise: ExerciseRef,
    val sets: List<WorkoutSet>,
    val measuredDurationMin: Double?,
    val sessionDurationMin: Double?,
    val restSec: Int?,
    val intensity: Intensity?,
    val rpe: Int?,
    val notes: String?,
)

/**
 * Validates an exercise block and attaches a calorie estimate when one can be made. If the
 * estimate is impossible (no body weight, no intensity, not enough duration data) the entry is
 * still saved with `calories = null` and a warning, so the gap stays visible.
 */
object WorkoutEntryFactory {

    fun create(
        request: WorkoutRequest,
        bodyWeightKg: Double?,
        calorieMode: CalorieMode,
        estimator: MetCalorieEstimator = MetCalorieEstimator(),
    ): CalcResult<WorkoutEntry> {
        val entry = WorkoutEntry(
            id = request.id,
            date = request.date,
            loggedAt = request.loggedAt,
            zoneId = request.zoneId,
            bodyPart = request.bodyPart,
            exercise = request.exercise,
            sets = request.sets,
            measuredDurationMin = request.measuredDurationMin,
            sessionDurationMin = request.sessionDurationMin,
            restSec = request.restSec,
            intensity = request.intensity ?: request.rpe?.let { Intensity.fromRpe(it) },
            rpe = request.rpe,
            notes = request.notes?.trim()?.takeIf { it.isNotEmpty() },
        )
        return WorkoutValidator.validate(entry).flatMap { validated ->
            val intensity = validated.intensity
            val warnings = mutableListOf<DomainIssue>()
            val calories = if (intensity == null) {
                warnings += DomainIssue(
                    IssueCode.INSUFFICIENT_WORKOUT_INFO,
                    "intensity",
                    "intensity or RPE is needed to estimate calories",
                )
                null
            } else {
                when (val estimate = estimator.estimate(
                    EstimateRequest(
                        category = validated.exercise.category,
                        activity = validated.exercise.compendium,
                        intensity = intensity,
                        bodyWeightKg = bodyWeightKg,
                        mode = calorieMode,
                        measuredMinutes = validated.measuredDurationMin ?: validated.sets.mapNotNull { it.durationMin }.takeIf { it.isNotEmpty() }?.sum(),
                        sets = validated.sets,
                        restSec = validated.restSec,
                    ),
                )) {
                    is CalcResult.Success -> {
                        warnings += estimate.warnings
                        estimate.value
                    }
                    is CalcResult.Failure -> {
                        warnings += estimate.issues
                        null
                    }
                }
            }
            CalcResult.Success(validated.copy(calories = calories), warnings)
        }
    }
}

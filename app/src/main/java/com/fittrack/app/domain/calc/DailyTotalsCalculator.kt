package com.fittrack.app.domain.calc

import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.workout.DurationSource
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.nutrition.NutrientId
import java.time.LocalDate

/**
 * Whether the calorie target already includes habitual exercise.
 * Automatic targets always do (activity multiplier). A manual target may be declared to exclude it.
 */
enum class BaselineBasis { ACTIVITY_INCLUDES_EXERCISE, USER_DECLARED_EXCLUDES_EXERCISE }

data class DayCalorieTarget(val kcal: Double, val baseline: BaselineBasis)

data class AllowancePolicy(
    /** Mirrors the profile's remainingIncludesExercise (DECISIONS D-07). Off by default. */
    val exerciseAdjustmentEnabled: Boolean = false,
)

enum class Completeness { NO_ENTRIES, COMPLETE, PARTIAL, UNKNOWN }

/**
 * Sum over entries that have a known value. Entries with an unknown value are counted but never
 * treated as zero, so [knownTotal] is a lower bound whenever [unknownEntries] is positive.
 */
data class NutrientTotal(val knownTotal: Double, val knownEntries: Int, val unknownEntries: Int) {
    val entryCount: Int get() = knownEntries + unknownEntries

    val completeness: Completeness
        get() = when {
            entryCount == 0 -> Completeness.NO_ENTRIES
            unknownEntries == 0 -> Completeness.COMPLETE
            knownEntries == 0 -> Completeness.UNKNOWN
            else -> Completeness.PARTIAL
        }
}

/** Workout totals. Gross and net are shown separately. [entriesWithoutEstimate] is the incomplete-data count. */
data class WorkoutTotals(
    val entryCount: Int,
    val grossKcal: Double,
    val netKcal: Double,
    val entriesWithoutEstimate: Int,
    /** Total block duration: calorie-estimate duration when present, otherwise the measured block duration. */
    val durationMin: Double = 0.0,
    /** Blocks whose duration was estimated from sets rather than measured. */
    val estimatedDurationEntries: Int = 0,
)

data class DailyTotals(
    val date: LocalDate,
    val foodEntryCount: Int,
    val workoutEntryCount: Int,
    val nutrients: Map<NutrientId, NutrientTotal>,
    val workouts: WorkoutTotals,
    val calorieTarget: DayCalorieTarget?,
    /** Target − consumed. Not clamped: a negative value means the target was exceeded. */
    val remainingBaseKcal: Double?,
    /** Remaining plus net workout kcal, only when explicitly enabled and the baseline excludes exercise. */
    val exerciseAdjustedRemainingKcal: Double?,
    val exerciseAdjustmentNote: String,
    /** Known consumed ÷ target for each macro. Not clamped. Null if there is no target. */
    val macroProgress: Map<MacroKind, Double?>,
) {
    val consumedKcal: Double get() = nutrients.getValue(NutrientId.ENERGY).knownTotal
}

/**
 * Aggregates the stored snapshots for one local date. Entries are filtered by their stored [FoodLogEntry.date]
 * and [WorkoutEntry.date], never by UTC timestamps. Recalculation from the current food library
 * never happens here.
 */
object DailyTotalsCalculator {

    fun calculate(
        date: LocalDate,
        foods: List<FoodLogEntry>,
        workouts: List<WorkoutEntry>,
        calorieTarget: DayCalorieTarget?,
        macroTargets: MacroTargets?,
        policy: AllowancePolicy = AllowancePolicy(),
    ): DailyTotals {
        val dayFoods = foods.filter { it.date == date }.sortedWith(compareBy({ it.loggedAt }, { it.id }))
        val dayWorkouts = workouts.filter { it.date == date }.sortedWith(compareBy({ it.loggedAt }, { it.id }))

        val nutrients: Map<NutrientId, NutrientTotal> = NutrientId.entries.associateWith { id ->
            var known = 0.0
            var knownCount = 0
            var unknownCount = 0
            for (entry in dayFoods) {
                val amount = entry.nutrients.knownAmount(id)
                if (amount == null) {
                    unknownCount++
                } else {
                    known += amount
                    knownCount++
                }
            }
            NutrientTotal(known, knownCount, unknownCount)
        }

        val withCalories = dayWorkouts.mapNotNull { it.calories }
        val workoutTotals = WorkoutTotals(
            entryCount = dayWorkouts.size,
            grossKcal = withCalories.sumOf { it.grossKcal },
            netKcal = withCalories.sumOf { it.netKcal },
            entriesWithoutEstimate = dayWorkouts.size - withCalories.size,
            durationMin = dayWorkouts.sumOf { it.calories?.let { c -> c.durationHours * 60.0 } ?: it.measuredDurationMin ?: 0.0 },
            estimatedDurationEntries = dayWorkouts.count { it.calories?.durationSource == DurationSource.ESTIMATED },
        )

        val consumed = nutrients.getValue(NutrientId.ENERGY).knownTotal
        val remaining = calorieTarget?.let { it.kcal - consumed }
        val (adjusted, note) = when {
            calorieTarget == null -> null to "No calorie target is set."
            !policy.exerciseAdjustmentEnabled -> null to "Exercise-adjusted allowance is turned off."
            calorieTarget.baseline == BaselineBasis.ACTIVITY_INCLUDES_EXERCISE ->
                null to "The target already includes habitual exercise, so workout calories are not added back."
            else -> remaining?.let { it + workoutTotals.netKcal } to
                "Adds net workout kcal because the target is declared to exclude exercise."
        }

        val progress = MacroKind.entries.associateWith { kind ->
            val target = macroTargets?.let { targetFor(kind, it) }
            val consumedAmount = nutrients.getValue(nutrientFor(kind)).knownTotal
            if (target == null || target <= 0.0) null else consumedAmount / target
        }

        return DailyTotals(
            date = date,
            foodEntryCount = dayFoods.size,
            workoutEntryCount = dayWorkouts.size,
            nutrients = nutrients,
            workouts = workoutTotals,
            calorieTarget = calorieTarget,
            remainingBaseKcal = remaining,
            exerciseAdjustedRemainingKcal = adjusted,
            exerciseAdjustmentNote = note,
            macroProgress = progress,
        )
    }

    private fun nutrientFor(kind: MacroKind): NutrientId = when (kind) {
        MacroKind.PROTEIN -> NutrientId.PROTEIN
        MacroKind.CARBOHYDRATE -> NutrientId.CARBOHYDRATE
        MacroKind.FAT -> NutrientId.FAT
        MacroKind.FIBRE -> NutrientId.FIBRE
    }

    private fun targetFor(kind: MacroKind, targets: MacroTargets): Double = when (kind) {
        MacroKind.PROTEIN -> targets.proteinG
        MacroKind.CARBOHYDRATE -> targets.carbsG
        MacroKind.FAT -> targets.fatG
        MacroKind.FIBRE -> targets.fibreG
    }
}

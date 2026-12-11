package com.fittrack.app.domain.validation

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.Checks
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.calc.TargetPolicy
import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.nutrition.NutritionCalculator
import com.fittrack.app.domain.units.MeasurementUnit
import java.time.LocalDate

/** Collects errors and warnings, then returns the appropriate [CalcResult]. */
internal class IssueSink {
    val errors = mutableListOf<DomainIssue>()
    val warnings = mutableListOf<DomainIssue>()

    fun add(issue: DomainIssue?) {
        if (issue != null) errors += issue
    }

    fun <T> finish(value: T): CalcResult<T> =
        if (errors.isEmpty()) CalcResult.Success(value, warnings) else CalcResult.Failure(errors)
}

object ProfileValidator {

    fun validate(profile: Profile, asOf: LocalDate): CalcResult<Profile> {
        val sink = IssueSink()
        sink.add(Checks.nonBlank("id", profile.id))
        if (profile.birthDate.isAfter(asOf)) {
            sink.add(DomainIssue(IssueCode.INVALID_INPUT, "birthDate", "birth date must not be in the future"))
        }
        sink.add(Checks.range("heightCm", profile.heightCm, 50.0..300.0))
        sink.add(Checks.range("weightKg", profile.weightKg, 20.0..400.0))
        profile.goalWeightKg?.let { sink.add(Checks.range("goalWeightKg", it, 20.0..400.0)) }
        if (profile.calorieMode == TargetMode.MANUAL) {
            val manual = profile.manualCalorieTarget
            if (manual == null) {
                sink.add(DomainIssue(IssueCode.MISSING_REQUIRED_DATA, "manualCalorieTarget", "manual calorie mode needs a target"))
            } else {
                sink.add(Checks.range("manualCalorieTarget", manual, TargetPolicy().manualTargetRangeKcal))
            }
        }
        profile.goalAdjustmentKcal?.let { sink.add(Checks.range("goalAdjustmentKcal", it, TargetPolicy().goalAdjustmentRangeKcal)) }
        val overrides = profile.macroOverrides
        overrides.proteinG?.let { sink.add(Checks.nonNegative("proteinG", it)) }
        overrides.carbsG?.let { sink.add(Checks.nonNegative("carbsG", it)) }
        overrides.fatG?.let { sink.add(Checks.nonNegative("fatG", it)) }
        overrides.fibreG?.let { sink.add(Checks.nonNegative("fibreG", it)) }

        val goalWeight = profile.goalWeightKg
        if (goalWeight != null && sink.errors.isEmpty()) {
            if (profile.goal == Goal.LOSE && goalWeight > profile.weightKg) {
                sink.warnings += DomainIssue(IssueCode.SUSPICIOUS_DATA, "goalWeightKg", "goal weight is above current weight for a weight-loss goal")
            }
            if (profile.goal == Goal.GAIN && goalWeight < profile.weightKg) {
                sink.warnings += DomainIssue(IssueCode.SUSPICIOUS_DATA, "goalWeightKg", "goal weight is below current weight for a weight-gain goal")
            }
        }
        return sink.finish(profile)
    }
}

object FoodValidator {

    fun validate(food: Food): CalcResult<Food> {
        val sink = IssueSink()
        sink.add(Checks.nonBlank("id", food.id))
        sink.add(Checks.nonBlank("name", food.name))
        if (food.name.length > 200) {
            sink.add(DomainIssue(IssueCode.INVALID_INPUT, "name", "name must be at most 200 characters"))
        }
        if (food.states.isEmpty()) {
            sink.add(DomainIssue(IssueCode.MISSING_REQUIRED_DATA, "states", "at least one preparation state is required"))
        }
        val seenStates = HashSet<Pair<Preparation, String?>>()
        for (state in food.states) {
            val label = if (state.preparation == Preparation.OTHER) state.otherLabel?.trim() else null
            if (state.preparation == Preparation.OTHER && label.isNullOrEmpty()) {
                sink.add(DomainIssue(IssueCode.MISSING_REQUIRED_DATA, "otherLabel", "OTHER preparation needs a label"))
            }
            if (!seenStates.add(state.preparation to label)) {
                sink.add(DomainIssue(IssueCode.INVALID_INPUT, "states", "each preparation state may appear only once"))
            }
            state.densityGPerMl?.let { sink.add(Checks.positive("densityGPerMl", it)) }
            when (val profile = NutritionCalculator.validate(state.per100g)) {
                is CalcResult.Success -> sink.warnings += profile.warnings
                is CalcResult.Failure -> profile.issues.forEach { sink.add(it) }
            }
            val servingKeys = HashSet<Pair<MeasurementUnit, String?>>()
            for (serving in state.servingUnits) {
                if (!serving.unit.isServingBased) {
                    sink.add(DomainIssue(IssueCode.INVALID_INPUT, "servingUnits", "${serving.unit.name} is a fixed unit, not a serving unit"))
                }
                sink.add(Checks.positive("gramsPerUnit", serving.gramsPerUnit))
                if (serving.unit == MeasurementUnit.CUSTOM && serving.label.isNullOrBlank()) {
                    sink.add(DomainIssue(IssueCode.MISSING_REQUIRED_DATA, "servingUnits", "CUSTOM serving unit needs a label"))
                }
                val key = serving.unit to if (serving.unit == MeasurementUnit.CUSTOM) serving.label?.trim() else null
                if (!servingKeys.add(key)) {
                    sink.add(DomainIssue(IssueCode.INVALID_INPUT, "servingUnits", "duplicate serving unit in one state"))
                }
            }
        }
        return sink.finish(food)
    }
}

object WorkoutValidator {

    private const val MAX_REPS = 1000
    private const val MIN_DURATION_MIN = 0.001
    private const val MAX_DURATION_MIN = 1440.0

    fun validate(entry: WorkoutEntry): CalcResult<WorkoutEntry> {
        val sink = IssueSink()
        sink.add(Checks.nonBlank("id", entry.id))
        sink.add(Checks.nonBlank("exercise.name", entry.exercise.name))
        val category = entry.exercise.category
        val resistance = category != ExerciseCategory.CARDIO
        if (resistance && entry.sets.isEmpty()) {
            sink.add(DomainIssue(IssueCode.INSUFFICIENT_WORKOUT_INFO, "sets", "at least one set is required"))
        }
        if (entry.sets.map { it.index }.toSet().size != entry.sets.size) {
            sink.add(DomainIssue(IssueCode.INVALID_INPUT, "sets", "set indexes must be unique"))
        }
        for (set in entry.sets) {
            sink.add(Checks.intRange("set index", set.index, 1..Int.MAX_VALUE))
            if (resistance) {
                val reps = set.reps
                if (reps == null) {
                    sink.add(DomainIssue(IssueCode.MISSING_REQUIRED_DATA, "reps", "repetitions are required"))
                } else {
                    sink.add(Checks.intRange("reps", reps, 1..MAX_REPS))
                }
            } else if (set.reps != null) {
                sink.add(DomainIssue(IssueCode.INVALID_INPUT, "reps", "cardio sets do not record repetitions"))
            }
            val weight = set.weight
            if (weight != null) {
                if (category == ExerciseCategory.CARDIO) {
                    sink.add(DomainIssue(IssueCode.INVALID_INPUT, "weight", "cardio sets do not record load"))
                }
                if (category == ExerciseCategory.WEIGHTED) {
                    sink.add(Checks.positive("weight", weight))
                } else {
                    sink.add(Checks.nonNegative("weight", weight))
                }
                if (set.weightUnit == null) {
                    sink.add(DomainIssue(IssueCode.MISSING_REQUIRED_DATA, "weightUnit", "a unit is required with a weight"))
                }
            } else if (category == ExerciseCategory.WEIGHTED || category == ExerciseCategory.ASSISTED) {
                sink.add(DomainIssue(IssueCode.MISSING_REQUIRED_DATA, "weight", "weight is required for ${category.name.lowercase()} exercises"))
            }
        }
        entry.measuredDurationMin?.let { sink.add(Checks.range("measuredDurationMin", it, MIN_DURATION_MIN..MAX_DURATION_MIN)) }
        entry.sessionDurationMin?.let { sink.add(Checks.range("sessionDurationMin", it, MIN_DURATION_MIN..MAX_DURATION_MIN)) }
        entry.restSec?.let { sink.add(Checks.intRange("restSec", it, 0..3600)) }
        entry.rpe?.let { sink.add(Checks.intRange("rpe", it, 1..10)) }
        return sink.finish(entry)
    }
}

object WeightValidator {

    /** Range for a single measurement in kg. */
    val WEIGHT_RANGE_KG: ClosedFloatingPointRange<Double> = 20.0..400.0

    fun validate(entry: WeightEntry): CalcResult<WeightEntry> {
        val sink = IssueSink()
        sink.add(Checks.nonBlank("id", entry.id))
        sink.add(Checks.range("weightKg", entry.weightKg, WEIGHT_RANGE_KG))
        return sink.finish(entry)
    }

    /** Like [validate], and additionally rejects measurements dated after [today]. */
    fun validate(entry: WeightEntry, today: LocalDate): CalcResult<WeightEntry> {
        val sink = IssueSink()
        (validate(entry) as? CalcResult.Failure)?.let { sink.errors += it.issues }
        if (entry.date.isAfter(today)) {
            sink.add(DomainIssue(IssueCode.INVALID_INPUT, "date", "a measurement cannot be dated in the future"))
        }
        return sink.finish(entry)
    }

    /** One entry per date and unique ids. Returns every problem found. */
    fun validateSeries(entries: List<WeightEntry>): CalcResult<List<WeightEntry>> {
        val sink = IssueSink()
        entries.forEach { entry -> validate(entry).let { if (it is CalcResult.Failure) sink.errors += it.issues } }
        if (entries.map { it.date }.toSet().size != entries.size) {
            sink.add(DomainIssue(IssueCode.INVALID_INPUT, "date", "only one weight entry is allowed per date"))
        }
        if (entries.map { it.id }.toSet().size != entries.size) {
            sink.add(DomainIssue(IssueCode.INVALID_INPUT, "id", "weight entry ids must be unique"))
        }
        return sink.finish(entries)
    }
}

package com.fittrack.app.domain.validation

import com.fittrack.app.domain.required

import com.fittrack.app.domain.DomainFixtures
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.flatMap
import com.fittrack.app.domain.common.fail
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.food.FoodSource
import com.fittrack.app.domain.model.food.FoodState
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.model.workout.BodyPart
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.model.workout.WorkoutSet
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientProfile
import com.fittrack.app.domain.units.MeasurementUnit
import com.fittrack.app.domain.units.ServingUnit
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationTest {

    private fun codes(result: CalcResult<*>): List<IssueCode> = when (result) {
        is CalcResult.Failure -> result.issues.map { it.code }
        is CalcResult.Success -> emptyList()
    }

    private fun workout(category: ExerciseCategory, vararg sets: WorkoutSet, measured: Double? = null) = WorkoutEntry(
        id = "w", date = DomainFixtures.today, loggedAt = DomainFixtures.now, zoneId = "Asia/Kolkata",
        bodyPart = BodyPart.CHEST, exercise = DomainFixtures.exerciseRef(category = category), sets = sets.toList(),
        measuredDurationMin = measured,
    )

    @Test
    fun validProfilePasses() {
        assertTrue(ProfileValidator.validate(DomainFixtures.profile(), DomainFixtures.today) is CalcResult.Success)
    }

    @Test
    fun birthDateInTheFutureFails() {
        val r = ProfileValidator.validate(DomainFixtures.profile(birthDate = LocalDate.of(2030, 1, 1)), DomainFixtures.today)
        assertEquals(listOf(IssueCode.INVALID_INPUT), codes(r))
    }

    @Test
    fun manualModeNeedsValueInRange() {
        assertEquals(listOf(IssueCode.MISSING_REQUIRED_DATA), codes(ProfileValidator.validate(DomainFixtures.profile(calorieMode = TargetMode.MANUAL), DomainFixtures.today)))
        assertEquals(listOf(IssueCode.OUT_OF_SUPPORTED_RANGE), codes(ProfileValidator.validate(DomainFixtures.profile(calorieMode = TargetMode.MANUAL, manualCalorieTarget = 50.0), DomainFixtures.today)))
    }

    @Test
    fun goalWeightDirectionMismatchWarnsWithoutFailing() {
        val p = DomainFixtures.profile(goal = Goal.LOSE).copy(goalWeightKg = 90.0)
        val r = ProfileValidator.validate(p, DomainFixtures.today) as CalcResult.Success
        assertEquals(1, r.warnings.size)
    }

    @Test
    fun foodMustHaveStatesAndValidNames() {
        val none = DomainFixtures.food(states = emptyList())
        assertEquals(listOf(IssueCode.MISSING_REQUIRED_DATA), codes(FoodValidator.validate(none)))
        val blank = DomainFixtures.food(name = " ", states = listOf(DomainFixtures.rawRice()))
        assertTrue(codes(FoodValidator.validate(blank)).contains(IssueCode.MISSING_REQUIRED_DATA))
    }

    @Test
    fun duplicatePreparationStatesFail() {
        val food = DomainFixtures.food(states = listOf(DomainFixtures.rawRice(), DomainFixtures.rawRice()))
        assertTrue(codes(FoodValidator.validate(food)).contains(IssueCode.INVALID_INPUT))
    }

    @Test
    fun otherPreparationNeedsLabel() {
        val food = DomainFixtures.food(states = listOf(FoodState(Preparation.OTHER, per100g = NutrientProfile())))
        assertTrue(codes(FoodValidator.validate(food)).contains(IssueCode.MISSING_REQUIRED_DATA))
    }

    @Test
    fun fixedUnitCannotBeAServingUnit() {
        val state = DomainFixtures.rawRice().copy(servingUnits = listOf(ServingUnit(MeasurementUnit.G, gramsPerUnit = 1.0, verified = true)))
        assertTrue(codes(FoodValidator.validate(DomainFixtures.food(states = listOf(state)))).contains(IssueCode.INVALID_INPUT))
    }

    @Test
    fun customServingNeedsLabelAndPositiveGrams() {
        val state = DomainFixtures.rawRice().copy(servingUnits = listOf(ServingUnit(MeasurementUnit.CUSTOM, gramsPerUnit = 0.0, verified = true)))
        val codes = codes(FoodValidator.validate(DomainFixtures.food(states = listOf(state))))
        assertTrue(codes.contains(IssueCode.INVALID_INPUT))
        assertTrue(codes.contains(IssueCode.MISSING_REQUIRED_DATA))
    }

    @Test
    fun nonFiniteDensityIsRejected() {
        val state = DomainFixtures.rawRice().copy(densityGPerMl = Double.NaN)
        assertTrue(codes(FoodValidator.validate(DomainFixtures.food(states = listOf(state)))).contains(IssueCode.INVALID_INPUT))
    }

    @Test
    fun suspiciousNutritionWarnsAndSourceIsKept() {
        val state = FoodState(Preparation.RAW, per100g = NutrientProfile.of(NutrientId.ENERGY to 300.0, NutrientId.PROTEIN to 10.0, NutrientId.CARBOHYDRATE to 25.0, NutrientId.FAT to 7.0))
        val r = FoodValidator.validate(DomainFixtures.food(states = listOf(state))) as CalcResult.Success
        assertEquals(IssueCode.SUSPICIOUS_DATA, r.warnings.single().code)
        assertEquals(300.0, r.value.states.single().per100g.knownAmount(NutrientId.ENERGY).required(), 0.0)
    }

    @Test
    fun foodSourceLabelIsAvailable() {
        assertEquals(FoodSource.LABEL, FoodSource.valueOf("LABEL"))
    }

    @Test
    fun weightedSetsNeedPositiveLoadAndUnit() {
        assertEquals(listOf(IssueCode.MISSING_REQUIRED_DATA), codes(WorkoutValidator.validate(workout(ExerciseCategory.WEIGHTED, WorkoutSet(1, 10)))))
        assertTrue(codes(WorkoutValidator.validate(workout(ExerciseCategory.WEIGHTED, WorkoutSet(1, 10, 0.0, WeightUnit.KG)))).contains(IssueCode.INVALID_INPUT))
    }

    @Test
    fun bodyweightAllowsNoLoadButNotNegativeLoad() {
        assertTrue(WorkoutValidator.validate(workout(ExerciseCategory.BODYWEIGHT, WorkoutSet(1, 10))) is CalcResult.Success)
        assertTrue(codes(WorkoutValidator.validate(workout(ExerciseCategory.BODYWEIGHT, WorkoutSet(1, 10, -5.0, WeightUnit.KG)))).contains(IssueCode.INVALID_INPUT))
    }

    @Test
    fun cardioSetsCannotHaveRepsOrLoad() {
        assertTrue(codes(WorkoutValidator.validate(workout(ExerciseCategory.CARDIO, WorkoutSet(1, reps = 10), measured = 20.0))).contains(IssueCode.INVALID_INPUT))
        assertTrue(WorkoutValidator.validate(workout(ExerciseCategory.CARDIO, measured = 20.0)) is CalcResult.Success)
    }

    @Test
    fun repsOutOfRangeAndDuplicateIndexesFail() {
        assertTrue(codes(WorkoutValidator.validate(workout(ExerciseCategory.BODYWEIGHT, WorkoutSet(1, 0)))).contains(IssueCode.OUT_OF_SUPPORTED_RANGE))
        assertTrue(codes(WorkoutValidator.validate(workout(ExerciseCategory.BODYWEIGHT, WorkoutSet(1, 5), WorkoutSet(1, 6)))).contains(IssueCode.INVALID_INPUT))
    }

    @Test
    fun durationBoundsAreEnforced() {
        assertTrue(WorkoutValidator.validate(workout(ExerciseCategory.BODYWEIGHT, WorkoutSet(1, 5), measured = 2000.0)) is CalcResult.Failure)
        assertTrue(WorkoutValidator.validate(workout(ExerciseCategory.BODYWEIGHT, WorkoutSet(1, 5), measured = 0.0)) is CalcResult.Failure)
    }

    @Test
    fun weightSeriesRejectsOutOfRangeAndDuplicateDates() {
        assertTrue(WeightValidator.validate(DomainFixtures.weight(DomainFixtures.today, 5.0)) is CalcResult.Failure)
        val dupes = listOf(DomainFixtures.weight(DomainFixtures.today, 78.0), DomainFixtures.weight(DomainFixtures.today, 77.0))
        assertTrue(WeightValidator.validateSeries(dupes) is CalcResult.Failure)
        assertTrue(WeightValidator.validateSeries(listOf(DomainFixtures.weight(DomainFixtures.today, 78.0))) is CalcResult.Success)
    }

    @Test
    fun flatMapKeepsWarningsInOrder() {
        val first: CalcResult<Int> = CalcResult.Success(1, listOf(DomainIssue(IssueCode.SUSPICIOUS_DATA, "a", "first")))
        val chained = first.flatMap { CalcResult.Success(it + 1, listOf(DomainIssue(IssueCode.SUSPICIOUS_DATA, "b", "second"))) }
        assertEquals(listOf("first", "second"), chained.warnings.map { it.message })
        assertEquals(2, chained.getOrNull())
        val failed = first.flatMap { fail(IssueCode.INVALID_INPUT, "x", "nope") }
        assertTrue(failed is CalcResult.Failure)
    }
}

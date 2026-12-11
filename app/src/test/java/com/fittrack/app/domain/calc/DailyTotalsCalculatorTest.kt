package com.fittrack.app.domain.calc

import com.fittrack.app.domain.required

import com.fittrack.app.domain.DomainFixtures
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.log.FoodLogFactory
import com.fittrack.app.domain.model.log.FoodLogRequest
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.domain.model.workout.BodyPart
import com.fittrack.app.domain.model.workout.CalorieEstimate
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.model.workout.WorkoutSet
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientProfile
import com.fittrack.app.domain.units.MeasurementUnit
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyTotalsCalculatorTest {

    private val today = DomainFixtures.today

    private fun food(date: LocalDate, grams: Double, state: com.fittrack.app.domain.model.food.FoodState = DomainFixtures.rawRice(), id: String = "e-${date}-${grams}") =
        FoodLogFactory.create(
            FoodLogRequest(
                id = id, date = date, loggedAt = DomainFixtures.now, zoneId = DomainFixtures.zone,
                meal = Meal.LUNCH, foodId = "food-rice", foodName = "Rice", state = state,
                quantity = grams, unit = MeasurementUnit.G, unitLabel = null,
            ),
        ).getOrNull().required()

    private fun workout(date: LocalDate, net: Double?, gross: Double?, id: String = "w-$date") = WorkoutEntry(
        id = id, date = date, loggedAt = DomainFixtures.now, zoneId = "Asia/Kolkata", bodyPart = BodyPart.CHEST,
        exercise = DomainFixtures.exerciseRef(),
        sets = listOf(WorkoutSet(1, 10, 60.0, WeightUnit.KG)),
        calories = if (net == null || gross == null) null else CalorieEstimate(
            metTableVersion = "t", category = ExerciseCategory.WEIGHTED,
            intensity = com.fittrack.app.domain.model.workout.Intensity.MODERATE, met = 5.0, weightKg = 78.0,
            durationHours = 0.5, durationSource = com.fittrack.app.domain.model.workout.DurationSource.MEASURED,
            grossKcal = gross, netKcal = net, mode = CalorieMode.NET, kcal = net, formula = "f",
        ),
    )

    private val baseline = DayCalorieTarget(2000.0, BaselineBasis.ACTIVITY_INCLUDES_EXERCISE)

    @Test
    fun emptyDayHasZeroTotalsAndNoEntriesStatus() {
        val totals = DailyTotalsCalculator.calculate(today, emptyList(), emptyList(), baseline, null)
        assertEquals(0, totals.foodEntryCount)
        assertEquals(0, totals.workoutEntryCount)
        assertEquals(0.0, totals.consumedKcal, 0.0)
        assertEquals(Completeness.NO_ENTRIES, totals.nutrients.getValue(NutrientId.ENERGY).completeness)
        assertEquals(2000.0, totals.remainingBaseKcal.required(), 0.0)
    }

    @Test
    fun multipleEntriesAreSummedFromSnapshots() {
        val foods = listOf(food(today, 150.0, id = "a"), food(today, 100.0, DomainFixtures.cookedRice(), id = "b"))
        val totals = DailyTotalsCalculator.calculate(today, foods, emptyList(), baseline, null)
        assertEquals(2, totals.foodEntryCount)
        assertEquals(300.0 + 130.0, totals.consumedKcal, 1e-9)
        assertEquals(15.0 + 2.7, totals.nutrients.getValue(NutrientId.PROTEIN).knownTotal, 1e-9)
        assertEquals(2000.0 - 430.0, totals.remainingBaseKcal.required(), 1e-9)
    }

    @Test
    fun onlyEntriesWithTheRequestedLocalDateAreIncluded() {
        val foods = listOf(food(today, 100.0, id = "today"), food(today.minusDays(1), 100.0, id = "yesterday"))
        val totals = DailyTotalsCalculator.calculate(today, foods, emptyList(), baseline, null)
        assertEquals(1, totals.foodEntryCount)
        assertEquals(200.0, totals.consumedKcal, 1e-9)
    }

    @Test
    fun missingMicronutrientsGivePartialCompletenessWithKnownSubtotal() {
        val withSodium = FoodLogFactory.create(
            FoodLogRequest(
                id = "s", date = today, loggedAt = DomainFixtures.now, zoneId = DomainFixtures.zone, meal = Meal.SNACK,
                foodId = "x", foodName = "Snack",
                state = DomainFixtures.rawRice().copy(per100g = NutrientProfile.of(NutrientId.ENERGY to 100.0, NutrientId.SODIUM to 500.0)),
                quantity = 100.0, unit = MeasurementUnit.G, unitLabel = null,
            ),
        ).getOrNull().required()
        val plain = food(today, 100.0, id = "p")
        val totals = DailyTotalsCalculator.calculate(today, listOf(withSodium, plain), emptyList(), baseline, null)
        val sodium = totals.nutrients.getValue(NutrientId.SODIUM)
        assertEquals(500.0, sodium.knownTotal, 1e-9)
        assertEquals(1, sodium.knownEntries)
        assertEquals(1, sodium.unknownEntries)
        assertEquals(Completeness.PARTIAL, sodium.completeness)
        assertEquals(Completeness.UNKNOWN, totals.nutrients.getValue(NutrientId.POTASSIUM).completeness)
    }

    @Test
    fun exceededTargetGivesNegativeRemainingNotClamped() {
        val foods = listOf(food(today, 1000.0, id = "big"))
        val totals = DailyTotalsCalculator.calculate(today, foods, emptyList(), baseline, null)
        assertEquals(2000.0 - 2000.0, totals.remainingBaseKcal.required(), 1e-9)
        val over = DailyTotalsCalculator.calculate(today, listOf(food(today, 1100.0, id = "over")), emptyList(), baseline, null)
        assertEquals(-200.0, over.remainingBaseKcal.required(), 1e-9)
    }

    @Test
    fun exerciseAdjustmentIsOffByDefault() {
        val totals = DailyTotalsCalculator.calculate(today, emptyList(), listOf(workout(today, 250.0, 292.5)), baseline, null)
        assertNull(totals.exerciseAdjustedRemainingKcal)
        assertTrue(totals.exerciseAdjustmentNote.contains("turned off"))
        // C-02: workout calories stay available for display and reporting even when the add-back is off.
        assertEquals(250.0, totals.workouts.netKcal, 0.0)
        assertEquals(292.5, totals.workouts.grossKcal, 0.0)
    }

    @Test
    fun automaticBaselineNeverAddsExerciseEvenWhenEnabled() {
        val totals = DailyTotalsCalculator.calculate(
            today, emptyList(), listOf(workout(today, 250.0, 292.5)), baseline, null,
            AllowancePolicy(exerciseAdjustmentEnabled = true),
        )
        assertNull(totals.exerciseAdjustedRemainingKcal)
        assertEquals(2000.0, totals.remainingBaseKcal.required(), 0.0)
        assertTrue(totals.exerciseAdjustmentNote.contains("already includes"))
    }

    @Test
    fun userDeclaredBaselineAddsNetWorkoutKcalWhenEnabled() {
        val declared = DayCalorieTarget(2000.0, BaselineBasis.USER_DECLARED_EXCLUDES_EXERCISE)
        val totals = DailyTotalsCalculator.calculate(
            today, listOf(food(today, 100.0, id = "f")), listOf(workout(today, 250.0, 292.5)), declared, null,
            AllowancePolicy(exerciseAdjustmentEnabled = true),
        )
        assertEquals(2000.0 - 200.0 + 250.0, totals.exerciseAdjustedRemainingKcal.required(), 1e-9)
        assertEquals(1800.0, totals.remainingBaseKcal.required(), 1e-9)
    }

    @Test
    fun workoutTotalsKeepGrossAndNetSeparateAndCountMissingEstimates() {
        val workouts = listOf(
            workout(today, net = 200.0, gross = 250.0, id = "a"),
            workout(today, net = null, gross = null, id = "b"),
        )
        val totals = DailyTotalsCalculator.calculate(today, emptyList(), workouts, baseline, null)
        assertEquals(2, totals.workouts.entryCount)
        assertEquals(200.0, totals.workouts.netKcal, 0.0)
        assertEquals(250.0, totals.workouts.grossKcal, 0.0)
        assertEquals(1, totals.workouts.entriesWithoutEstimate)
        assertEquals(2, totals.workoutEntryCount)
    }

    @Test
    fun macroProgressIsRatioAndNullWithoutTargets() {
        val targets = MacroTargets(
            proteinG = 30.0, carbsG = 100.0, fatG = 20.0, fibreG = 10.0,
            sources = emptyMap(), explanation = emptyList(),
        )
        val withTargets = DailyTotalsCalculator.calculate(today, listOf(food(today, 150.0, id = "m")), emptyList(), baseline, targets)
        assertEquals(15.0 / 30.0, withTargets.macroProgress.getValue(MacroKind.PROTEIN).required(), 1e-9)
        assertEquals(37.5 / 100.0, withTargets.macroProgress.getValue(MacroKind.CARBOHYDRATE).required(), 1e-9)
        val noTargets = DailyTotalsCalculator.calculate(today, emptyList(), emptyList(), baseline, null)
        assertNull(noTargets.macroProgress.getValue(MacroKind.FAT))
    }

    @Test
    fun noCalorieTargetLeavesRemainingNull() {
        val totals = DailyTotalsCalculator.calculate(today, listOf(food(today, 100.0, id = "n")), emptyList(), null, null)
        assertNull(totals.remainingBaseKcal)
        assertNull(totals.calorieTarget)
    }

    @Test
    fun totalsDoNotDependOnEntryOrderOrLoggedTimeOnlyWhenSorted() {
        val a = food(today, 100.0, id = "a")
        val b = food(today, 200.0, id = "b")
        val forward = DailyTotalsCalculator.calculate(today, listOf(a, b), emptyList(), baseline, null)
        val reverse = DailyTotalsCalculator.calculate(today, listOf(b, a), emptyList(), baseline, null)
        assertEquals(forward, reverse)
    }

    @Test
    fun snapshotAggregationUsesStoredNutrientsNotCurrentFoodValues() {
        val entry: FoodLogEntry = food(today, 100.0, id = "snap")
        val totals = DailyTotalsCalculator.calculate(today, listOf(entry), emptyList(), baseline, null)
        assertEquals(entry.nutrients.knownAmount(NutrientId.ENERGY).required(), totals.consumedKcal, 0.0)
    }
}

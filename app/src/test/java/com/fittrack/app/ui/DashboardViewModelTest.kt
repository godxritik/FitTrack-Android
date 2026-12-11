package com.fittrack.app.ui

import com.fittrack.app.data.seed.StarterFoods
import com.fittrack.app.domain.calc.BaselineBasis
import com.fittrack.app.domain.calc.Completeness
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.calc.WorkoutEntryFactory
import com.fittrack.app.domain.calc.WorkoutRequest
import com.fittrack.app.domain.calc.CompendiumMet
import com.fittrack.app.domain.model.workout.BodyPart
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.EquipmentType
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.ExerciseRef
import com.fittrack.app.domain.model.workout.Intensity
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.model.workout.WorkoutSet
import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.food.FoodCategory
import com.fittrack.app.domain.model.food.FoodSource
import com.fittrack.app.domain.model.food.FoodState
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.log.FoodLogFactory
import com.fittrack.app.domain.model.log.FoodLogRequest
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientProfile
import com.fittrack.app.domain.units.MeasurementUnit
import com.fittrack.app.testing.MainDispatcherRule
import com.fittrack.app.testing.TestGraph
import com.fittrack.app.testing.must
import com.fittrack.app.ui.dashboard.DashboardViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * M5 dashboard. Nutrient values are synthetic fixtures chosen for easy arithmetic, except the starter
 * rice record. The ViewModel only aggregates existing calculator output; these tests check that wiring.
 */
class DashboardViewModelTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @get:Rule
    val main = MainDispatcherRule()

    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    private val rice: Food = StarterFoods.library.foods.single()
    private val dal = Food(
        id = "dal-1",
        name = "Dal, toor",
        category = FoodCategory.PULSE,
        source = FoodSource.MANUAL,
        states = listOf(FoodState(Preparation.COOKED, per100g = NutrientProfile.of(NutrientId.ENERGY to 100.0, NutrientId.PROTEIN to 5.0))),
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )

    private fun entry(g: TestGraph, id: String, food: Food, grams: Double, date: LocalDate = g.clock.today): FoodLogEntry {
        val request = FoodLogRequest(
            id = id, date = date, loggedAt = g.clock.instant(), zoneId = zone, meal = Meal.LUNCH,
            foodId = food.id, foodName = food.name, state = food.states.single(), quantity = grams,
            unit = MeasurementUnit.G, unitLabel = null,
        )
        return (FoodLogFactory.create(request) as CalcResult.Success).value
    }

    private fun vm(g: TestGraph, date: LocalDate = g.clock.today) = DashboardViewModel(
        initialDate = date, log = g.foodLog, library = g.foods, profiles = g.profiles, weights = g.weights,
        settings = g.settings, notices = g.notices, targets = g.profileTargets, clock = g.clock, zone = zone,
        workouts = g.workouts,
    )

    @Test
    fun emptyDayShowsTargetAndZeroTotals() = runTest {
        val g = TestGraph(tmp.root)
        g.profiles.create(g.profile())
        val state = vm(g).state.first { !it.loading }
        val totals = state.totals.must()
        assertEquals(0.0, totals.consumedKcal, 1e-9)
        assertEquals(state.calorieTarget.must().calorieTarget, totals.remainingBaseKcal.must(), 1e-9)
        assertTrue(state.sections.all { it.entries.isEmpty() })
        assertEquals(Completeness.NO_ENTRIES, totals.nutrients.getValue(NutrientId.PROTEIN).completeness)
    }

    @Test
    fun aggregatesCaloriesAndMacrosAndKeepsUnknownsDistinct() = runTest {
        val g = TestGraph(tmp.root)
        g.profiles.create(g.profile())
        g.foodLog.add(entry(g, "a", rice, 200.0))
        g.foodLog.add(entry(g, "b", dal, 100.0))
        val totals = vm(g).state.first { it.totals?.foodEntryCount == 2 }.totals.must()
        assertEquals(360.0, totals.consumedKcal, 1e-9) // 260 + 100
        assertEquals(10.38, totals.nutrients.getValue(NutrientId.PROTEIN).knownTotal, 1e-9) // 5.38 + 5.0
        // Dal has no recorded fat, so the total is partial rather than a zero.
        assertEquals(Completeness.PARTIAL, totals.nutrients.getValue(NutrientId.FAT).completeness)
    }

    @Test
    fun remainingCaloriesGoNegativeWhenTargetIsExceeded() = runTest {
        val g = TestGraph(tmp.root)
        g.profiles.create(g.profile(mode = TargetMode.MANUAL, manual = 1000.0))
        g.foodLog.add(entry(g, "a", rice, 1000.0)) // 1300 kcal against a 1000 kcal target
        val totals = vm(g).state.first { it.totals?.foodEntryCount == 1 }.totals.must()
        assertEquals(-300.0, totals.remainingBaseKcal.must(), 1e-9)
    }

    @Test
    fun dashboardUpdatesWhenFoodIsAdded() = runTest {
        val g = TestGraph(tmp.root)
        g.profiles.create(g.profile())
        val vm = vm(g)
        assertEquals(0.0, vm.state.first { !it.loading }.totals.must().consumedKcal, 1e-9)
        g.foodLog.add(entry(g, "a", rice, 200.0))
        assertEquals(260.0, vm.state.first { it.totals?.foodEntryCount == 1 }.totals.must().consumedKcal, 1e-9)
    }

    @Test
    fun dashboardUpdatesWhenFoodIsEditedOrDeleted() = runTest {
        val g = TestGraph(tmp.root)
        g.profiles.create(g.profile())
        g.foodLog.add(entry(g, "a", rice, 200.0))
        val vm = vm(g)
        vm.state.first { it.totals?.foodEntryCount == 1 }

        g.foodLog.replace(entry(g, "a", rice, 100.0))
        assertEquals(130.0, vm.state.first { it.totals?.consumedKcal == 130.0 }.totals.must().consumedKcal, 1e-9)

        vm.requestDelete(vm.state.value.sections.flatMap { it.entries }.single())
        vm.confirmDelete()
        assertEquals(0, vm.state.first { it.totals?.foodEntryCount == 0 }.totals.must().foodEntryCount)
    }

    @Test
    fun selectedDateFiltersEntriesAndNavigationChangesDay() = runTest {
        val g = TestGraph(tmp.root)
        g.profiles.create(g.profile())
        val yesterday = g.clock.today.minusDays(1)
        g.foodLog.add(entry(g, "y", rice, 100.0, date = yesterday))
        val vm = vm(g)
        assertEquals(0, vm.state.first { !it.loading }.totals.must().foodEntryCount)

        vm.shiftDay(-1)
        val shown = vm.state.first { it.date == yesterday && it.totals?.foodEntryCount == 1 }
        assertEquals(130.0, shown.totals.must().consumedKcal, 1e-9)
        assertFalse(shown.isToday)
    }

    @Test
    fun targetRecalculatesWhenWeightChanges() = runTest {
        val g = TestGraph(tmp.root)
        g.profiles.create(g.profile(weightKg = 80.0))
        val vm = vm(g)
        val before = vm.state.first { it.calorieTarget != null }.calorieTarget.must().calorieTarget
        g.weights.add(WeightEntry("w1", g.clock.today, 70.0, g.clock.instant(), g.clock.instant()))
        val after = vm.state.first { it.calorieTarget != null && it.calorieTarget.calorieTarget != before }
            .calorieTarget.must().calorieTarget
        assertTrue("lighter body weight lowers the automatic target", after < before)
    }

    @Test
    fun exerciseIsNotAddedBackToAutomaticTargets() = runTest {
        val g = TestGraph(tmp.root)
        // Declared add-back is set, but automatic targets already include habitual exercise.
        g.profiles.create(g.profile().copy(remainingIncludesExercise = true))
        val state = vm(g).state.first { it.calorieTarget != null && it.totals != null }
        val totals = state.totals.must()
        assertEquals(BaselineBasis.ACTIVITY_INCLUDES_EXERCISE, totals.calorieTarget.must().baseline)
        assertNull(totals.exerciseAdjustedRemainingKcal)
        assertEquals(state.calorieTarget.must().calorieTarget - totals.consumedKcal, totals.remainingBaseKcal.must(), 1e-9)
    }

    @Test
    fun workoutBurnIsCountedOnceAndNeverReducesTheFoodAllowance() = runTest {
        val g = TestGraph(tmp.root)
        g.profiles.create(g.profile())
        g.foodLog.add(entry(g, "a", rice, 200.0))
        val request = WorkoutRequest(
            id = "w1", date = g.clock.today, loggedAt = g.clock.instant(), zoneId = zone.id, bodyPart = BodyPart.CHEST,
            exercise = ExerciseRef("starter-bench-barbell", "Barbell bench press", ExerciseCategory.WEIGHTED, EquipmentType.BARBELL, CompendiumMet.RESISTANCE_MULTIPLE),
            sets = listOf(WorkoutSet(1, 10, 60.0, WeightUnit.KG)), measuredDurationMin = 30.0, sessionDurationMin = null,
            restSec = null, intensity = Intensity.MODERATE, rpe = null, notes = null,
        )
        val workout = (WorkoutEntryFactory.create(request, bodyWeightKg = 80.0, calorieMode = CalorieMode.NET) as CalcResult.Success).value
        g.workouts.add(workout)

        val state = vm(g).state.first { it.totals?.workouts?.entryCount == 1 && it.totals?.foodEntryCount == 1 }
        val totals = state.totals.must()
        assertEquals(workout.calories.must().netKcal, totals.workouts.netKcal, 1e-9)
        assertEquals(260.0, totals.consumedKcal, 1e-9)
        // The burn is shown separately and never subtracted from the food allowance.
        assertEquals(state.calorieTarget.must().calorieTarget - 260.0, totals.remainingBaseKcal.must(), 1e-9)
        assertNull(totals.exerciseAdjustedRemainingKcal)
    }
}

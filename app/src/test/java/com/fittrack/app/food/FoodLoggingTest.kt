package com.fittrack.app.food

import com.fittrack.app.data.seed.StarterFoods
import com.fittrack.app.domain.calc.AllowancePolicy
import com.fittrack.app.domain.calc.DailyTotalsCalculator
import com.fittrack.app.domain.calc.FoodSearch
import com.fittrack.app.domain.calc.FoodUsage
import com.fittrack.app.domain.calc.FrequentFoodsRanker
import com.fittrack.app.domain.calc.RankingPolicy
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.food.FoodCategory
import com.fittrack.app.domain.model.food.FoodSource
import com.fittrack.app.domain.model.food.FoodState
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.log.FoodLogFactory
import com.fittrack.app.domain.model.log.FoodLogIntegrity
import com.fittrack.app.domain.model.log.FoodLogRequest
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientProfile
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.units.MeasurementUnit
import com.fittrack.app.testing.TestGraph
import com.fittrack.app.ui.food.DraftCheck
import com.fittrack.app.ui.food.LogTarget
import com.fittrack.app.ui.food.MissingInput
import com.fittrack.app.ui.food.QuantityDraft
import com.fittrack.app.ui.food.QuantityDrafts
import com.fittrack.app.ui.food.rememberConversion
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * M4 food library, favourites and food log. Nutrient values in these tests are synthetic fixtures
 * chosen for easy arithmetic; they are not app data. The starter rice record is the only real value used.
 */
class FoodLoggingTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    private val rice: Food = StarterFoods.library.foods.single()

    private fun dal(now: Instant) = Food(
        id = "dal-1",
        name = "Dal, toor",
        alternativeNames = listOf("Arhar dal"),
        category = FoodCategory.PULSE,
        source = FoodSource.MANUAL,
        states = listOf(
            FoodState(
                Preparation.COOKED,
                per100g = NutrientProfile.of(NutrientId.ENERGY to 100.0, NutrientId.PROTEIN to 5.0),
            ),
        ),
        createdAt = now,
        updatedAt = now,
    )

    private fun entry(
        g: TestGraph,
        id: String,
        food: Food,
        quantity: Double,
        unit: MeasurementUnit = MeasurementUnit.G,
        date: LocalDate = g.clock.today,
    ): FoodLogEntry {
        val request = FoodLogRequest(
            id = id, date = date, loggedAt = g.clock.instant(), zoneId = zone, meal = Meal.LUNCH,
            foodId = food.id, foodName = food.name, state = food.states.single(), quantity = quantity,
            unit = unit, unitLabel = null,
        )
        return (FoodLogFactory.create(request) as CalcResult.Success).value
    }

    private fun energy(entry: FoodLogEntry): Double = entry.nutrients.knownAmount(NutrientId.ENERGY) ?: -1.0

    @Test
    fun libraryPersistsFoodsAndSeedsStarterOnce() = runTest {
        val g = TestGraph(tmp.root)
        assertEquals(DataResult.Ok(true), g.foods.seedIfMissing(StarterFoods.library))
        assertEquals(DataResult.Ok(false), g.foods.seedIfMissing(StarterFoods.library))
        val saved = (g.foods.save(dal(g.clock.instant())) as DataResult.Ok).value

        val restored = g.restarted().foods.observe().first { it is DocumentState.Available } as DocumentState.Available
        assertEquals(2, restored.value.foods.size)
        assertTrue(restored.value.foods.any { it.id == saved.id && it.name == "Dal, toor" })
        assertTrue(g.foods.delete(saved.id) is DataResult.Ok)
        assertEquals(DataErrorKind.NOT_FOUND, (g.foods.delete(saved.id) as DataResult.Err).error.kind)
    }

    @Test
    fun searchMatchesNamesAndAlternativeNames() {
        val foods = listOf(rice, dal(Instant.EPOCH))
        assertEquals(listOf(rice), FoodSearch.search(foods, "chawal"))
        assertEquals(listOf(foods[1]), FoodSearch.search(foods, "  ARHAR   DAL "))
        assertEquals(listOf(foods[1], rice), FoodSearch.search(foods, ""))
    }

    @Test
    fun logEntryCalculatesNutrientsFromQuantityAndUnit() {
        val g = TestGraph(tmp.root)
        val riceEntry = entry(g, "e1", rice, quantity = 200.0, unit = MeasurementUnit.G)
        assertEquals(200.0, riceEntry.resolvedGrams, 1e-9)
        assertEquals(260.0, energy(riceEntry), 1e-9) // 130 kcal per 100 g × 2
        assertEquals(rice.states.single().per100g, riceEntry.per100g)
    }

    @Test
    fun missingServingWeightIsRequestedNotGuessed() {
        val target = LogTarget("e2", Instant.EPOCH, rice.id, rice.name, rice.states, editing = false)
        val base = QuantityDraft(date = LocalDate.of(2026, 12, 11), meal = Meal.LUNCH)

        assertEquals(
            DraftCheck.Blocked(MissingInput.QUANTITY),
            QuantityDrafts.check(target, base, zone),
        )
        val pieceWithoutWeight = base.copy(quantity = "2", unit = MeasurementUnit.PIECE)
        assertEquals(DraftCheck.Blocked(MissingInput.SERVING_WEIGHT), QuantityDrafts.check(target, pieceWithoutWeight, zone))

        val withWeight = pieceWithoutWeight.copy(servingGrams = "40")
        val ready = QuantityDrafts.check(target, withWeight, zone) as DraftCheck.Ready
        assertEquals(80.0, ready.entry.resolvedGrams, 1e-9)
    }

    @Test
    fun historicalEntriesKeepTheirSnapshotAfterFoodEdits() = runTest {
        val g = TestGraph(tmp.root)
        g.foods.save(rice)
        val logged = entry(g, "e3", rice, quantity = 100.0)
        g.foodLog.add(logged)

        g.foods.save(rice.copy(states = listOf(rice.states.single().copy(per100g = NutrientProfile.of(NutrientId.ENERGY to 999.0)))))

        val day = g.restarted().foodLog.observeDay(logged.date).first { it is DocumentState.Available } as DocumentState.Available
        val stored = day.value.entries.single()
        assertEquals(130.0, energy(stored), 1e-9)
        assertTrue(stored.id !in day.value.flaggedIds)
    }

    @Test
    fun logEntriesCanBeEditedAndDeleted() = runTest {
        val g = TestGraph(tmp.root)
        val first = entry(g, "e4", rice, quantity = 200.0)
        g.foodLog.add(first)

        val edited = entry(g, "e4", rice, quantity = 100.0)
        assertEquals(100.0, (g.foodLog.replace(edited) as DataResult.Ok).value.resolvedGrams, 1e-9)
        assertEquals(100.0, g.foodLog.allEntries().single().resolvedGrams, 1e-9)

        assertTrue(g.foodLog.delete(first.date, "e4") is DataResult.Ok)
        assertEquals(DataErrorKind.NOT_FOUND, (g.foodLog.delete(first.date, "e4") as DataResult.Err).error.kind)
        assertTrue(g.foodLog.allEntries().isEmpty())
    }

    @Test
    fun favouritesPersistAndFrequentFoodsRankByUse() = runTest {
        val g = TestGraph(tmp.root)
        g.favourites.set(rice.id, true)
        g.favourites.set("dal-1", true)
        g.favourites.set("dal-1", false)
        val restored = g.restarted().favourites.observe().first { it is DocumentState.Available } as DocumentState.Available
        assertEquals(listOf(rice.id), restored.value.favourites.map { it.foodId })

        val today = g.clock.today
        val usages = listOf(
            FoodUsage(rice.id, today),
            FoodUsage(rice.id, today),
            FoodUsage("dal-1", today.minusDays(1)),
            FoodUsage("deleted-food", today),
            FoodUsage(null, today),
        )
        val ranked = FrequentFoodsRanker(g.clock).rank(usages, setOf(rice.id, "dal-1"), RankingPolicy())
        assertEquals(rice.id, ranked.items.first().foodId)
        assertEquals(2, ranked.items.size)
        assertEquals(1, ranked.ignoredUnavailable)
        assertEquals(1, ranked.ignoredWithoutReference)
    }

    @Test
    fun dailyTotalsSumSnapshotsAndIntegrityFlagsTamperedEntries() = runTest {
        val g = TestGraph(tmp.root)
        val today = g.clock.today
        val riceEntry = entry(g, "e5", rice, quantity = 200.0)
        val dalEntry = entry(g, "e6", dal(g.clock.instant()), quantity = 100.0)
        val tampered = riceEntry.copy(id = "e7", nutrients = NutrientProfile.of(NutrientId.ENERGY to 1.0))
        listOf(riceEntry, dalEntry, tampered).forEach { assertTrue(g.foodLog.add(it) is DataResult.Ok) }

        val totals = DailyTotalsCalculator.calculate(
            today, listOf(riceEntry, dalEntry), emptyList(), calorieTarget = null, macroTargets = null, policy = AllowancePolicy(),
        )
        assertEquals(360.0, totals.consumedKcal, 1e-9) // 260 + 100

        val day = g.foodLog.observeDay(today).first { it is DocumentState.Available } as DocumentState.Available
        assertEquals(setOf("e7"), day.value.flaggedIds)
        assertTrue(FoodLogIntegrity.verify(riceEntry).isEmpty())
        assertNotNull(day.value.entries.firstOrNull { it.id == "e7" })
    }

    @Test
    fun rememberedDensityIsSavedToTheFoodWithoutChangingPastEntries() = runTest {
        val g = TestGraph(tmp.root)
        val food = dal(g.clock.instant())
        g.foods.save(food)
        val target = LogTarget("e8", g.clock.instant(), food.id, food.name, food.states, editing = false)
        val draft = QuantityDraft(date = g.clock.today, meal = Meal.LUNCH, quantity = "200", unit = MeasurementUnit.ML, density = "1.05", remember = true)
        val ready = QuantityDrafts.check(target, draft, zone) as DraftCheck.Ready
        g.foodLog.add(ready.entry)

        assertTrue(rememberConversion(g.foods, ready.entry, draft) is DataResult.Ok)

        val saved = (g.restarted().foods.observe().first { it is DocumentState.Available } as DocumentState.Available).value.foods.single()
        assertEquals(1.05, saved.states.single().densityGPerMl ?: -1.0, 1e-9)
        val logged = g.foodLog.allEntries().single()
        assertEquals(210.0, logged.resolvedGrams, 1e-9)
        assertEquals(1.05, logged.conversion.densityGPerMl ?: -1.0, 1e-9)
    }

    @Test
    fun foodCategoryPersistsWithTheFood() = runTest {
        val g = TestGraph(tmp.root)
        g.foods.save(dal(g.clock.instant()).copy(category = FoodCategory.SWEET))
        val restored = (g.restarted().foods.observe().first { it is DocumentState.Available } as DocumentState.Available).value.foods.single()
        assertEquals(FoodCategory.SWEET, restored.category)
    }
}

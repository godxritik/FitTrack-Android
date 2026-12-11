package com.fittrack.app.domain.model

import com.fittrack.app.domain.required

import com.fittrack.app.domain.DomainFixtures
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.food.FoodState
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.model.food.resolveState
import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.log.FoodLogFactory
import com.fittrack.app.domain.model.log.FoodLogIntegrity
import com.fittrack.app.domain.model.log.FoodLogRequest
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientProfile
import com.fittrack.app.domain.units.MeasurementUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodLogTest {

    private fun request(
        state: FoodState,
        quantity: Double,
        unit: MeasurementUnit,
        unitLabel: String? = null,
        name: String = "Basmati rice",
    ) = FoodLogRequest(
        id = "entry-1",
        date = DomainFixtures.today,
        loggedAt = DomainFixtures.now,
        zoneId = DomainFixtures.zone,
        meal = Meal.LUNCH,
        foodId = "food-rice",
        foodName = name,
        state = state,
        quantity = quantity,
        unit = unit,
        unitLabel = unitLabel,
    )

    private fun entry(result: CalcResult<FoodLogEntry>): FoodLogEntry =
        result.getOrNull() ?: throw AssertionError("expected success, got $result")

    @Test
    fun brief150GramsOf200KcalFoodAddsExactly300Kcal() {
        val e = entry(FoodLogFactory.create(request(DomainFixtures.rawRice(), 150.0, MeasurementUnit.G)))
        assertEquals(150.0, e.resolvedGrams, 1e-9)
        assertEquals(300.0, e.nutrients.knownAmount(NutrientId.ENERGY).required(), 1e-9)
    }

    @Test
    fun rawAndCookedAreNutritionallyDistinctForTheSameGrams() {
        val raw = entry(FoodLogFactory.create(request(DomainFixtures.rawRice(), 100.0, MeasurementUnit.G)))
        val cooked = entry(FoodLogFactory.create(request(DomainFixtures.cookedRice(), 100.0, MeasurementUnit.G)))
        assertEquals(200.0, raw.nutrients.knownAmount(NutrientId.ENERGY).required(), 1e-9)
        assertEquals(130.0, cooked.nutrients.knownAmount(NutrientId.ENERGY).required(), 1e-9)
        assertEquals(Preparation.COOKED, cooked.preparation)
    }

    @Test
    fun eggPiecesResolveThroughVerifiedEdibleWeight() {
        val e = entry(FoodLogFactory.create(request(DomainFixtures.egg(), 3.0, MeasurementUnit.PIECE)))
        assertEquals(150.0, e.resolvedGrams, 1e-9)
        assertEquals(3.0, e.quantity, 0.0)
        assertEquals(MeasurementUnit.PIECE, e.unit)
        assertEquals(143.0 * 1.5, e.nutrients.knownAmount(NutrientId.ENERGY).required(), 1e-9)
    }

    @Test
    fun missingQuantityConversionCreatesNoEntry() {
        val result = FoodLogFactory.create(request(DomainFixtures.rawRice(), 2.0, MeasurementUnit.CUP))
        assertTrue(result is CalcResult.Failure)
        assertEquals(IssueCode.MISSING_REQUIRED_DATA, (result as CalcResult.Failure).issues.single().code)
    }

    @Test
    fun volumeWithoutDensityIsRejected() {
        val result = FoodLogFactory.create(request(DomainFixtures.rawRice(), 200.0, MeasurementUnit.ML))
        assertTrue(result is CalcResult.Failure)
    }

    @Test
    fun invalidQuantityIsRejectedAndNothingIsCreated() {
        val result = FoodLogFactory.create(request(DomainFixtures.rawRice(), 0.0, MeasurementUnit.G))
        assertTrue(result is CalcResult.Failure)
    }

    @Test
    fun blankFoodNameIsRejected() {
        assertTrue(FoodLogFactory.create(request(DomainFixtures.rawRice(), 10.0, MeasurementUnit.G, name = "  ")) is CalcResult.Failure)
    }

    @Test
    fun historicalSnapshotDoesNotChangeWhenTheFoodIsEdited() {
        val original = entry(FoodLogFactory.create(request(DomainFixtures.rawRice(), 150.0, MeasurementUnit.G)))
        // Editing the library food means producing a new state; the stored entry keeps its own copy.
        val edited = DomainFixtures.rawRice().copy(per100g = NutrientProfile.of(NutrientId.ENERGY to 999.0))
        val later = entry(FoodLogFactory.create(request(edited, 150.0, MeasurementUnit.G)))
        assertEquals(300.0, original.nutrients.knownAmount(NutrientId.ENERGY).required(), 1e-9)
        assertEquals(200.0, original.per100g.knownAmount(NutrientId.ENERGY).required(), 1e-9)
        assertNotEquals(original.nutrients, later.nutrients)
    }

    @Test
    fun multiStateFoodRequiresExplicitPreparation() {
        val food = DomainFixtures.food(states = listOf(DomainFixtures.rawRice(), DomainFixtures.cookedRice()))
        assertTrue(food.resolveState(null) is CalcResult.Failure)
        assertEquals(Preparation.COOKED, food.resolveState(Preparation.COOKED).getOrNull().required().preparation)
        assertTrue(food.resolveState(Preparation.BOILED) is CalcResult.Failure)
    }

    @Test
    fun singleStateFoodIsUnambiguous() {
        val food = DomainFixtures.food(states = listOf(DomainFixtures.rawRice()))
        assertEquals(Preparation.RAW, food.resolveState(null).getOrNull().required().preparation)
    }

    @Test
    fun otherPreparationNeedsItsLabelToMatch() {
        val pressure = FoodState(Preparation.OTHER, otherLabel = "pressure-cooked", per100g = DomainFixtures.brief200Kcal)
        val food = DomainFixtures.food(states = listOf(pressure))
        assertTrue(food.resolveState(Preparation.OTHER, "pressure-cooked") is CalcResult.Success)
        assertTrue(food.resolveState(Preparation.OTHER, "boiled") is CalcResult.Failure)
    }

    @Test
    fun unicodeAndHindiNamesArePreserved() {
        val name = "दाल (तूर), पकी हुई — ಕನ್ನಡ"
        val e = entry(FoodLogFactory.create(request(DomainFixtures.cookedRice(), 100.0, MeasurementUnit.G, name = name)))
        assertEquals(name, e.foodName)
    }

    @Test
    fun integrityCheckAcceptsUntamperedEntryAndFlagsTamperedValues() {
        val e = entry(FoodLogFactory.create(request(DomainFixtures.rawRice(), 150.0, MeasurementUnit.G)))
        assertTrue(FoodLogIntegrity.verify(e).isEmpty())
        val tampered = e.copy(nutrients = e.nutrients.copy(known = e.nutrients.known + (NutrientId.ENERGY to 1.0)))
        assertEquals(listOf("kcal"), FoodLogIntegrity.verify(tampered).map { it.field })
    }

    @Test
    fun entryKeepsUnknownNutrientsUnknown() {
        val e = entry(FoodLogFactory.create(request(DomainFixtures.rawRice(), 150.0, MeasurementUnit.G)))
        assertNull(e.nutrients.knownAmount(NutrientId.FIBRE))
    }

    @Test
    fun stateWithoutPerHundredGramsValuesStillCreatesEntryWithUnknowns() {
        val sparse = FoodState(Preparation.RAW, per100g = NutrientProfile.of(NutrientId.ENERGY to 100.0))
        val e = entry(FoodLogFactory.create(request(sparse, 50.0, MeasurementUnit.G)))
        assertEquals(50.0, e.nutrients.knownAmount(NutrientId.ENERGY).required(), 1e-9)
        assertNull(e.nutrients.knownAmount(NutrientId.PROTEIN))
    }
}

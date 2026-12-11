package com.fittrack.app.domain.nutrition

import com.fittrack.app.domain.required

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.DomainFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionCalculatorTest {

    private val brief = DomainFixtures.brief200Kcal

    @Test
    fun scalesPerHundredGramsExactly() {
        // Brief example: 200 kcal, 10 g protein, 25 g carbs, 7 g fat per 100 g; 150 g consumed.
        val scaled = NutritionCalculator.scale(brief, 150.0)
        assertEquals(300.0, scaled.knownAmount(NutrientId.ENERGY).required(), 1e-9)
        assertEquals(15.0, scaled.knownAmount(NutrientId.PROTEIN).required(), 1e-9)
        assertEquals(37.5, scaled.knownAmount(NutrientId.CARBOHYDRATE).required(), 1e-9)
        assertEquals(10.5, scaled.knownAmount(NutrientId.FAT).required(), 1e-9)
    }

    @Test
    fun unknownNutrientsStayUnknownNotZero() {
        val scaled = NutritionCalculator.scale(brief, 150.0)
        assertEquals(NutrientValue.Unknown, scaled[NutrientId.FIBRE])
        assertEquals(NutrientValue.Unknown, scaled[NutrientId.SODIUM])
        assertFalse(scaled.known.containsKey(NutrientId.FIBRE))
    }

    @Test
    fun explicitZeroIsKnownZero() {
        val profile = NutrientProfile.of(NutrientId.SODIUM to 0.0)
        assertEquals(NutrientValue.Known(0.0), NutritionCalculator.scale(profile, 200.0)[NutrientId.SODIUM])
    }

    @Test
    fun fractionalAndLargeQuantitiesScaleLinearly() {
        assertEquals(1.0, NutritionCalculator.scale(brief, 0.5).knownAmount(NutrientId.ENERGY).required(), 1e-9)
        assertEquals(200_000.0, NutritionCalculator.scale(brief, 100_000.0).knownAmount(NutrientId.ENERGY).required(), 1e-6)
    }

    @Test
    fun zeroGramsGiveZeroKnownAmounts() {
        assertEquals(0.0, NutritionCalculator.scale(brief, 0.0).knownAmount(NutrientId.ENERGY).required(), 0.0)
    }

    @Test
    fun negativeGramsAreAProgrammingError() {
        var thrown = false
        try {
            NutritionCalculator.scale(brief, -1.0)
        } catch (_: IllegalArgumentException) {
            thrown = true
        }
        assertTrue(thrown)
    }

    @Test
    fun negativeAndNonFiniteNutrientsAreRejected() {
        val cases = listOf(
            NutrientProfile.of(NutrientId.FAT to -0.1),
            NutrientProfile.of(NutrientId.PROTEIN to Double.NaN),
            NutrientProfile.of(NutrientId.ENERGY to Double.POSITIVE_INFINITY),
        )
        for (profile in cases) {
            val result = NutritionCalculator.validate(profile)
            assertTrue(result is CalcResult.Failure)
            assertEquals(IssueCode.INVALID_INPUT, (result as CalcResult.Failure).issues.single().code)
        }
    }

    @Test
    fun consistentDataPassesWithoutWarnings() {
        val result = NutritionCalculator.validate(brief) as CalcResult.Success
        assertTrue(result.warnings.isEmpty())
    }

    @Test
    fun energyInconsistentWithMacrosWarnsAndKeepsSourceValue() {
        // Macros give 203 kcal; reporting 300 kcal is far beyond ±15 %.
        val profile = NutrientProfile.of(NutrientId.ENERGY to 300.0, NutrientId.PROTEIN to 10.0, NutrientId.CARBOHYDRATE to 25.0, NutrientId.FAT to 7.0)
        val result = NutritionCalculator.validate(profile) as CalcResult.Success
        assertEquals(300.0, result.value.knownAmount(NutrientId.ENERGY).required(), 0.0)
        assertEquals(IssueCode.SUSPICIOUS_DATA, result.warnings.single().code)
    }

    @Test
    fun energyWithinToleranceDoesNotWarn() {
        // 4·10 + 4·25 + 9·7 = 203; 210 is within 15 %.
        val profile = NutrientProfile.of(NutrientId.ENERGY to 210.0, NutrientId.PROTEIN to 10.0, NutrientId.CARBOHYDRATE to 25.0, NutrientId.FAT to 7.0)
        assertTrue((NutritionCalculator.validate(profile) as CalcResult.Success).warnings.isEmpty())
    }

    @Test
    fun implausibleMacroTotalsWarn() {
        val profile = NutrientProfile.of(NutrientId.PROTEIN to 60.0, NutrientId.CARBOHYDRATE to 60.0)
        assertEquals(1, (NutritionCalculator.validate(profile) as CalcResult.Success).warnings.size)
    }

    @Test
    fun subsetViolationsWarn() {
        val sugarAboveCarbs = NutrientProfile.of(NutrientId.CARBOHYDRATE to 5.0, NutrientId.SUGARS to 9.0)
        val satAboveFat = NutrientProfile.of(NutrientId.FAT to 2.0, NutrientId.SATURATED_FAT to 3.0)
        assertTrue((NutritionCalculator.validate(sugarAboveCarbs) as CalcResult.Success).warnings.isNotEmpty())
        assertTrue((NutritionCalculator.validate(satAboveFat) as CalcResult.Success).warnings.isNotEmpty())
    }

    @Test
    fun sanityLimitsAreConfigurable() {
        val profile = NutrientProfile.of(NutrientId.ENERGY to 500.0)
        val strict = NutritionSanityPolicy(maxEnergyKcalPer100g = 400.0)
        assertTrue((NutritionCalculator.validate(profile, strict) as CalcResult.Success).warnings.isNotEmpty())
        assertTrue((NutritionCalculator.validate(profile) as CalcResult.Success).warnings.isEmpty())
    }

    @Test
    fun warningsDoNotCreateValues() {
        val profile = NutrientProfile.of(NutrientId.ENERGY to 900.0)
        assertEquals(setOf(NutrientId.ENERGY), NutritionCalculator.validate(profile).getOrNull().required().known.keys)
    }
}

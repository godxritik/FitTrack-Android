package com.fittrack.app.domain.units

import com.fittrack.app.domain.required

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.getOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnitConverterTest {

    private val none = ConversionContext()
    private val density = ConversionContext(densityGPerMl = 1.03)
    private val egg = ConversionContext(servingUnits = listOf(ServingUnit(MeasurementUnit.PIECE, gramsPerUnit = 50.0, verified = true)))

    private fun grams(quantity: Double, unit: MeasurementUnit, context: ConversionContext, label: String? = null): Double =
        UnitConverter.resolve(quantity, unit, label, context).getOrNull().required().grams

    private fun failureCode(result: CalcResult<ResolvedMass>): IssueCode {
        val failure = result as? CalcResult.Failure ?: throw AssertionError("expected failure, got $result")
        return failure.issues.single().code
    }

    @Test
    fun massUnitsConvertDirectlyToGrams() {
        val table = listOf(
            Triple(150.0, MeasurementUnit.G, 150.0),
            Triple(0.15, MeasurementUnit.KG, 150.0),
            Triple(150000.0, MeasurementUnit.MG, 150.0),
            Triple(1.0, MeasurementUnit.OZ, 28.349523125),
            Triple(2.5, MeasurementUnit.KG, 2500.0),
        )
        for ((quantity, unit, expected) in table) {
            assertEquals("$quantity ${unit.name}", expected, grams(quantity, unit, none), 1e-9)
        }
    }

    @Test
    fun volumeConvertsOnlyWithDensity() {
        assertEquals(103.0, grams(100.0, MeasurementUnit.ML, density), 1e-9)
        assertEquals(515.0, grams(0.5, MeasurementUnit.L, density), 1e-9)
        assertEquals(MeasurementUnit.ML, UnitConverter.resolve(1.0, MeasurementUnit.ML, null, density).getOrNull().required().unit)
    }

    @Test
    fun oneMillilitreIsNeverAssumedToBeOneGram() {
        // No density → missing data, not a silent 1 g/ml.
        assertEquals(IssueCode.MISSING_REQUIRED_DATA, failureCode(UnitConverter.resolve(100.0, MeasurementUnit.ML, null, none)))
    }

    @Test
    fun piecesConvertOnlyWithVerifiedEdibleWeight() {
        val result = UnitConverter.resolve(3.0, MeasurementUnit.PIECE, null, egg).getOrNull().required()
        assertEquals(150.0, result.grams, 1e-9)
        assertEquals(3.0, result.quantity, 0.0)
        assertEquals(MeasurementUnit.PIECE, result.unit)
        assertEquals(ConversionMethod.VERIFIED_SERVING, result.conversion.method)
    }

    @Test
    fun fractionalQuantitiesAreAllowed() {
        assertEquals(25.0, grams(0.5, MeasurementUnit.PIECE, egg), 1e-9)
        assertEquals(0.75 * 1000.0, grams(0.75, MeasurementUnit.KG, none), 1e-9)
    }

    @Test
    fun missingServingWeightIsReportedNotAssumed() {
        assertEquals(IssueCode.MISSING_REQUIRED_DATA, failureCode(UnitConverter.resolve(1.0, MeasurementUnit.CUP, null, none)))
        assertEquals(IssueCode.MISSING_REQUIRED_DATA, failureCode(UnitConverter.resolve(1.0, MeasurementUnit.PIECE, null, egg.copy(servingUnits = emptyList()))))
    }

    @Test
    fun unverifiedServingWeightIsRejected() {
        val unverified = ConversionContext(servingUnits = listOf(ServingUnit(MeasurementUnit.ML.let { MeasurementUnit.SLICE }, gramsPerUnit = 30.0, verified = false)))
        assertEquals(IssueCode.UNSUPPORTED_CONVERSION, failureCode(UnitConverter.resolve(1.0, MeasurementUnit.SLICE, null, unverified)))
    }

    @Test
    fun customUnitsNeedMatchingLabel() {
        val custom = ConversionContext(servingUnits = listOf(ServingUnit(MeasurementUnit.CUSTOM, label = "katori", gramsPerUnit = 120.0, verified = true)))
        assertEquals(120.0, grams(1.0, MeasurementUnit.CUSTOM, custom, label = "katori"), 1e-9)
        assertEquals(IssueCode.MISSING_REQUIRED_DATA, failureCode(UnitConverter.resolve(1.0, MeasurementUnit.CUSTOM, "bowl", custom)))
        assertEquals(IssueCode.MISSING_REQUIRED_DATA, failureCode(UnitConverter.resolve(1.0, MeasurementUnit.CUSTOM, null, custom)))
    }

    @Test
    fun invalidQuantitiesAreRejected() {
        val invalid = listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        for (quantity in invalid) {
            assertEquals("quantity $quantity", IssueCode.INVALID_INPUT, failureCode(UnitConverter.resolve(quantity, MeasurementUnit.G, null, none)))
        }
    }

    @Test
    fun resultOverflowIsRejected() {
        assertEquals(IssueCode.INVALID_INPUT, failureCode(UnitConverter.resolve(1e308, MeasurementUnit.KG, null, none)))
    }

    @Test
    fun largeValidQuantityIsAccepted() {
        assertEquals(1.0e9, grams(1.0e6, MeasurementUnit.KG, none), 1e-3)
    }

    @Test
    fun originalQuantityAndUnitArePreserved() {
        val result = UnitConverter.resolve(2.0, MeasurementUnit.TBSP, "heaped", ConversionContext(servingUnits = listOf(ServingUnit(MeasurementUnit.TBSP, gramsPerUnit = 12.0, verified = true)))).getOrNull().required()
        assertEquals(2.0, result.quantity, 0.0)
        assertEquals(MeasurementUnit.TBSP, result.unit)
        assertEquals(24.0, result.grams, 1e-9)
    }

    @Test
    fun fixedUnitClassificationIsConsistent() {
        assertTrue(MeasurementUnit.G.isFixedMass)
        assertTrue(MeasurementUnit.ML.isFixedVolume)
        assertTrue(MeasurementUnit.PIECE.isServingBased)
        assertNull(MeasurementUnit.PIECE.gramsPerUnit)
    }
}

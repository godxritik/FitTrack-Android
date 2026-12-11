package com.fittrack.app.domain.units

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.Checks
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.common.fail
import com.fittrack.app.domain.common.flatMap
import com.fittrack.app.domain.common.map

/**
 * Deterministic conversion of a user-entered quantity into grams.
 *
 * Rules:
 * - Mass units convert directly.
 * - Volume converts only with a valid food density. 1 ml is never assumed to be 1 g.
 * - Serving units (piece, slice, cup, …) convert only with a verified serving weight of the same
 *   unit (and label for CUSTOM). Missing → [IssueCode.MISSING_REQUIRED_DATA]; unverified →
 *   [IssueCode.UNSUPPORTED_CONVERSION]. Nothing is assumed.
 * - Quantities must be finite and greater than zero; fractions are allowed.
 * - The original quantity and unit are returned alongside the resolved grams.
 */
object UnitConverter {

    fun resolve(
        quantity: Double,
        unit: MeasurementUnit,
        unitLabel: String?,
        context: ConversionContext,
    ): CalcResult<ResolvedMass> {
        Checks.positive("quantity", quantity)?.let { return CalcResult.Failure(listOf(it)) }
        val label = unitLabel?.trim()?.takeIf { it.isNotEmpty() }
        if (unit == MeasurementUnit.CUSTOM && label == null) {
            return fail(IssueCode.MISSING_REQUIRED_DATA, "unitLabel", "a custom unit needs a label")
        }
        val mass = unit.gramsPerUnit
        val volume = unit.millilitresPerUnit
        val conversion: CalcResult<ConversionSnapshot> = when {
            mass != null -> CalcResult.Success(ConversionSnapshot(ConversionMethod.FIXED_MASS, mass))
            volume != null -> volumeConversion(volume, context)
            else -> servingConversion(unit, label, context)
        }
        return conversion.flatMap { snapshot ->
            val grams = quantity * snapshot.gramsPerEnteredUnit
            if (!grams.isFinite()) {
                fail(IssueCode.INVALID_INPUT, "quantity", "resolved mass is out of range")
            } else {
                CalcResult.Success(ResolvedMass(quantity, unit, label, grams, snapshot))
            }
        }
    }

    private fun volumeConversion(millilitresPerUnit: Double, context: ConversionContext): CalcResult<ConversionSnapshot> {
        val density = context.densityGPerMl
            ?: return fail(
                IssueCode.MISSING_REQUIRED_DATA,
                "densityGPerMl",
                "this food has no verified density, so volume cannot be converted to grams",
            )
        Checks.positive("densityGPerMl", density)?.let { return CalcResult.Failure(listOf(it)) }
        return CalcResult.Success(
            ConversionSnapshot(
                method = ConversionMethod.FIXED_VOLUME_WITH_DENSITY,
                gramsPerEnteredUnit = millilitresPerUnit * density,
                densityGPerMl = density,
            ),
        )
    }

    private fun servingConversion(
        unit: MeasurementUnit,
        label: String?,
        context: ConversionContext,
    ): CalcResult<ConversionSnapshot> {
        val match = context.servingUnits.firstOrNull {
            it.unit == unit && (unit != MeasurementUnit.CUSTOM || it.label == label)
        } ?: return fail(
            IssueCode.MISSING_REQUIRED_DATA,
            "servingUnit",
            "no serving weight is recorded for ${unit.name} on this food",
        )
        if (!match.verified) {
            return fail(
                IssueCode.UNSUPPORTED_CONVERSION,
                "servingUnit",
                "the serving weight for ${unit.name} is not verified",
            )
        }
        Checks.positive("gramsPerUnit", match.gramsPerUnit)?.let { return CalcResult.Failure(listOf(it)) }
        return CalcResult.Success(
            ConversionSnapshot(
                method = ConversionMethod.VERIFIED_SERVING,
                gramsPerEnteredUnit = match.gramsPerUnit,
                servingLabel = match.label,
            ),
        )
    }
}

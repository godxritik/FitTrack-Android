package com.fittrack.app.domain.units

import kotlinx.serialization.Serializable

/**
 * A food-specific serving conversion, e.g. one roti = 40 g. [verified] means the weight comes
 * from an authoritative source or was confirmed by the user (DATA_SCHEMA §2). Only verified
 * conversions are used by [UnitConverter].
 */
@Serializable
data class ServingUnit(
    val unit: MeasurementUnit,
    val label: String? = null,
    val gramsPerUnit: Double,
    val verified: Boolean = false,
)

enum class ConversionMethod { FIXED_MASS, FIXED_VOLUME_WITH_DENSITY, VERIFIED_SERVING }

/**
 * How a quantity was turned into grams. Stored with every food log entry so history stays
 * explainable after the food or its conversions change.
 */
@Serializable
data class ConversionSnapshot(
    val method: ConversionMethod,
    /** Grams per one unit as entered (for example 1000 for KG, 1.03 × 1 for ML at density 1.03). */
    val gramsPerEnteredUnit: Double,
    val densityGPerMl: Double? = null,
    val servingLabel: String? = null,
)

/** Food-specific data that unit conversion may use. */
data class ConversionContext(
    val densityGPerMl: Double? = null,
    val servingUnits: List<ServingUnit> = emptyList(),
)

/** A quantity in the user's own unit, plus the resolved edible mass. */
data class ResolvedMass(
    val quantity: Double,
    val unit: MeasurementUnit,
    val unitLabel: String?,
    val grams: Double,
    val conversion: ConversionSnapshot,
)

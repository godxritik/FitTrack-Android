package com.fittrack.app.domain.units

/**
 * Units a user can enter a quantity in. Names match the DATA_SCHEMA unit enum (plus KG, MG, L,
 * which the M2 brief requires and the schema is extended with).
 *
 * Fixed units convert without food data:
 * - mass: G, KG, MG, OZ (international avoirdupois ounce, 28.349523125 g) → [gramsPerUnit];
 * - volume: ML, L → [millilitresPerUnit], converted to grams only with a verified density.
 *
 * Every other unit is food-specific (PIECE, SLICE, CUP, TBSP, TSP, SERVING, CUSTOM) and converts
 * only through a verified serving conversion stored on the food. Nothing is assumed for them.
 */
enum class MeasurementUnit(val gramsPerUnit: Double? = null, val millilitresPerUnit: Double? = null) {
    G(gramsPerUnit = 1.0),
    KG(gramsPerUnit = 1000.0),
    MG(gramsPerUnit = 0.001),
    OZ(gramsPerUnit = 28.349523125),
    ML(millilitresPerUnit = 1.0),
    L(millilitresPerUnit = 1000.0),
    PIECE,
    SLICE,
    CUP,
    TBSP,
    TSP,
    SERVING,
    CUSTOM,
    ;

    val isFixedMass: Boolean get() = gramsPerUnit != null

    val isFixedVolume: Boolean get() = millilitresPerUnit != null

    /** True for units that need a food-specific serving conversion. */
    val isServingBased: Boolean get() = !isFixedMass && !isFixedVolume
}

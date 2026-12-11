package com.fittrack.app.domain.units

import com.fittrack.app.domain.model.food.FoodState

/** One unit a user can pick. [needsInfo] means a density or serving weight must be supplied first. */
data class UnitOption(val unit: MeasurementUnit, val label: String?, val needsInfo: Boolean)

/** Units offered for a food state. Nothing is assumed: unverified or missing conversions are flagged. */
object UnitOptions {
    /** Serving kinds a user can define when a food has no verified weight for them. */
    val SERVING_KINDS: List<MeasurementUnit> = listOf(
        MeasurementUnit.PIECE, MeasurementUnit.SLICE, MeasurementUnit.CUP,
        MeasurementUnit.TBSP, MeasurementUnit.TSP, MeasurementUnit.SERVING, MeasurementUnit.CUSTOM,
    )

    fun available(state: FoodState): List<UnitOption> {
        val fixed = listOf(
            UnitOption(MeasurementUnit.G, null, false),
            UnitOption(MeasurementUnit.KG, null, false),
            UnitOption(MeasurementUnit.ML, null, state.densityGPerMl == null),
            UnitOption(MeasurementUnit.L, null, state.densityGPerMl == null),
        )
        val verified = state.servingUnits.filter { it.verified }.map { UnitOption(it.unit, it.label, false) }
        val unverifiedKinds = SERVING_KINDS.filter { kind ->
            verified.none { it.unit == kind } || kind == MeasurementUnit.CUSTOM
        }.map { UnitOption(it, null, true) }
        return fixed + verified + unverifiedKinds
    }
}

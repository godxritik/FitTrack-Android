package com.fittrack.app.domain.nutrition

import com.fittrack.app.domain.serialization.NutrientProfileSerializer
import kotlinx.serialization.Serializable

/** Explicit answer to "what is this nutrient amount?" */
sealed interface NutrientValue {
    data class Known(val amount: Double) : NutrientValue

    /** Not measured or not supplied. This is never the same as zero. */
    data object Unknown : NutrientValue
}

/**
 * Nutrient amounts per a fixed basis (per 100 g for food profiles, or the consumed amount for
 * log snapshots), in the canonical units of [NutrientId].
 *
 * Only known amounts are stored. A nutrient that is absent is [NutrientValue.Unknown]. Zero must
 * be recorded explicitly as `NutrientId to 0.0`.
 */
@Serializable(with = NutrientProfileSerializer::class)
data class NutrientProfile(val known: Map<NutrientId, Double> = emptyMap()) {

    operator fun get(id: NutrientId): NutrientValue =
        known[id]?.let { NutrientValue.Known(it) } ?: NutrientValue.Unknown

    fun knownAmount(id: NutrientId): Double? = known[id]

    companion object {
        fun of(vararg pairs: Pair<NutrientId, Double>): NutrientProfile = NutrientProfile(mapOf(*pairs))
    }
}

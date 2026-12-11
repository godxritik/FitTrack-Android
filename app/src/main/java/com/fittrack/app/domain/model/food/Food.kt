package com.fittrack.app.domain.model.food

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.fail
import com.fittrack.app.domain.nutrition.NutrientProfile
import com.fittrack.app.domain.serialization.InstantIsoSerializer
import com.fittrack.app.domain.units.ConversionContext
import com.fittrack.app.domain.units.ServingUnit
import java.time.Instant
import kotlinx.serialization.Serializable

/**
 * Preparation state. Each state has its own per-100 g profile, so raw and cooked forms of the
 * same food are never treated as interchangeable (PRD §4.2).
 */
enum class Preparation { RAW, COOKED, DRY, BOILED, FRIED, GRILLED, BAKED, OTHER }

enum class FoodCategory {
    GRAIN, PULSE, DAIRY, EGG, MEAT, FISH, VEGETABLE, FRUIT, NUT_OR_SEED, FAT_OIL, SWEET, BEVERAGE, SNACK, MIXED_DISH, OTHER,
}

/** Where the nutrition data came from. [LABEL] is a packaged-food label (added to DATA_SCHEMA in M2). */
enum class FoodSource { MANUAL, AI, SEED, IMPORTED, LABEL }

@Serializable
data class FoodState(
    val preparation: Preparation,
    /** Required when [preparation] is [Preparation.OTHER], for example "sprouted" or "pressure-cooked". */
    val otherLabel: String? = null,
    val per100g: NutrientProfile,
    val densityGPerMl: Double? = null,
    val servingUnits: List<ServingUnit> = emptyList(),
) {
    val conversionContext: ConversionContext get() = ConversionContext(densityGPerMl, servingUnits)
}

/**
 * A food in the library. Immutable: edits produce a new instance. Food log entries copy the
 * values they use, so editing a food never changes history.
 *
 * Favourite status is not stored here. It lives in the separate [Favourite] list, as DATA_SCHEMA
 * requires, and is never derived from frequency.
 */
@Serializable
data class Food(
    val id: String,
    val name: String,
    val alternativeNames: List<String> = emptyList(),
    val category: FoodCategory,
    val brand: String? = null,
    val source: FoodSource,
    /** Free text describing the source, for example the AI provider id or a label reference. */
    val sourceDetail: String? = null,
    val states: List<FoodState>,
    val archived: Boolean = false,
    @Serializable(with = InstantIsoSerializer::class) val createdAt: Instant,
    @Serializable(with = InstantIsoSerializer::class) val updatedAt: Instant,
)

/** Explicit favourite marker. Independent of consumption history. */
@Serializable
data class Favourite(
    val foodId: String,
    @Serializable(with = InstantIsoSerializer::class) val addedAt: Instant,
)

/**
 * Chooses the state to log against. A food with several states needs an explicit choice, so
 * the result is never silently defaulted. A food with exactly one state is unambiguous.
 */
fun Food.resolveState(preparation: Preparation?, otherLabel: String? = null): CalcResult<FoodState> {
    if (preparation == null) {
        return if (states.size == 1) {
            CalcResult.Success(states.single())
        } else {
            fail(IssueCode.MISSING_REQUIRED_DATA, "preparation", "choose a preparation state for this food")
        }
    }
    val label = otherLabel?.trim()?.takeIf { it.isNotEmpty() }
    val match = states.firstOrNull {
        it.preparation == preparation && (preparation != Preparation.OTHER || it.otherLabel?.trim() == label)
    }
    return match?.let { CalcResult.Success(it) }
        ?: fail(IssueCode.MISSING_REQUIRED_DATA, "preparation", "this food has no ${preparation.name} state recorded")
}

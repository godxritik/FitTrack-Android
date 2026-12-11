package com.fittrack.app.domain.model.log

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.Checks
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.flatMap
import com.fittrack.app.domain.common.map
import com.fittrack.app.domain.model.food.FoodState
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientProfile
import com.fittrack.app.domain.nutrition.NutritionCalculator
import com.fittrack.app.domain.serialization.InstantIsoSerializer
import com.fittrack.app.domain.serialization.LocalDateIsoSerializer
import com.fittrack.app.domain.units.ConversionSnapshot
import com.fittrack.app.domain.units.MeasurementUnit
import com.fittrack.app.domain.units.UnitConverter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlinx.serialization.Serializable

enum class Meal { BREAKFAST, LUNCH, DINNER, SNACK }

/**
 * One food consumption. Everything needed to explain or recompute the entry is stored: the
 * user's quantity and unit, the resolved grams, the per-100 g values used, the conversion, and
 * the calculated nutrients. Later edits to the food library do not change it.
 */
@Serializable
data class FoodLogEntry(
    val id: String,
    @Serializable(with = LocalDateIsoSerializer::class) val date: LocalDate,
    @Serializable(with = InstantIsoSerializer::class) val loggedAt: Instant,
    /** IANA zone id at the time of logging, for example `Asia/Kolkata`. */
    val zoneId: String,
    val foodId: String? = null,
    val foodName: String,
    val preparation: Preparation,
    val preparationLabel: String? = null,
    val quantity: Double,
    val unit: MeasurementUnit,
    val unitLabel: String? = null,
    val resolvedGrams: Double,
    val per100g: NutrientProfile,
    val conversion: ConversionSnapshot,
    val nutrients: NutrientProfile,
    val meal: Meal,
    val notes: String? = null,
)

/**
 * Input for creating an entry. There are deliberately no defaults for [quantity], [unit] or
 * [unitLabel]: the caller must state them, so they can never be assumed.
 */
data class FoodLogRequest(
    val id: String,
    val date: LocalDate,
    val loggedAt: Instant,
    val zoneId: ZoneId,
    val meal: Meal,
    val foodId: String?,
    val foodName: String,
    val state: FoodState,
    val quantity: Double,
    val unit: MeasurementUnit,
    val unitLabel: String?,
    val notes: String? = null,
)

object FoodLogFactory {

    fun create(request: FoodLogRequest): CalcResult<FoodLogEntry> {
        Checks.nonBlank("id", request.id)?.let { return CalcResult.Failure(listOf(it)) }
        Checks.nonBlank("foodName", request.foodName)?.let { return CalcResult.Failure(listOf(it)) }
        return NutritionCalculator.validate(request.state.per100g).flatMap { profile ->
            UnitConverter.resolve(request.quantity, request.unit, request.unitLabel, request.state.conversionContext)
                .map { mass ->
                    FoodLogEntry(
                        id = request.id,
                        date = request.date,
                        loggedAt = request.loggedAt,
                        zoneId = request.zoneId.id,
                        foodId = request.foodId,
                        foodName = request.foodName.trim(),
                        preparation = request.state.preparation,
                        preparationLabel = request.state.otherLabel,
                        quantity = mass.quantity,
                        unit = mass.unit,
                        unitLabel = mass.unitLabel,
                        resolvedGrams = mass.grams,
                        per100g = profile,
                        conversion = mass.conversion,
                        nutrients = NutritionCalculator.scale(profile, mass.grams),
                        meal = request.meal,
                        notes = request.notes?.trim()?.takeIf { it.isNotEmpty() },
                    )
                }
        }
    }
}

/** Recomputes nutrients from the stored snapshot to detect tampered or corrupted stored values. */
object FoodLogIntegrity {
    private const val RELATIVE_TOLERANCE = 1e-9

    fun verify(entry: FoodLogEntry): List<DomainIssue> {
        val expected = NutritionCalculator.scale(entry.per100g, entry.resolvedGrams)
        val issues = mutableListOf<DomainIssue>()
        for (id in NutrientId.entries) {
            val recalculated = expected.knownAmount(id)
            val stored = entry.nutrients.knownAmount(id)
            val matches = when {
                recalculated == null && stored == null -> true
                recalculated == null || stored == null -> false
                else -> abs(recalculated - stored) <= RELATIVE_TOLERANCE * max(1.0, abs(recalculated))
            }
            if (!matches) {
                issues += DomainIssue(IssueCode.SUSPICIOUS_DATA, id.wireKey, "stored ${id.wireKey} does not match its snapshot")
            }
        }
        return issues
    }
}

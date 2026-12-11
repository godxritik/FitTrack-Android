package com.fittrack.app.domain.nutrition

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.common.IssueCode
import kotlin.math.abs
import kotlin.math.max

/**
 * Thresholds for suspicious-but-possible nutrition data. These are configurable starting points,
 * not authoritative limits. Breaches are warnings; the source value is never changed.
 */
data class NutritionSanityPolicy(
    /** Allowed relative gap between reported kcal and 4·P + 4·C + 9·F (DATA_SCHEMA: ±15 %). */
    val atwaterTolerance: Double = 0.15,
    /** Pure fat is 900 kcal/100 g; anything above is suspicious. */
    val maxEnergyKcalPer100g: Double = 900.0,
    /** Protein + carbohydrate + fat per 100 g should not exceed roughly 100 g. */
    val maxMacroGramsPer100g: Double = 105.0,
)

/**
 * Deterministic nutrient arithmetic. All intermediate values stay unrounded; rounding happens
 * only where values are displayed.
 */
object NutritionCalculator {

    /** `nutrient per 100 g × grams / 100` for every known nutrient. Unknown stays unknown. */
    fun scale(per100g: NutrientProfile, grams: Double): NutrientProfile {
        require(grams.isFinite() && grams >= 0.0) { "grams must be finite and non-negative" }
        return NutrientProfile(per100g.known.mapValues { (_, amount) -> amount * grams / 100.0 })
    }

    /**
     * Rejects non-finite and negative amounts. Inconsistent but possible data (energy versus
     * macros, sugar above carbohydrate, macro sum above the limit) returns warnings.
     */
    fun validate(
        profile: NutrientProfile,
        policy: NutritionSanityPolicy = NutritionSanityPolicy(),
    ): CalcResult<NutrientProfile> {
        val errors = mutableListOf<DomainIssue>()
        for ((id, amount) in profile.known) {
            when {
                !amount.isFinite() -> errors += DomainIssue(IssueCode.INVALID_INPUT, id.wireKey, "${id.wireKey} must be a finite number")
                amount < 0.0 -> errors += DomainIssue(IssueCode.INVALID_INPUT, id.wireKey, "${id.wireKey} must not be negative")
            }
        }
        if (errors.isNotEmpty()) return CalcResult.Failure(errors)
        return CalcResult.Success(profile, sanityWarnings(profile, policy))
    }

    private fun sanityWarnings(p: NutrientProfile, policy: NutritionSanityPolicy): List<DomainIssue> {
        val warnings = mutableListOf<DomainIssue>()
        fun suspicious(field: String, message: String) {
            warnings += DomainIssue(IssueCode.SUSPICIOUS_DATA, field, message)
        }

        val kcal = p.knownAmount(NutrientId.ENERGY)
        val protein = p.knownAmount(NutrientId.PROTEIN)
        val carbs = p.knownAmount(NutrientId.CARBOHYDRATE)
        val fat = p.knownAmount(NutrientId.FAT)
        val sugars = p.knownAmount(NutrientId.SUGARS)
        val addedSugars = p.knownAmount(NutrientId.ADDED_SUGARS)
        val satFat = p.knownAmount(NutrientId.SATURATED_FAT)
        val transFat = p.knownAmount(NutrientId.TRANS_FAT)

        if (kcal != null && kcal > policy.maxEnergyKcalPer100g) {
            suspicious("kcal", "energy exceeds the configured sanity limit per 100 g")
        }
        val macroSum = listOfNotNull(protein, carbs, fat).sum()
        if (listOfNotNull(protein, carbs, fat).isNotEmpty() && macroSum > policy.maxMacroGramsPer100g) {
            suspicious("macros", "protein, carbohydrate and fat together exceed the configured limit per 100 g")
        }
        if (sugars != null && carbs != null && sugars > carbs) {
            suspicious("sugarG", "sugars are greater than carbohydrate, which contains them")
        }
        if (addedSugars != null && sugars != null && addedSugars > sugars) {
            suspicious("addedSugarG", "added sugars are greater than total sugars")
        }
        if (fat != null && ((satFat ?: 0.0) + (transFat ?: 0.0)) > fat) {
            suspicious("satFatG", "saturated plus trans fat are greater than total fat")
        }
        if (kcal != null && protein != null && carbs != null && fat != null) {
            val estimated = 4.0 * protein + 4.0 * carbs + 9.0 * fat
            val denominator = max(kcal, estimated)
            if (denominator > 0.0 && abs(kcal - estimated) / denominator > policy.atwaterTolerance) {
                suspicious("kcal", "reported energy differs from protein, carbohydrate and fat energy beyond tolerance")
            }
        }
        return warnings
    }
}

package com.fittrack.app.domain.nutrition

enum class NutrientUnit(val symbol: String) {
    KCAL("kcal"),
    GRAM("g"),
    MILLIGRAM("mg"),
}

/**
 * Supported nutrients. [wireKey] is the JSON key used in DATA_SCHEMA. Canonical unit: energy in
 * kcal, macronutrients and sugars in grams, minerals and cholesterol in milligrams.
 */
enum class NutrientId(val wireKey: String, val unit: NutrientUnit) {
    ENERGY("kcal", NutrientUnit.KCAL),
    PROTEIN("proteinG", NutrientUnit.GRAM),
    CARBOHYDRATE("carbsG", NutrientUnit.GRAM),
    FAT("fatG", NutrientUnit.GRAM),
    FIBRE("fiberG", NutrientUnit.GRAM),
    SUGARS("sugarG", NutrientUnit.GRAM),
    ADDED_SUGARS("addedSugarG", NutrientUnit.GRAM),
    SATURATED_FAT("satFatG", NutrientUnit.GRAM),
    TRANS_FAT("transFatG", NutrientUnit.GRAM),
    CHOLESTEROL("cholesterolMg", NutrientUnit.MILLIGRAM),
    SODIUM("sodiumMg", NutrientUnit.MILLIGRAM),
    POTASSIUM("potassiumMg", NutrientUnit.MILLIGRAM),
    CALCIUM("calciumMg", NutrientUnit.MILLIGRAM),
    IRON("ironMg", NutrientUnit.MILLIGRAM),
    MAGNESIUM("magnesiumMg", NutrientUnit.MILLIGRAM),
    ;

    companion object {
        private val byWireKey: Map<String, NutrientId> = entries.associateBy { it.wireKey }

        /** Unknown keys (for example from a newer app build) return null so they can be ignored. */
        fun fromWireKey(key: String): NutrientId? = byWireKey[key]
    }
}

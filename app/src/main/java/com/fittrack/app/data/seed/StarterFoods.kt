package com.fittrack.app.data.seed

import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.food.FoodCategory
import com.fittrack.app.domain.model.food.FoodLibrary
import com.fittrack.app.domain.model.food.FoodSource
import com.fittrack.app.domain.model.food.FoodState
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientProfile
import java.time.Instant

/**
 * Starter library. Every value is copied from a cited source record; nothing is estimated.
 * Source: USDA FoodData Central, SR Legacy (public domain), retrieved 2026-12-11 by public API.
 * Only foods whose values were retrieved and checked are included. Indian reference values
 * (for example IFCT 2017) are not yet included.
 */
object StarterFoods {
    private val epoch = Instant.EPOCH

    private val riceCooked = Food(
        id = "starter-rice-white-cooked",
        name = "White rice, cooked",
        alternativeNames = listOf("Chawal", "Steamed rice", "Plain rice"),
        category = FoodCategory.GRAIN,
        source = FoodSource.SEED,
        sourceDetail = "USDA FoodData Central SR Legacy fdcId 168878 'Rice, white, long-grain, regular, enriched, cooked'",
        states = listOf(
            FoodState(
                preparation = Preparation.COOKED,
                per100g = NutrientProfile.of(
                    NutrientId.ENERGY to 130.0,
                    NutrientId.PROTEIN to 2.69,
                    NutrientId.CARBOHYDRATE to 28.17,
                    NutrientId.FAT to 0.28,
                    NutrientId.SATURATED_FAT to 0.077,
                    NutrientId.FIBRE to 0.4,
                    NutrientId.SUGARS to 0.05,
                    NutrientId.CHOLESTEROL to 0.0,
                    NutrientId.SODIUM to 1.0,
                    NutrientId.POTASSIUM to 35.0,
                    NutrientId.CALCIUM to 10.0,
                    NutrientId.IRON to 1.2,
                    NutrientId.MAGNESIUM to 12.0,
                ),
            ),
        ),
        createdAt = epoch,
        updatedAt = epoch,
    )

    val library: FoodLibrary = FoodLibrary(listOf(riceCooked))
}

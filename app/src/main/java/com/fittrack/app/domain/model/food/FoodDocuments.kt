package com.fittrack.app.domain.model.food

import kotlinx.serialization.Serializable

/** Persisted document `foods.json` (DATA_SCHEMA §2). */
@Serializable
data class FoodLibrary(val foods: List<Food> = emptyList())

/** Persisted document `favourites.json`. Independent of consumption history. */
@Serializable
data class FavouriteList(val favourites: List<Favourite> = emptyList())

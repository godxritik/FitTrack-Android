package com.fittrack.app.domain.model.log

import kotlinx.serialization.Serializable

/** Persisted document `food_log/<date>.json`. The date is the file name. */
@Serializable
data class DayFoodLog(val entries: List<FoodLogEntry> = emptyList())

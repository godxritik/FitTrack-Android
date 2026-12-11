package com.fittrack.app.domain.repository

import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.food.FavouriteList
import com.fittrack.app.domain.model.food.FoodLibrary
import com.fittrack.app.domain.model.log.FoodLogEntry
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

interface FoodLibraryRepository {
    fun observe(): Flow<DocumentState<FoodLibrary>>

    /** Validates and stores a food (create or replace). Historical log entries are not touched. */
    suspend fun save(food: Food): DataResult<Food>

    suspend fun delete(id: String): DataResult<Unit>

    /** Stores [seed] only when `foods.json` does not exist yet. */
    suspend fun seedIfMissing(seed: FoodLibrary): DataResult<Boolean>
}

interface FavouritesRepository {
    fun observe(): Flow<DocumentState<FavouriteList>>

    suspend fun set(foodId: String, favourite: Boolean): DataResult<Unit>
}

/** A day's entries plus the ids whose stored values no longer match their snapshot (D-09). */
data class DayLogState(val entries: List<FoodLogEntry>, val flaggedIds: Set<String>)

interface FoodLogRepository {
    fun observeDay(date: LocalDate): Flow<DocumentState<DayLogState>>

    suspend fun add(entry: FoodLogEntry): DataResult<FoodLogEntry>

    /** Replaces the entry with the same id (on its own date file). */
    suspend fun replace(entry: FoodLogEntry): DataResult<FoodLogEntry>

    suspend fun delete(date: LocalDate, id: String): DataResult<Unit>

    /** Every readable entry across all days, for frequency ranking. Unreadable days are skipped, never rewritten. */
    suspend fun allEntries(): List<FoodLogEntry>
}

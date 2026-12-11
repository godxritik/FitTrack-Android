package com.fittrack.app.data.repository

import com.fittrack.app.data.storage.DayShardKind
import com.fittrack.app.data.storage.DocumentSpec
import com.fittrack.app.data.storage.ReadResult
import com.fittrack.app.data.storage.StorageEnvironment
import com.fittrack.app.data.storage.StorageException
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.model.food.Favourite
import com.fittrack.app.domain.model.food.FavouriteList
import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.food.FoodLibrary
import com.fittrack.app.domain.model.log.DayFoodLog
import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.log.FoodLogIntegrity
import com.fittrack.app.domain.repository.DataError
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DayLogState
import com.fittrack.app.domain.repository.DocumentKind
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.FavouritesRepository
import com.fittrack.app.domain.repository.FoodLibraryRepository
import com.fittrack.app.domain.repository.FoodLogRepository
import com.fittrack.app.domain.validation.FoodValidator
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** `foods.json` through the M1 store (atomic, locked, recoverable). */
class JsonFoodLibraryRepository(env: StorageEnvironment, notices: InMemoryStorageNotices) : FoodLibraryRepository {

    private val clock = env.clock
    private val store = env.store(env.paths.topLevel(FILE_NAME), DocumentSpec(FoodLibrary.serializer()))
    private val document = ObservedDocument(store, DocumentKind.FOOD_LIBRARY, notices, validate = { null }, missingValue = FoodLibrary())

    override fun observe(): Flow<DocumentState<FoodLibrary>> = document.observe()

    override suspend fun save(food: Food): DataResult<Food> {
        (FoodValidator.validate(food) as? CalcResult.Failure)?.let { return DataResult.Err(DataError(DataErrorKind.INVALID, it.issues)) }
        return try {
            var saved: Food? = null
            store.update(initial = { FoodLibrary() }) { lib ->
                val now = clock.instant()
                val existing = lib.foods.firstOrNull { it.id == food.id }
                val next = food.copy(createdAt = existing?.createdAt ?: now, updatedAt = now)
                saved = next
                lib.copy(foods = lib.foods.filterNot { it.id == food.id } + next)
            }
            DataResult.Ok(saved ?: food)
        } catch (e: StorageException) {
            DataResult.Err(e.toDataError())
        }
    }

    override suspend fun delete(id: String): DataResult<Unit> = try {
        store.update(initial = null) { lib ->
            if (lib.foods.none { it.id == id }) throw AbortUpdate(DataErrorKind.NOT_FOUND)
            lib.copy(foods = lib.foods.filterNot { it.id == id })
        }
        DataResult.Ok(Unit)
    } catch (e: AbortUpdate) {
        DataResult.Err(e.error)
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    override suspend fun seedIfMissing(seed: FoodLibrary): DataResult<Boolean> = try {
        DataResult.Ok(store.readOrInitialize { seed }.initialized)
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    companion object {
        const val FILE_NAME = "foods.json"
    }
}

/** `favourites.json`. Favourites never depend on frequency. */
class JsonFavouritesRepository(env: StorageEnvironment, notices: InMemoryStorageNotices) : FavouritesRepository {

    private val clock = env.clock
    private val store = env.store(env.paths.topLevel(FILE_NAME), DocumentSpec(FavouriteList.serializer()))
    private val document = ObservedDocument(store, DocumentKind.FAVOURITES, notices, validate = { null }, missingValue = FavouriteList())

    override fun observe(): Flow<DocumentState<FavouriteList>> = document.observe()

    override suspend fun set(foodId: String, favourite: Boolean): DataResult<Unit> = try {
        store.update(initial = { FavouriteList() }) { list ->
            val without = list.favourites.filterNot { it.foodId == foodId }
            list.copy(favourites = if (favourite) without + Favourite(foodId, clock.instant()) else without)
        }
        DataResult.Ok(Unit)
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    companion object {
        const val FILE_NAME = "favourites.json"
    }
}

/**
 * Food logs, one file per local date (`food_log/yyyy-MM-dd.json`). Loading verifies every entry
 * against its snapshot (D-09): mismatches are flagged for the user and never corrected silently.
 */
class JsonFoodLogRepository(private val env: StorageEnvironment, private val notices: InMemoryStorageNotices) : FoodLogRepository {

    private val spec = DocumentSpec(DayFoodLog.serializer())

    private fun storeFor(date: LocalDate) = env.store(env.paths.dayShard(DayShardKind.FOOD_LOG, date), spec)

    override fun observeDay(date: LocalDate): Flow<DocumentState<DayLogState>> {
        val document = ObservedDocument(storeFor(date), DocumentKind.FOOD_LOG, notices, validate = { null }, missingValue = DayFoodLog())
        return document.observe().map { state ->
            when (state) {
                DocumentState.Loading -> DocumentState.Loading
                DocumentState.Missing -> DocumentState.Missing
                is DocumentState.Failed -> DocumentState.Failed(state.error)
                is DocumentState.Available -> DocumentState.Available(
                    DayLogState(
                        entries = state.value.entries,
                        flaggedIds = state.value.entries.filter { FoodLogIntegrity.verify(it).isNotEmpty() }.map { it.id }.toSet(),
                    ),
                )
            }
        }
    }

    override suspend fun add(entry: FoodLogEntry): DataResult<FoodLogEntry> = try {
        storeFor(entry.date).update(initial = { DayFoodLog() }) { log ->
            if (log.entries.any { it.id == entry.id }) throw AbortUpdate(DataErrorKind.CONFLICT)
            log.copy(entries = log.entries + entry)
        }
        DataResult.Ok(entry)
    } catch (e: AbortUpdate) {
        DataResult.Err(e.error)
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    override suspend fun replace(entry: FoodLogEntry): DataResult<FoodLogEntry> = try {
        storeFor(entry.date).update(initial = null) { log ->
            if (log.entries.none { it.id == entry.id }) throw AbortUpdate(DataErrorKind.NOT_FOUND)
            log.copy(entries = log.entries.map { if (it.id == entry.id) entry else it })
        }
        DataResult.Ok(entry)
    } catch (e: AbortUpdate) {
        DataResult.Err(e.error)
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    override suspend fun delete(date: LocalDate, id: String): DataResult<Unit> = try {
        storeFor(date).update(initial = null) { log ->
            if (log.entries.none { it.id == id }) throw AbortUpdate(DataErrorKind.NOT_FOUND)
            log.copy(entries = log.entries.filterNot { it.id == id })
        }
        DataResult.Ok(Unit)
    } catch (e: AbortUpdate) {
        DataResult.Err(e.error)
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    override suspend fun allEntries(): List<FoodLogEntry> {
        val dir = File(env.paths.root, DayShardKind.FOOD_LOG.directoryName)
        val files = dir.listFiles { f -> DAY_FILE.matches(f.name) }.orEmpty()
        return files.flatMap { file ->
            val date = LocalDate.parse(file.name.removeSuffix(".json"))
            try {
                (storeFor(date).read() as? ReadResult.Loaded)?.value?.entries.orEmpty()
            } catch (_: StorageException) {
                emptyList() // a damaged day is skipped here and stays on disk for the day view to report
            }
        }
    }

    private companion object {
        val DAY_FILE = Regex("^\\d{4}-\\d{2}-\\d{2}\\.json$")
    }
}

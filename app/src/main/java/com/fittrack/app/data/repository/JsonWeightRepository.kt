package com.fittrack.app.data.repository

import com.fittrack.app.data.storage.DocumentSpec
import com.fittrack.app.data.storage.StorageEnvironment
import com.fittrack.app.data.storage.StorageException
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.model.progress.WeightLog
import com.fittrack.app.domain.repository.DataError
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentKind
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.WeightRepository
import com.fittrack.app.domain.validation.WeightValidator
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/**
 * `weight_log.json` (all measurements in one small document). Every change is an atomic
 * read-modify-write under the file lock, so concurrent edits cannot lose entries.
 */
class JsonWeightRepository(
    env: StorageEnvironment,
    notices: InMemoryStorageNotices,
) : WeightRepository {

    private val clock = env.clock
    private val store = env.store(env.paths.topLevel(FILE_NAME), DocumentSpec(WeightLog.serializer()))
    private val document = ObservedDocument(store, DocumentKind.WEIGHT_HISTORY, notices, ::invalidLog)

    override fun observe(): Flow<DocumentState<WeightLog>> = document.observe()

    override suspend fun get(): DocumentState<WeightLog> = document.load()

    override suspend fun add(entry: WeightEntry): DataResult<WeightEntry> {
        invalidEntry(entry)?.let { return DataResult.Err(it) }
        return mutate(initial = { WeightLog() }) { log ->
            if (log.entries.any { it.id == entry.id || it.date == entry.date }) throw AbortUpdate(DataErrorKind.CONFLICT)
            log.copy(entries = log.entries + entry) to entry
        }
    }

    override suspend fun edit(entry: WeightEntry): DataResult<WeightEntry> {
        invalidEntry(entry)?.let { return DataResult.Err(it) }
        return mutate(initial = null) { log ->
            val existing = log.entries.firstOrNull { it.id == entry.id } ?: throw AbortUpdate(DataErrorKind.NOT_FOUND)
            if (log.entries.any { it.id != entry.id && it.date == entry.date }) throw AbortUpdate(DataErrorKind.CONFLICT)
            val updated = entry.copy(createdAt = existing.createdAt, updatedAt = clock.instant())
            log.copy(entries = log.entries.map { if (it.id == entry.id) updated else it }) to updated
        }
    }

    override suspend fun delete(id: String): DataResult<Unit> =
        mutate(initial = null) { log ->
            if (log.entries.none { it.id == id }) throw AbortUpdate(DataErrorKind.NOT_FOUND)
            if (log.entries.size == 1) throw AbortUpdate(DataErrorKind.CONFLICT)
            log.copy(entries = log.entries.filterNot { it.id == id }) to Unit
        }

    override suspend fun initializeIfMissing(initial: WeightEntry): DataResult<Boolean> {
        invalidEntry(initial)?.let { return DataResult.Err(it) }
        return try {
            DataResult.Ok(store.readOrInitialize { WeightLog(listOf(initial)) }.initialized)
        } catch (e: StorageException) {
            DataResult.Err(e.toDataError())
        }
    }

    override fun retry() = document.retry()

    /** Runs a validated read-modify-write. [change] returns the new log and the value to report. */
    private suspend fun <R> mutate(initial: (() -> WeightLog)?, change: (WeightLog) -> Pair<WeightLog, R>): DataResult<R> {
        var outcome: R? = null
        return try {
            store.update(initial) { log ->
                val (next, value) = change(log)
                invalidLog(next)?.let { throw AbortUpdate(it) }
                outcome = value
                next
            }
            @Suppress("UNCHECKED_CAST")
            DataResult.Ok(outcome as R)
        } catch (e: AbortUpdate) {
            DataResult.Err(e.error)
        } catch (e: StorageException) {
            DataResult.Err(if (e is StorageException.FileNotFound) DataError(DataErrorKind.NOT_FOUND) else e.toDataError())
        }
    }

    private fun invalidEntry(entry: WeightEntry): DataError? =
        (WeightValidator.validate(entry, LocalDate.now(clock)) as? CalcResult.Failure)?.let { DataError(DataErrorKind.INVALID, it.issues) }

    private fun invalidLog(log: WeightLog): DataError? =
        (WeightValidator.validateSeries(log.entries) as? CalcResult.Failure)?.let { DataError(DataErrorKind.INVALID, it.issues) }

    companion object {
        const val FILE_NAME = "weight_log.json"
    }
}

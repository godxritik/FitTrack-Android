package com.fittrack.app.data.repository

import com.fittrack.app.data.storage.DayShardKind
import com.fittrack.app.data.storage.DocumentSpec
import com.fittrack.app.data.storage.ReadResult
import com.fittrack.app.data.storage.StorageEnvironment
import com.fittrack.app.data.storage.StorageException
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.model.workout.DayWorkoutLog
import com.fittrack.app.domain.model.workout.Exercise
import com.fittrack.app.domain.model.workout.ExerciseLibrary
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.repository.DataError
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentKind
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.ExerciseLibraryRepository
import com.fittrack.app.domain.repository.WorkoutRepository
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** `exercises.json` through the M1 store (atomic, locked, recoverable). */
class JsonExerciseLibraryRepository(env: StorageEnvironment, notices: InMemoryStorageNotices) : ExerciseLibraryRepository {

    private val store = env.store(env.paths.topLevel(FILE_NAME), DocumentSpec(ExerciseLibrary.serializer()))
    private val document = ObservedDocument(store, DocumentKind.EXERCISE_LIBRARY, notices, validate = { null }, missingValue = ExerciseLibrary())

    override fun observe(): Flow<DocumentState<ExerciseLibrary>> = document.observe()

    override suspend fun save(exercise: Exercise): DataResult<Exercise> {
        if (exercise.name.isBlank()) {
            return DataResult.Err(DataError(DataErrorKind.INVALID, listOf(DomainIssue(IssueCode.MISSING_REQUIRED_DATA, "name", "name is required"))))
        }
        return try {
            store.update(initial = { ExerciseLibrary() }) { lib ->
                lib.copy(exercises = lib.exercises.filterNot { it.id == exercise.id } + exercise)
            }
            DataResult.Ok(exercise)
        } catch (e: StorageException) {
            DataResult.Err(e.toDataError())
        }
    }

    override suspend fun delete(id: String): DataResult<Unit> = try {
        store.update(initial = null) { lib ->
            if (lib.exercises.none { it.id == id }) throw AbortUpdate(DataErrorKind.NOT_FOUND)
            lib.copy(exercises = lib.exercises.filterNot { it.id == id })
        }
        DataResult.Ok(Unit)
    } catch (e: AbortUpdate) {
        DataResult.Err(e.error)
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    override suspend fun seedIfMissing(seed: ExerciseLibrary): DataResult<Boolean> = try {
        DataResult.Ok(store.readOrInitialize { seed }.initialized)
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    companion object {
        const val FILE_NAME = "exercises.json"
    }
}

/** Workout blocks, one file per local date (`workout_log/yyyy-MM-dd.json`). Session = date. */
class JsonWorkoutRepository(private val env: StorageEnvironment, private val notices: InMemoryStorageNotices) : WorkoutRepository {

    private val spec = DocumentSpec(DayWorkoutLog.serializer())

    private fun storeFor(date: LocalDate) = env.store(env.paths.dayShard(DayShardKind.WORKOUT_LOG, date), spec)

    override fun observeDay(date: LocalDate): Flow<DocumentState<DayWorkoutLog>> =
        ObservedDocument(storeFor(date), DocumentKind.WORKOUT_LOG, notices, validate = { null }, missingValue = DayWorkoutLog()).observe()

    override suspend fun add(entry: WorkoutEntry): DataResult<WorkoutEntry> = try {
        storeFor(entry.date).update(initial = { DayWorkoutLog() }) { log ->
            if (log.entries.any { it.id == entry.id }) throw AbortUpdate(DataErrorKind.CONFLICT)
            log.copy(entries = log.entries + entry)
        }
        DataResult.Ok(entry)
    } catch (e: AbortUpdate) {
        DataResult.Err(e.error)
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    override suspend fun replace(entry: WorkoutEntry): DataResult<WorkoutEntry> = try {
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

    override suspend fun allEntries(): List<WorkoutEntry> {
        val dir = File(env.paths.root, DayShardKind.WORKOUT_LOG.directoryName)
        val files = dir.listFiles { f -> DAY_FILE.matches(f.name) }.orEmpty()
        return files.flatMap { file ->
            val date = LocalDate.parse(file.name.removeSuffix(".json"))
            try {
                (storeFor(date).read() as? ReadResult.Loaded)?.value?.entries.orEmpty()
            } catch (_: StorageException) {
                emptyList() // a damaged day stays on disk and is reported by the day view
            }
        }
    }

    private companion object {
        val DAY_FILE = Regex("""^\d{4}-\d{2}-\d{2}\.json$""")
    }
}

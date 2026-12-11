package com.fittrack.app.domain.repository

import com.fittrack.app.domain.model.workout.DayWorkoutLog
import com.fittrack.app.domain.model.workout.Exercise
import com.fittrack.app.domain.model.workout.ExerciseLibrary
import com.fittrack.app.domain.model.workout.WorkoutEntry
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** `exercises.json`: the reusable exercise library (starter plus custom). */
interface ExerciseLibraryRepository {
    fun observe(): Flow<DocumentState<ExerciseLibrary>>
    suspend fun save(exercise: Exercise): DataResult<Exercise>
    suspend fun delete(id: String): DataResult<Unit>
    suspend fun seedIfMissing(seed: ExerciseLibrary): DataResult<Boolean>
}

/** `workout_log/{date}.json`: exercise blocks by local date. Entries keep their own snapshots. */
interface WorkoutRepository {
    fun observeDay(date: LocalDate): Flow<DocumentState<DayWorkoutLog>>
    suspend fun add(entry: WorkoutEntry): DataResult<WorkoutEntry>
    suspend fun replace(entry: WorkoutEntry): DataResult<WorkoutEntry>
    suspend fun delete(date: LocalDate, id: String): DataResult<Unit>
    suspend fun allEntries(): List<WorkoutEntry>
}

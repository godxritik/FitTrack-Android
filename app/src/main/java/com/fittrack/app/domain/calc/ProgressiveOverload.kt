package com.fittrack.app.domain.calc

import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.ExerciseRef
import com.fittrack.app.domain.model.workout.WorkoutEntry
import java.time.LocalDate

/**
 * Estimated one-repetition maximum (Epley): w × (1 + reps / 30). It is an estimate, not a test result,
 * and is only meaningful for a few repetitions, so it applies to 1–10 reps.
 */
object EstimatedOneRepMax {
    const val MAX_REPS = 10

    fun epley(weightKg: Double, reps: Int): Double? =
        if (weightKg > 0.0 && reps in 1..MAX_REPS) weightKg * (1.0 + reps / 30.0) else null
}

/** Personal records for one exercise. Null means no value exists for that record. */
data class PersonalRecords(
    val maxLoadKg: Double?,
    /** Estimated 1RM, from weighted exercises only. */
    val bestE1rmKg: Double?,
    /** Highest single-session volume (Σ reps × weight), weighted exercises only. */
    val bestVolumeKg: Double?,
    val sessions: Int,
)

/** Current session against the previous one. Deltas are current minus previous; null when not comparable. */
data class PerformanceComparison(
    val maxLoadDeltaKg: Double?,
    val volumeDeltaKg: Double?,
    val repsDelta: Int?,
)

/**
 * Progressive-overload figures. Nothing here changes a target or suggests a weight: it only reports
 * what was recorded.
 */
object ProgressiveOverload {

    /** Best estimated 1RM in one session, weighted exercises only. */
    fun sessionE1rm(entry: WorkoutEntry): Double? {
        if (entry.exercise.category != ExerciseCategory.WEIGHTED) return null
        return entry.sets.mapNotNull { set ->
            val kg = set.weightKg()
            val reps = set.reps
            if (kg != null && reps != null) EstimatedOneRepMax.epley(kg, reps) else null
        }.maxOrNull()
    }

    /** Records across sessions of the same exercise, strictly before [before] when given. */
    fun personalRecords(history: List<WorkoutEntry>, exercise: ExerciseRef, before: LocalDate? = null): PersonalRecords {
        val sessions = history.filter {
            ExercisePerformanceCalculator.sameExercise(it.exercise, exercise) && (before == null || it.date.isBefore(before))
        }
        val summaries = sessions.map { ExercisePerformanceCalculator.summarize(it) }
        return PersonalRecords(
            maxLoadKg = summaries.mapNotNull { it.maxLoadKg }.maxOrNull(),
            bestE1rmKg = sessions.mapNotNull { sessionE1rm(it) }.maxOrNull(),
            bestVolumeKg = summaries.mapNotNull { it.volumeKg }.maxOrNull(),
            sessions = sessions.size,
        )
    }

    /** Compares the current session with the previous one. Missing values stay null, never zero. */
    fun compare(current: WorkoutEntry, previous: WorkoutEntry?): PerformanceComparison {
        if (previous == null) return PerformanceComparison(null, null, null)
        val now = ExercisePerformanceCalculator.summarize(current)
        val before = ExercisePerformanceCalculator.summarize(previous)
        return PerformanceComparison(
            maxLoadDeltaKg = if (now.maxLoadKg != null && before.maxLoadKg != null) now.maxLoadKg - before.maxLoadKg else null,
            volumeDeltaKg = if (now.volumeKg != null && before.volumeKg != null) now.volumeKg - before.volumeKg else null,
            repsDelta = now.totalReps - before.totalReps,
        )
    }
}

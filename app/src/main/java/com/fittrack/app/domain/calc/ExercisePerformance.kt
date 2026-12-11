package com.fittrack.app.domain.calc

import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.ExerciseRef
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.model.workout.WorkoutSet
import java.time.LocalDate

/**
 * Per-session summary of one exercise. Individual sets remain in the entry; this summary does
 * not replace them.
 *
 * Load semantics:
 * - WEIGHTED: [maxLoadKg] is the heaviest external load; [volumeKg] = Σ reps × weight.
 * - BODYWEIGHT: [maxLoadKg] is the heaviest added load (null if none); volume is not computed.
 * - ASSISTED: no load ranking or volume, because assistance lowers the load.
 * - CARDIO: no load and no volume.
 */
data class ExercisePerformance(
    val exerciseName: String,
    val category: ExerciseCategory,
    val sessionDate: LocalDate,
    val totalSets: Int,
    val totalReps: Int,
    val maxLoadKg: Double?,
    val bestSet: WorkoutSet?,
    val volumeKg: Double?,
)

object ExercisePerformanceCalculator {

    fun summarize(entry: WorkoutEntry): ExercisePerformance {
        val category = entry.exercise.category
        val loadApplicable = category == ExerciseCategory.WEIGHTED || category == ExerciseCategory.BODYWEIGHT
        val loaded = entry.sets.mapNotNull { set -> set.weightKg()?.let { set to it } }
        // Best set: heaviest load, then most reps, then lowest set index. Ties are deterministic.
        val best = if (loadApplicable) {
            loaded.filter { it.second > 0.0 }
                .sortedWith(
                    compareByDescending<Pair<WorkoutSet, Double>> { it.second }
                        .thenByDescending { it.first.reps ?: 0 }
                        .thenBy { it.first.index },
                )
                .firstOrNull()
        } else {
            null
        }
        val volume = if (category == ExerciseCategory.WEIGHTED) {
            entry.sets.sumOf { set -> (set.reps ?: 0) * (set.weightKg() ?: 0.0) }
        } else {
            null
        }
        return ExercisePerformance(
            exerciseName = entry.exercise.name,
            category = category,
            sessionDate = entry.date,
            totalSets = entry.sets.size,
            totalReps = entry.sets.sumOf { it.reps ?: 0 },
            maxLoadKg = best?.second,
            bestSet = best?.first,
            volumeKg = volume,
        )
    }

    /**
     * Most recent earlier session of the same exercise, strictly before [before]. Same-day entries
     * are excluded so "previous" never means "this session". Exercises match by library id when
     * both have one; otherwise by exact trimmed name.
     */
    fun previousSession(entries: List<WorkoutEntry>, exercise: ExerciseRef, before: LocalDate): WorkoutEntry? =
        entries
            .filter { it.date.isBefore(before) && sameExercise(it.exercise, exercise) }
            .maxWithOrNull(compareBy<WorkoutEntry>({ it.date }, { it.loggedAt }, { it.id }))

    internal fun sameExercise(a: ExerciseRef, b: ExerciseRef): Boolean {
        val aId = a.exerciseId
        val bId = b.exerciseId
        return if (aId != null && bId != null) aId == bId else a.name.trim() == b.name.trim()
    }
}

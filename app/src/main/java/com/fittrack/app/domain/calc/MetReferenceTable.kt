package com.fittrack.app.domain.calc

import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.Intensity

/**
 * Whether a MET value already includes rest periods. Duration estimates must match this basis.
 */
enum class MetBasis { SESSION_INCLUDING_REST, ACTIVE_TIME_ONLY }

data class MetReferenceEntry(
    val category: ExerciseCategory,
    val intensity: Intensity,
    val met: Double,
    val basis: MetBasis,
)

/**
 * Versioned MET reference table keyed by category and intensity only. There are no exercise-specific
 * values because none are verified yet. Every value is a planning default.
 *
 * Status (DECISIONS D-12): these numbers are NOT yet checked against the Compendium of Physical
 * Activities. Verify each value, record its source code and year, and bump [version] before release.
 */
class MetReferenceTable(
    val version: String,
    val entries: List<MetReferenceEntry>,
) {
    fun lookup(category: ExerciseCategory, intensity: Intensity): MetReferenceEntry? =
        entries.firstOrNull { it.category == category && it.intensity == intensity }

    companion object {
        val V1 = MetReferenceTable(
            version = "planning-v1",
            entries = listOf(
                MetReferenceEntry(ExerciseCategory.WEIGHTED, Intensity.LIGHT, 3.0, MetBasis.SESSION_INCLUDING_REST),
                MetReferenceEntry(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 3.5, MetBasis.SESSION_INCLUDING_REST),
                MetReferenceEntry(ExerciseCategory.WEIGHTED, Intensity.VIGOROUS, 6.0, MetBasis.SESSION_INCLUDING_REST),
                MetReferenceEntry(ExerciseCategory.BODYWEIGHT, Intensity.LIGHT, 3.0, MetBasis.SESSION_INCLUDING_REST),
                MetReferenceEntry(ExerciseCategory.BODYWEIGHT, Intensity.MODERATE, 3.8, MetBasis.SESSION_INCLUDING_REST),
                MetReferenceEntry(ExerciseCategory.BODYWEIGHT, Intensity.VIGOROUS, 8.0, MetBasis.SESSION_INCLUDING_REST),
                MetReferenceEntry(ExerciseCategory.ASSISTED, Intensity.LIGHT, 3.0, MetBasis.SESSION_INCLUDING_REST),
                MetReferenceEntry(ExerciseCategory.ASSISTED, Intensity.MODERATE, 3.5, MetBasis.SESSION_INCLUDING_REST),
                MetReferenceEntry(ExerciseCategory.ASSISTED, Intensity.VIGOROUS, 6.0, MetBasis.SESSION_INCLUDING_REST),
                MetReferenceEntry(ExerciseCategory.CARDIO, Intensity.LIGHT, 3.5, MetBasis.ACTIVE_TIME_ONLY),
                MetReferenceEntry(ExerciseCategory.CARDIO, Intensity.MODERATE, 5.0, MetBasis.ACTIVE_TIME_ONLY),
                MetReferenceEntry(ExerciseCategory.CARDIO, Intensity.VIGOROUS, 8.0, MetBasis.ACTIVE_TIME_ONLY),
            ),
        )
    }
}

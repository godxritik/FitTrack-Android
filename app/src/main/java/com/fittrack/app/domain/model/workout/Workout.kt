package com.fittrack.app.domain.model.workout

import com.fittrack.app.domain.serialization.InstantIsoSerializer
import com.fittrack.app.domain.serialization.LocalDateIsoSerializer
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.Serializable

enum class BodyPart {
    CHEST, BACK, SHOULDERS, BICEPS, TRICEPS, FOREARMS, LEGS, GLUTES, ABS_CORE, FULL_BODY, CARDIO,
}

/**
 * How load relates to the exercise:
 * - WEIGHTED: external load (barbell, dumbbell, machine). Load is required and is used for volume.
 * - BODYWEIGHT: the user's body weight is the load. Optional added load is recorded separately.
 * - ASSISTED: machine assistance reduces the load. Volume is not computed.
 * - CARDIO: duration-based, no repetitions or load.
 */
enum class ExerciseCategory { WEIGHTED, BODYWEIGHT, ASSISTED, CARDIO }

enum class EquipmentType {
    BARBELL, DUMBBELL, MACHINE, CABLE, KETTLEBELL, BAND, BODYWEIGHT_ONLY, CARDIO_EQUIPMENT, OTHER, NONE,
}

enum class Intensity {
    LIGHT, MODERATE, VIGOROUS;

    companion object {
        /** Maps RPE 1–10 to intensity: 1–4 light, 5–7 moderate, 8–10 vigorous. Null outside 1–10. */
        fun fromRpe(rpe: Int): Intensity? = when (rpe) {
            in 1..4 -> LIGHT
            in 5..7 -> MODERATE
            in 8..10 -> VIGOROUS
            else -> null
        }
    }
}

enum class WeightUnit(val kgPerUnit: Double) {
    KG(1.0),
    LB(0.45359237),
    ;

    fun toKg(value: Double): Double = value * kgPerUnit
}

enum class DurationSource { MEASURED, ESTIMATED }

/** GROSS includes resting energy expenditure; NET subtracts 1 MET (resting) from the MET value. */
enum class CalorieMode { GROSS, NET }

/**
 * A published activity from the Compendium of Physical Activities (2024 web tables), with its code and
 * MET value. [assumesRestIncluded] records the mapping assumption: when true, the duration used with this
 * MET includes rest periods between sets (see DECISIONS C-03 for the mapping).
 */
@Serializable
data class CompendiumActivity(
    val code: String,
    val description: String,
    val met: Double,
    val assumesRestIncluded: Boolean,
)

/** Reusable exercise library item. Entries keep a snapshot of the fields they use. */
@Serializable
data class Exercise(
    val id: String,
    val name: String,
    val primaryBodyPart: BodyPart,
    val secondaryBodyParts: List<BodyPart> = emptyList(),
    val category: ExerciseCategory,
    val equipment: EquipmentType,
    /** Calorie reference. Null means no calorie estimate can be made for this exercise. */
    val compendium: CompendiumActivity? = null,
    val archived: Boolean = false,
)

/**
 * One set, kept exactly as entered. [weight] is in [weightUnit] (never silently converted when
 * stored); [weightKg] normalises it for calculations. Cardio blocks use the duration, distance,
 * speed and incline fields instead of reps and load.
 */
@Serializable
data class WorkoutSet(
    val index: Int,
    val reps: Int? = null,
    val weight: Double? = null,
    val weightUnit: WeightUnit? = null,
    val durationMin: Double? = null,
    val distanceKm: Double? = null,
    val speedKmh: Double? = null,
    val inclinePercent: Double? = null,
) {
    fun weightKg(): Double? {
        val value = weight ?: return null
        val unit = weightUnit ?: return null
        return unit.toKg(value)
    }
}

/** Snapshot of the exercise as it was when logged, including the calorie reference used. */
@Serializable
data class ExerciseRef(
    val exerciseId: String?,
    val name: String,
    val category: ExerciseCategory,
    val equipment: EquipmentType,
    val compendium: CompendiumActivity? = null,
)

/**
 * Stored calorie estimate with all of its inputs, so the figure can be re-explained later.
 * Every value here is an estimate and is labelled as one.
 */
@Serializable
data class CalorieEstimate(
    val metTableVersion: String,
    val activityCode: String? = null,
    val category: ExerciseCategory,
    val intensity: Intensity,
    val met: Double,
    val weightKg: Double,
    val durationHours: Double,
    val durationSource: DurationSource,
    val grossKcal: Double,
    val netKcal: Double,
    val mode: CalorieMode,
    /** The figure selected by [mode]: grossKcal or netKcal. */
    val kcal: Double,
    val formula: String,
    val assumptions: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
)

/**
 * One exercise block (DATA_SCHEMA `workout_log` item). Session-level duration is informational
 * and is never added to per-exercise durations, so overlapping time is not counted twice.
 */
@Serializable
data class WorkoutEntry(
    val id: String,
    @Serializable(with = LocalDateIsoSerializer::class) val date: LocalDate,
    @Serializable(with = InstantIsoSerializer::class) val loggedAt: Instant,
    val zoneId: String,
    val bodyPart: BodyPart,
    val exercise: ExerciseRef,
    val sets: List<WorkoutSet> = emptyList(),
    /** Measured duration of this exercise block in minutes. Null means not measured. */
    val measuredDurationMin: Double? = null,
    /** Measured duration of the whole session in minutes. Informational only. */
    val sessionDurationMin: Double? = null,
    val restSec: Int? = null,
    val intensity: Intensity? = null,
    val rpe: Int? = null,
    /** Null means no estimate was made (see the workout factory warnings). */
    val calories: CalorieEstimate? = null,
    val notes: String? = null,
)

/** `workout_log/{date}.json` payload: every exercise block for one local date. */
@Serializable
data class DayWorkoutLog(val entries: List<WorkoutEntry> = emptyList())

/** `exercises.json` payload. */
@Serializable
data class ExerciseLibrary(val exercises: List<Exercise> = emptyList())

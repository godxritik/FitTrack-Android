package com.fittrack.app.domain.model.profile

import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.serialization.InstantIsoSerializer
import com.fittrack.app.domain.serialization.LocalDateIsoSerializer
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.Serializable

/** Used only for BMR equations. [OTHER] has no validated automatic equation (see TargetCalculator). */
enum class Sex { MALE, FEMALE, OTHER }

enum class Goal { LOSE, MAINTAIN, GAIN }

/** Conventional activity multipliers for TDEE. They already include habitual exercise. */
enum class ActivityLevel(val multiplier: Double) {
    SEDENTARY(1.2),
    LIGHT(1.375),
    MODERATE(1.55),
    ACTIVE(1.725),
    VERY_ACTIVE(1.9),
}

enum class TargetMode { AUTO, MANUAL }

/**
 * Manual macro targets. A null field means "calculate automatically". Grams.
 */
@Serializable
data class MacroOverrides(
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val fibreG: Double? = null,
)

/**
 * The user's profile (DATA_SCHEMA `profile.json`). Only what the calculations need is required;
 * [name] is optional.
 *
 * Weight (M3 synchronisation policy, ARCHITECTURE §5.9): [weightKg] stores the weight recorded when
 * the profile was created. It is **not** updated afterwards. The effective current weight is the
 * latest entry in the weight history (`weight_log.json`); [weightKg] is used only when that
 * history has no entries (for example if creation was interrupted before the first measurement
 * was written). Use [withEffectiveWeight] before running weight-dependent calculations.
 */
@Serializable
data class Profile(
    val id: String,
    val name: String? = null,
    @Serializable(with = LocalDateIsoSerializer::class) val birthDate: LocalDate,
    val sex: Sex,
    val heightCm: Double,
    val weightKg: Double,
    val activityLevel: ActivityLevel,
    val goal: Goal,
    val goalWeightKg: Double? = null,
    val calorieMode: TargetMode = TargetMode.AUTO,
    val manualCalorieTarget: Double? = null,
    /**
     * Size of the goal adjustment in kcal (always positive): the deficit for LOSE, the surplus for
     * GAIN. Null means the policy default (TargetPolicy: 400 / 300). Ignored for MAINTAIN.
     */
    val goalAdjustmentKcal: Double? = null,
    val macroOverrides: MacroOverrides = MacroOverrides(),
    /**
     * Only meaningful with a MANUAL target: the user declares that their manual target excludes
     * exercise. Never assumed (default false). Automatic targets always include habitual exercise.
     */
    val manualTargetExcludesExercise: Boolean = false,
    /**
     * DECISIONS D-07 / C-02. Default false. The user's request to add workout calories back to the
     * remaining allowance. It takes effect only when [exerciseAddBackEffective] is true.
     */
    val remainingIncludesExercise: Boolean = false,
    /** DECISIONS D-08: NET by default, to avoid double counting with the activity multiplier. */
    val workoutCalorieMode: CalorieMode = CalorieMode.NET,
    @Serializable(with = InstantIsoSerializer::class) val createdAt: Instant,
    @Serializable(with = InstantIsoSerializer::class) val updatedAt: Instant,
) {
    /**
     * Whether workout calories may be added to the remaining allowance: the user enabled it, the
     * target is manual, and the user declared that the manual target excludes exercise.
     */
    val exerciseAddBackEffective: Boolean
        get() = remainingIncludesExercise && calorieMode == TargetMode.MANUAL && manualTargetExcludesExercise

    /** Copy whose [weightKg] is the given effective weight, for weight-dependent calculations. */
    fun withEffectiveWeight(effectiveWeightKg: Double): Profile = copy(weightKg = effectiveWeightKg)
}

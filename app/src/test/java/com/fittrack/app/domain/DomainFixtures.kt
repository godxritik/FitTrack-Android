package com.fittrack.app.domain


import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.food.FoodCategory
import com.fittrack.app.domain.model.food.FoodSource
import com.fittrack.app.domain.model.food.FoodState
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.model.profile.ActivityLevel
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.ExerciseRef
import com.fittrack.app.domain.model.workout.EquipmentType
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientProfile
import com.fittrack.app.domain.units.ServingUnit
import com.fittrack.app.domain.units.MeasurementUnit
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Shared, deterministic test data. The "today" date is fixed, so age and windows are stable. */
object DomainFixtures {
    val today: LocalDate = LocalDate.of(2026, 12, 11)
    val now: Instant = Instant.parse("2026-12-11T06:30:00Z")
    val clock: Clock = Clock.fixed(now, ZoneOffset.UTC)
    val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    private val created: Instant = Instant.parse("2026-01-01T00:00:00Z")

    /** Per-100 g profile used in the M2 brief: 200 kcal, 10 g protein, 25 g carbs, 7 g fat. */
    val brief200Kcal: NutrientProfile = NutrientProfile.of(
        NutrientId.ENERGY to 200.0,
        NutrientId.PROTEIN to 10.0,
        NutrientId.CARBOHYDRATE to 25.0,
        NutrientId.FAT to 7.0,
    )

    fun profile(
        sex: Sex = Sex.MALE,
        birthDate: LocalDate = LocalDate.of(1996, 12, 11),
        heightCm: Double = 178.0,
        weightKg: Double = 78.0,
        activity: ActivityLevel = ActivityLevel.MODERATE,
        goal: Goal = Goal.MAINTAIN,
        calorieMode: TargetMode = TargetMode.AUTO,
        manualCalorieTarget: Double? = null,
    ) = Profile(
        id = "profile-1",
        name = null,
        birthDate = birthDate,
        sex = sex,
        heightCm = heightCm,
        weightKg = weightKg,
        activityLevel = activity,
        goal = goal,
        calorieMode = calorieMode,
        manualCalorieTarget = manualCalorieTarget,
        createdAt = created,
        updatedAt = created,
    )

    fun food(
        id: String = "food-rice",
        name: String = "Basmati rice",
        states: List<FoodState>,
    ) = Food(
        id = id,
        name = name,
        category = FoodCategory.GRAIN,
        source = FoodSource.MANUAL,
        states = states,
        createdAt = created,
        updatedAt = created,
    )

    fun rawRice(): FoodState = FoodState(Preparation.RAW, per100g = brief200Kcal)

    fun cookedRice(): FoodState = FoodState(
        Preparation.COOKED,
        per100g = NutrientProfile.of(NutrientId.ENERGY to 130.0, NutrientId.PROTEIN to 2.7, NutrientId.CARBOHYDRATE to 28.0, NutrientId.FAT to 0.3),
    )

    /** Verified test serving: one piece = 50 g (test value only, not a shipped default). */
    fun egg(): FoodState = FoodState(
        Preparation.RAW,
        per100g = NutrientProfile.of(NutrientId.ENERGY to 143.0, NutrientId.PROTEIN to 12.6, NutrientId.FAT to 9.5),
        servingUnits = listOf(ServingUnit(MeasurementUnit.PIECE, gramsPerUnit = 50.0, verified = true)),
    )

    /** Weight measurement with a deterministic id derived from date and value unless given. */
    fun weight(date: LocalDate, kg: Double, id: String = "w-$date-$kg") =
        com.fittrack.app.domain.model.progress.WeightEntry(id, date, kg, now, now)

    fun exerciseRef(
        id: String? = "bench",
        name: String = "Bench press",
        category: ExerciseCategory = ExerciseCategory.WEIGHTED,
    ) = ExerciseRef(id, name, category, EquipmentType.BARBELL)
}

/** Test-only helper: fails with a clear message instead of using a force-unwrap operator. */
fun <T : Any> T?.required(): T = requireNotNull(this) { "expected a value" }

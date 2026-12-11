package com.fittrack.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.fittrack.app.R
import com.fittrack.app.domain.calc.AutoUnavailableReason
import com.fittrack.app.domain.model.profile.ActivityLevel
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.settings.ThemePreference
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.model.food.FoodCategory
import com.fittrack.app.domain.model.workout.BodyPart
import com.fittrack.app.domain.model.workout.EquipmentType
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.Intensity
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.units.MeasurementUnit
import com.fittrack.app.ui.food.MissingInput
import com.fittrack.app.domain.units.BodyMeasurements
import com.fittrack.app.domain.units.HeightUnit
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Localised labels for domain enums and values. The only place that turns them into text. */
object Labels {

    @Composable
    fun sex(value: Sex): String = stringResource(
        when (value) {
            Sex.MALE -> R.string.sex_male
            Sex.FEMALE -> R.string.sex_female
            Sex.OTHER -> R.string.sex_other
        },
    )

    @Composable
    fun activity(value: ActivityLevel): String = stringResource(
        when (value) {
            ActivityLevel.SEDENTARY -> R.string.activity_sedentary
            ActivityLevel.LIGHT -> R.string.activity_light
            ActivityLevel.MODERATE -> R.string.activity_moderate
            ActivityLevel.ACTIVE -> R.string.activity_active
            ActivityLevel.VERY_ACTIVE -> R.string.activity_very_active
        },
    )

    @Composable
    fun activityDescription(value: ActivityLevel): String = stringResource(
        when (value) {
            ActivityLevel.SEDENTARY -> R.string.activity_sedentary_desc
            ActivityLevel.LIGHT -> R.string.activity_light_desc
            ActivityLevel.MODERATE -> R.string.activity_moderate_desc
            ActivityLevel.ACTIVE -> R.string.activity_active_desc
            ActivityLevel.VERY_ACTIVE -> R.string.activity_very_active_desc
        },
    )

    @Composable
    fun goal(value: Goal): String = stringResource(
        when (value) {
            Goal.LOSE -> R.string.goal_lose
            Goal.MAINTAIN -> R.string.goal_maintain
            Goal.GAIN -> R.string.goal_gain
        },
    )

    @Composable
    fun theme(value: ThemePreference): String = stringResource(
        when (value) {
            ThemePreference.SYSTEM -> R.string.theme_system
            ThemePreference.LIGHT -> R.string.theme_light
            ThemePreference.DARK -> R.string.theme_dark
        },
    )

    @Composable
    fun calorieMode(value: CalorieMode): String = stringResource(
        when (value) {
            CalorieMode.NET -> R.string.workout_mode_net
            CalorieMode.GROSS -> R.string.workout_mode_gross
        },
    )

    @Composable
    fun weightUnit(value: WeightUnit): String = stringResource(if (value == WeightUnit.KG) R.string.unit_kg else R.string.unit_lb)

    @Composable
    fun heightUnit(value: HeightUnit): String = stringResource(if (value == HeightUnit.CM) R.string.unit_cm else R.string.unit_ft_in)

    @Composable
    fun weight(kg: Double, unit: WeightUnit, decimals: Int = 1): String =
        "${NumberText.display(BodyMeasurements.fromKg(kg, unit), decimals)} ${weightUnit(unit)}"

    @Composable
    fun weightChange(kg: Double, unit: WeightUnit): String =
        "${NumberText.signed(BodyMeasurements.fromKg(kg, unit), 1)} ${weightUnit(unit)}"

    @Composable
    fun height(cm: Double, unit: HeightUnit): String = when (unit) {
        HeightUnit.CM -> "${NumberText.display(cm, 0)} ${stringResource(R.string.unit_cm)}"
        HeightUnit.FT_IN -> {
            val fi = BodyMeasurements.cmToFeetInches(cm, 0)
            stringResource(R.string.height_ft_in_value, fi.feet, fi.inches.toInt())
        }
    }

    @Composable
    fun kcal(value: Double): String = "${NumberText.display(value, 0)} ${stringResource(R.string.unit_kcal)}"

    @Composable
    fun grams(value: Double): String = "${NumberText.display(value, 0)} ${stringResource(R.string.unit_g)}"

    fun date(value: LocalDate): String = value.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

    @Composable
    fun autoUnavailable(reason: AutoUnavailableReason): String = stringResource(
        when (reason) {
            AutoUnavailableReason.NO_APPLICABLE_EQUATION -> R.string.auto_unavailable_equation
            AutoUnavailableReason.AGE_OUTSIDE_RANGE -> R.string.auto_unavailable_age
            AutoUnavailableReason.INPUT_OUTSIDE_RANGE -> R.string.auto_unavailable_inputs
        },
    )

    @Composable
    fun message(value: UserMessage): String = stringResource(
        when (value) {
            UserMessage.SAVED -> R.string.msg_saved
            UserMessage.DELETED -> R.string.msg_deleted
            UserMessage.SAVE_FAILED -> R.string.msg_save_failed
            UserMessage.STORAGE_FULL -> R.string.msg_storage_full
            UserMessage.LOAD_FAILED -> R.string.msg_load_failed
            UserMessage.DAMAGED_FILE -> R.string.msg_damaged_file
            UserMessage.NEWER_VERSION -> R.string.msg_newer_version
            UserMessage.PROFILE_EXISTS -> R.string.msg_profile_exists
            UserMessage.DATE_TAKEN -> R.string.msg_date_taken
            UserMessage.LAST_ENTRY -> R.string.msg_last_entry
            UserMessage.NOT_FOUND -> R.string.msg_not_found
            UserMessage.INVALID_DATA -> R.string.msg_invalid_data
        },
    )

    /** Inline error text; [subject] selects wording for range errors (height, weight, target…). */
    @Composable
    fun fieldError(error: FieldError, subject: Subject = Subject.GENERIC): String = when (error) {
        FieldError.REQUIRED -> stringResource(R.string.err_required)
        FieldError.NOT_A_NUMBER -> stringResource(R.string.err_not_a_number)
        FieldError.IN_FUTURE -> stringResource(R.string.err_in_future)
        FieldError.TOO_LONG -> stringResource(R.string.err_too_long)
        FieldError.MACROS_EXCEED_TARGET -> stringResource(R.string.err_macros_exceed)
        FieldError.DATE_TAKEN -> stringResource(R.string.err_date_taken)
        FieldError.OUT_OF_RANGE -> stringResource(
            when (subject) {
                Subject.HEIGHT -> R.string.err_range_height
                Subject.WEIGHT -> R.string.err_range_weight
                Subject.CALORIE_TARGET -> R.string.err_range_target
                Subject.ADJUSTMENT -> R.string.err_range_adjustment
                Subject.GENERIC -> R.string.err_range_generic
            },
        )
    }

    @Composable
    fun meal(value: Meal): String = stringResource(
        when (value) {
            Meal.BREAKFAST -> R.string.meal_breakfast
            Meal.LUNCH -> R.string.meal_lunch
            Meal.DINNER -> R.string.meal_dinner
            Meal.SNACK -> R.string.meal_snack
        },
    )

    @Composable
    fun preparation(value: Preparation): String = stringResource(
        when (value) {
            Preparation.RAW -> R.string.prep_raw
            Preparation.COOKED -> R.string.prep_cooked
            Preparation.DRY -> R.string.prep_dry
            Preparation.BOILED -> R.string.prep_boiled
            Preparation.FRIED -> R.string.prep_fried
            Preparation.GRILLED -> R.string.prep_grilled
            Preparation.BAKED -> R.string.prep_baked
            Preparation.OTHER -> R.string.prep_other
        },
    )

    @Composable
    fun unit(value: MeasurementUnit): String = stringResource(
        when (value) {
            MeasurementUnit.G -> R.string.unit_g
            MeasurementUnit.KG -> R.string.unit_kg
            MeasurementUnit.MG -> R.string.unit_mg
            MeasurementUnit.OZ -> R.string.unit_oz
            MeasurementUnit.ML -> R.string.unit_ml
            MeasurementUnit.L -> R.string.unit_l
            MeasurementUnit.PIECE -> R.string.unit_piece
            MeasurementUnit.SLICE -> R.string.unit_slice
            MeasurementUnit.CUP -> R.string.unit_cup
            MeasurementUnit.TBSP -> R.string.unit_tbsp
            MeasurementUnit.TSP -> R.string.unit_tsp
            MeasurementUnit.SERVING -> R.string.unit_serving
            MeasurementUnit.CUSTOM -> R.string.unit_custom
        },
    )

    @Composable
    fun nutrient(value: NutrientId): String = stringResource(
        when (value) {
            NutrientId.ENERGY -> R.string.nutrient_energy
            NutrientId.PROTEIN -> R.string.nutrient_protein
            NutrientId.CARBOHYDRATE -> R.string.nutrient_carbs
            NutrientId.FAT -> R.string.nutrient_fat
            NutrientId.FIBRE -> R.string.nutrient_fibre
            NutrientId.SUGARS -> R.string.nutrient_sugars
            NutrientId.ADDED_SUGARS -> R.string.nutrient_added_sugars
            NutrientId.SATURATED_FAT -> R.string.nutrient_sat_fat
            NutrientId.TRANS_FAT -> R.string.nutrient_trans_fat
            NutrientId.CHOLESTEROL -> R.string.nutrient_cholesterol
            NutrientId.SODIUM -> R.string.nutrient_sodium
            NutrientId.POTASSIUM -> R.string.nutrient_potassium
            NutrientId.CALCIUM -> R.string.nutrient_calcium
            NutrientId.IRON -> R.string.nutrient_iron
            NutrientId.MAGNESIUM -> R.string.nutrient_magnesium
        },
    )

    /** What the quantity sheet asks for when the entry cannot be calculated yet. */
    @Composable
    fun missingInput(value: MissingInput, unit: MeasurementUnit?): String = when (value) {
        MissingInput.QUANTITY -> stringResource(R.string.sheet_need_quantity)
        MissingInput.UNIT -> stringResource(R.string.sheet_need_unit)
        MissingInput.PREPARATION -> stringResource(R.string.sheet_need_preparation)
        MissingInput.DENSITY -> stringResource(R.string.sheet_need_density)
        MissingInput.SERVING_WEIGHT -> stringResource(R.string.sheet_need_serving, unit?.let { unit(it) }.orEmpty())
        MissingInput.UNIT_LABEL -> stringResource(R.string.sheet_need_unit_label)
    }

    @Composable
    fun category(value: FoodCategory): String = stringResource(
        when (value) {
            FoodCategory.GRAIN -> R.string.category_grain
            FoodCategory.PULSE -> R.string.category_pulse
            FoodCategory.DAIRY -> R.string.category_dairy
            FoodCategory.EGG -> R.string.category_egg
            FoodCategory.MEAT -> R.string.category_meat
            FoodCategory.FISH -> R.string.category_fish
            FoodCategory.VEGETABLE -> R.string.category_vegetable
            FoodCategory.FRUIT -> R.string.category_fruit
            FoodCategory.NUT_OR_SEED -> R.string.category_nut_or_seed
            FoodCategory.FAT_OIL -> R.string.category_fat_oil
            FoodCategory.SWEET -> R.string.category_sweet
            FoodCategory.BEVERAGE -> R.string.category_beverage
            FoodCategory.SNACK -> R.string.category_snack
            FoodCategory.MIXED_DISH -> R.string.category_mixed_dish
            FoodCategory.OTHER -> R.string.category_other
        },
    )

    @Composable
    fun bodyPart(value: BodyPart): String = stringResource(
        when (value) {
            BodyPart.CHEST -> R.string.body_chest
            BodyPart.BACK -> R.string.body_back
            BodyPart.SHOULDERS -> R.string.body_shoulders
            BodyPart.BICEPS -> R.string.body_biceps
            BodyPart.TRICEPS -> R.string.body_triceps
            BodyPart.FOREARMS -> R.string.body_forearms
            BodyPart.LEGS -> R.string.body_legs
            BodyPart.GLUTES -> R.string.body_glutes
            BodyPart.ABS_CORE -> R.string.body_abs_core
            BodyPart.FULL_BODY -> R.string.body_full_body
            BodyPart.CARDIO -> R.string.body_cardio
        },
    )

    @Composable
    fun exerciseCategory(value: ExerciseCategory): String = stringResource(
        when (value) {
            ExerciseCategory.WEIGHTED -> R.string.cat_weighted
            ExerciseCategory.BODYWEIGHT -> R.string.cat_bodyweight
            ExerciseCategory.ASSISTED -> R.string.cat_assisted
            ExerciseCategory.CARDIO -> R.string.cat_cardio
        },
    )

    @Composable
    fun equipment(value: EquipmentType): String = stringResource(
        when (value) {
            EquipmentType.BARBELL -> R.string.eq_barbell
            EquipmentType.DUMBBELL -> R.string.eq_dumbbell
            EquipmentType.MACHINE -> R.string.eq_machine
            EquipmentType.CABLE -> R.string.eq_cable
            EquipmentType.KETTLEBELL -> R.string.eq_kettlebell
            EquipmentType.BAND -> R.string.eq_band
            EquipmentType.BODYWEIGHT_ONLY -> R.string.eq_bodyweight_only
            EquipmentType.CARDIO_EQUIPMENT -> R.string.eq_cardio
            EquipmentType.OTHER -> R.string.eq_other
            EquipmentType.NONE -> R.string.eq_none
        },
    )

    @Composable
    fun intensity(value: Intensity): String = stringResource(
        when (value) {
            Intensity.LIGHT -> R.string.intensity_light
            Intensity.MODERATE -> R.string.intensity_moderate
            Intensity.VIGOROUS -> R.string.intensity_vigorous
        },
    )

    enum class Subject { GENERIC, HEIGHT, WEIGHT, CALORIE_TARGET, ADJUSTMENT }
}

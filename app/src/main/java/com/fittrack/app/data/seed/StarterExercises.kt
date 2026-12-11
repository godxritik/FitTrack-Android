package com.fittrack.app.data.seed

import com.fittrack.app.domain.calc.CompendiumMet as C
import com.fittrack.app.domain.model.workout.BodyPart.*
import com.fittrack.app.domain.model.workout.CompendiumActivity
import com.fittrack.app.domain.model.workout.EquipmentType.*
import com.fittrack.app.domain.model.workout.Exercise
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.ExerciseCategory.ASSISTED
import com.fittrack.app.domain.model.workout.ExerciseCategory.BODYWEIGHT
import com.fittrack.app.domain.model.workout.ExerciseCategory.WEIGHTED
import com.fittrack.app.domain.model.workout.ExerciseLibrary

/**
 * Starter exercise library. Calorie references are the verified 2024 Compendium codes in [C]
 * (DECISIONS C-03). Exercises without a calorie reference would show no estimate; none are listed.
 */
object StarterExercises {

    private fun ex(
        id: String,
        name: String,
        body: com.fittrack.app.domain.model.workout.BodyPart,
        category: ExerciseCategory,
        equipment: com.fittrack.app.domain.model.workout.EquipmentType,
        reference: CompendiumActivity,
    ) = Exercise(id = "starter-$id", name = name, primaryBodyPart = body, category = category, equipment = equipment, compendium = reference)

    val library = ExerciseLibrary(
        listOf(
            ex("bench-barbell", "Barbell bench press", CHEST, WEIGHTED, BARBELL, C.RESISTANCE_MULTIPLE),
            ex("bench-dumbbell", "Dumbbell bench press", CHEST, WEIGHTED, DUMBBELL, C.RESISTANCE_MULTIPLE),
            ex("fly-dumbbell", "Dumbbell fly", CHEST, WEIGHTED, DUMBBELL, C.RESISTANCE_MULTIPLE),
            ex("crossover-cable", "Cable crossover", CHEST, WEIGHTED, CABLE, C.RESISTANCE_MULTIPLE),
            ex("pushup", "Push-up", CHEST, BODYWEIGHT, BODYWEIGHT_ONLY, C.CALISTHENICS_MODERATE),
            ex("deadlift", "Deadlift", BACK, WEIGHTED, BARBELL, C.RESISTANCE_SQUAT_DEADLIFT),
            ex("lat-pulldown", "Lat pulldown", BACK, WEIGHTED, MACHINE, C.RESISTANCE_MULTIPLE),
            ex("row-barbell", "Barbell row", BACK, WEIGHTED, BARBELL, C.RESISTANCE_MULTIPLE),
            ex("row-cable", "Seated cable row", BACK, WEIGHTED, CABLE, C.RESISTANCE_MULTIPLE),
            ex("pullup", "Pull-up", BACK, BODYWEIGHT, BODYWEIGHT_ONLY, C.CALISTHENICS_MODERATE),
            ex("pullup-assisted", "Assisted pull-up", BACK, ASSISTED, MACHINE, C.CALISTHENICS_MODERATE),
            ex("ohp-barbell", "Overhead press", SHOULDERS, WEIGHTED, BARBELL, C.RESISTANCE_MULTIPLE),
            ex("lateral-raise", "Lateral raise", SHOULDERS, WEIGHTED, DUMBBELL, C.RESISTANCE_MULTIPLE),
            ex("face-pull", "Face pull", SHOULDERS, WEIGHTED, CABLE, C.RESISTANCE_MULTIPLE),
            ex("curl-dumbbell", "Dumbbell curl", BICEPS, WEIGHTED, DUMBBELL, C.RESISTANCE_MULTIPLE),
            ex("curl-barbell", "Barbell curl", BICEPS, WEIGHTED, BARBELL, C.RESISTANCE_MULTIPLE),
            ex("curl-hammer", "Hammer curl", BICEPS, WEIGHTED, DUMBBELL, C.RESISTANCE_MULTIPLE),
            ex("pushdown-cable", "Triceps pushdown", TRICEPS, WEIGHTED, CABLE, C.RESISTANCE_MULTIPLE),
            ex("dip", "Dip", TRICEPS, BODYWEIGHT, BODYWEIGHT_ONLY, C.CALISTHENICS_MODERATE),
            ex("skullcrusher", "Skull crusher", TRICEPS, WEIGHTED, BARBELL, C.RESISTANCE_MULTIPLE),
            ex("wrist-curl", "Wrist curl", FOREARMS, WEIGHTED, DUMBBELL, C.RESISTANCE_MULTIPLE),
            ex("farmers-carry", "Farmer's carry", FOREARMS, WEIGHTED, DUMBBELL, C.RESISTANCE_MULTIPLE),
            ex("squat-back", "Back squat", LEGS, WEIGHTED, BARBELL, C.RESISTANCE_SQUAT_DEADLIFT),
            ex("leg-press", "Leg press", LEGS, WEIGHTED, MACHINE, C.RESISTANCE_MULTIPLE),
            ex("rdl", "Romanian deadlift", LEGS, WEIGHTED, BARBELL, C.RESISTANCE_SQUAT_DEADLIFT),
            ex("lunge-walking", "Walking lunge", LEGS, BODYWEIGHT, BODYWEIGHT_ONLY, C.CALISTHENICS_MODERATE),
            ex("leg-curl", "Leg curl", LEGS, WEIGHTED, MACHINE, C.RESISTANCE_MULTIPLE),
            ex("calf-raise", "Calf raise", LEGS, WEIGHTED, MACHINE, C.RESISTANCE_MULTIPLE),
            ex("hip-thrust", "Hip thrust", GLUTES, WEIGHTED, BARBELL, C.RESISTANCE_MULTIPLE),
            ex("glute-bridge", "Glute bridge", GLUTES, BODYWEIGHT, BODYWEIGHT_ONLY, C.BODYWEIGHT_GENERAL),
            ex("crunch", "Crunch", ABS_CORE, BODYWEIGHT, BODYWEIGHT_ONLY, C.CALISTHENICS_LIGHT),
            ex("plank", "Plank", ABS_CORE, BODYWEIGHT, BODYWEIGHT_ONLY, C.CALISTHENICS_LIGHT),
            ex("leg-raise-hanging", "Hanging leg raise", ABS_CORE, BODYWEIGHT, BODYWEIGHT_ONLY, C.CALISTHENICS_MODERATE),
            ex("kettlebell-swing", "Kettlebell swing", FULL_BODY, WEIGHTED, KETTLEBELL, C.KETTLEBELL_SWING),
            ex("burpee", "Burpee", FULL_BODY, BODYWEIGHT, BODYWEIGHT_ONLY, C.CALISTHENICS_VIGOROUS),
            ex("clean-press", "Clean and press", FULL_BODY, WEIGHTED, BARBELL, C.RESISTANCE_POWER_VIGOROUS),
            ex("circuit", "Bodyweight circuit", FULL_BODY, BODYWEIGHT, BODYWEIGHT_ONLY, C.CIRCUIT_MODERATE),
            ex("run-treadmill", "Treadmill run", CARDIO, ExerciseCategory.CARDIO, CARDIO_EQUIPMENT, C.RUN_5_MPH),
            ex("jog", "Jogging", CARDIO, ExerciseCategory.CARDIO, NONE, C.JOG_GENERAL),
            ex("walk-treadmill", "Treadmill walk", CARDIO, ExerciseCategory.CARDIO, CARDIO_EQUIPMENT, C.WALK_TREADMILL_3MPH),
            ex("bike-stationary", "Stationary bike", CARDIO, ExerciseCategory.CARDIO, CARDIO_EQUIPMENT, C.BIKE_STATIONARY_MODERATE),
            ex("elliptical", "Elliptical", CARDIO, ExerciseCategory.CARDIO, CARDIO_EQUIPMENT, C.ELLIPTICAL_MODERATE),
            ex("rowing-machine", "Rowing machine", CARDIO, ExerciseCategory.CARDIO, CARDIO_EQUIPMENT, C.ROWING_MODERATE),
            ex("rope-skipping", "Rope skipping", CARDIO, ExerciseCategory.CARDIO, NONE, C.ROPE_SKIPPING),
        ),
    )
}

package com.fittrack.app.domain.calc

import com.fittrack.app.domain.model.workout.CompendiumActivity

/**
 * MET values from the Compendium of Physical Activities, 2024 (Ainsworth et al.), read from the
 * public web tables at pacompendium.com on 2026-12-11 (DECISIONS C-03).
 *
 * Verification limits: values were read from the web table text, not from the PDF. The red "estimated
 * MET" marking described on the site could not be seen in the text, so these codes are not checked for
 * that flag. Mapping assumptions (not stated by the Compendium for these codes): resistance activities
 * are treated as including rest between sets; cardio activities as active time only.
 *
 * Only codes used by the starter exercise library and the custom-exercise selector are listed here.
 */
object CompendiumMet {

    const val VERSION = "compendium-2024-web"

    val RESISTANCE_MULTIPLE = CompendiumActivity("02054", "Resistance (weight) training, multiple exercises, 8-15 reps at varied resistance", 3.5, true)
    val RESISTANCE_POWER_VIGOROUS = CompendiumActivity("02050", "Resistance, power lifting or body building, vigorous effort", 6.0, true)
    val RESISTANCE_SQUAT_DEADLIFT = CompendiumActivity("02052", "Resistance (weight) training, squats, deadlift, slow or explosive effort", 5.0, true)
    val RESISTANCE_CIRCUIT_SUPERSET = CompendiumActivity("02055", "Resistance training, circuit, reciprocal supersets, peripheral heart action training", 5.8, true)
    val KETTLEBELL_SWING = CompendiumActivity("02058", "Kettlebell swings", 9.8, true)
    val CIRCUIT_MODERATE = CompendiumActivity("02035", "Circuit training, moderate effort", 5.0, true)
    val CALISTHENICS_VIGOROUS = CompendiumActivity("02020", "Calisthenics (e.g., pushups, sit ups, pull-ups, jumping jacks, burpees, battling ropes), vigorous effort", 7.5, true)
    val CALISTHENICS_MODERATE = CompendiumActivity("02022", "Calisthenics (e.g., pushups, sit ups, pull-ups, lunges), moderate effort", 3.8, true)
    val CALISTHENICS_LIGHT = CompendiumActivity("02024", "Calisthenics (e.g., curl ups, abdominal crunches, plank), light effort", 2.8, true)
    val BODYWEIGHT_GENERAL = CompendiumActivity("02056", "Body weight resistance exercises (e.g., squat, lunge, push-up, crunch), general", 3.0, true)
    val HIIT_MODERATE = CompendiumActivity("02210", "High intensity interval exercise, moderate effort", 7.0, true)

    val RUN_5_MPH = CompendiumActivity("12030", "Running, 5.0 to 5.2 mph (12 min/mile)", 8.5, false)
    val JOG_GENERAL = CompendiumActivity("12020", "Jogging, general, self-selected pace", 7.5, false)
    val BIKE_STATIONARY_GENERAL = CompendiumActivity("01200", "Bicycling, stationary, general", 6.8, false)
    val BIKE_STATIONARY_MODERATE = CompendiumActivity("01220", "Bicycling, stationary, 90-100 watts, moderate to vigorous", 6.0, false)
    val WALK_TREADMILL_3MPH = CompendiumActivity("17355", "Walking, treadmill, 3.0 to 3.4 mph, 0% grade", 3.8, false)
    val WALK_TREADMILL_4MPH = CompendiumActivity("17361", "Walking, treadmill, 4.0 to 4.4 mph, 0% grade", 5.8, false)
    val ELLIPTICAL_MODERATE = CompendiumActivity("02048", "Elliptical trainer, moderate effort", 5.0, false)
    val ROWING_MODERATE = CompendiumActivity("02071", "Rowing, stationary ergometer, general, <100 watts, moderate effort", 5.0, false)
    val ROPE_SKIPPING = CompendiumActivity("02068", "Rope skipping exercise, general", 11.0, false)
    val STAIR_TREADMILL = CompendiumActivity("02065", "Stair treadmill ergometer, general", 9.3, false)

    /** Every calorie reference a user can choose for a custom exercise. */
    val ALL: List<CompendiumActivity> = listOf(
        RESISTANCE_MULTIPLE, RESISTANCE_POWER_VIGOROUS, RESISTANCE_SQUAT_DEADLIFT, RESISTANCE_CIRCUIT_SUPERSET,
        KETTLEBELL_SWING, CIRCUIT_MODERATE, CALISTHENICS_VIGOROUS, CALISTHENICS_MODERATE, CALISTHENICS_LIGHT,
        BODYWEIGHT_GENERAL, HIIT_MODERATE, RUN_5_MPH, JOG_GENERAL, BIKE_STATIONARY_GENERAL, BIKE_STATIONARY_MODERATE,
        WALK_TREADMILL_3MPH, WALK_TREADMILL_4MPH, ELLIPTICAL_MODERATE, ROWING_MODERATE, ROPE_SKIPPING, STAIR_TREADMILL,
    )

    fun byCode(code: String): CompendiumActivity? = ALL.firstOrNull { it.code == code }
}

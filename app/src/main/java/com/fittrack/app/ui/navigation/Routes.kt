package com.fittrack.app.ui.navigation

import kotlinx.serialization.Serializable

/**
 * All navigation destinations (type-safe Navigation Compose routes). Navigation logic lives in
 * the UI layer only; domain models never reference routes.
 */
@Serializable
sealed interface Route {

    /** M5 daily dashboard (home tab). Shows one local date: targets, totals and meals. */
    @Serializable
    data object Home : Route

    /**
     * Temporary M3 profile setup shown when no profile exists. M12 replaces it with the
     * first-launch onboarding flow. [replaceUnreadable] is set only after the user explicitly chose
     * to start a new profile because the stored one could not be read.
     */
    @Serializable
    data class ProfileSetup(val replaceUnreadable: Boolean = false) : Route

    @Serializable
    data object ProfileOverview : Route

    @Serializable
    data object EditProfile : Route

    @Serializable
    data object Targets : Route

    @Serializable
    data object WeightHistory : Route

    @Serializable
    data object Settings : Route

    /** Startup screen for an unreadable profile file (never silently replaced). */
    @Serializable
    data object StartupProblem : Route

    // ---- Reserved for later milestones. Declared so route names are planned in one place; they
    // ---- are NOT registered in the navigation graph until their milestone is implemented.




    /** M5 day history. */
    @Serializable
    data object History : Route

    /** M13 progress analytics. */
    @Serializable
    data object Progress : Route

    /** M8 AI provider configuration. */
    @Serializable
    data object AiConfiguration : Route

    /** M10/M11 backup and restore. */
    @Serializable
    data object Backup : Route


    /** M4 food picker for one meal on one date. [date] is an ISO local date; [meal] is a Meal name. */
    @Serializable
    data class FoodPicker(val date: String, val meal: String) : Route

    @Serializable
    data object FoodLibrary : Route

    /** M4 food editor; a null [foodId] creates a new food. */
    @Serializable
    data class FoodEditor(val foodId: String? = null) : Route

    /** M6 workout tab: the selected day's exercise blocks, totals and history. */
    @Serializable
    data object WorkoutLog : Route

    /** M6 exercise picker for a date. */
    @Serializable
    data class ExercisePicker(val date: String) : Route

    /** M6 exercise library editor; a null [exerciseId] creates a custom exercise. */
    @Serializable
    data class ExerciseEditor(val exerciseId: String? = null) : Route

    /** M6 one exercise block (sets, duration, rest, intensity). A non-null [entryId] edits that block. */
    @Serializable
    data class WorkoutBlock(val date: String, val exerciseId: String? = null, val entryId: String? = null) : Route
}

package com.fittrack.app.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import com.fittrack.app.ui.theme.FitTrack
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.ui.app.StartupProblemScreen
import com.fittrack.app.ui.dashboard.DashboardRoute
import com.fittrack.app.ui.workout.ExerciseEditorRoute
import com.fittrack.app.ui.workout.ExercisePickerRoute
import com.fittrack.app.ui.workout.WorkoutBlockRoute
import com.fittrack.app.ui.workout.WorkoutLogRoute
import com.fittrack.app.ui.food.FoodEditorRoute
import com.fittrack.app.ui.food.FoodLibraryRoute
import com.fittrack.app.ui.food.FoodPickerRoute
import java.time.LocalDate
import com.fittrack.app.ui.profile.ProfileFormMode
import com.fittrack.app.ui.profile.ProfileFormRoute
import com.fittrack.app.ui.profile.ProfileNavigation
import com.fittrack.app.ui.profile.ProfileRoute
import com.fittrack.app.ui.settings.SettingsRoute
import com.fittrack.app.ui.targets.TargetsRoute
import com.fittrack.app.ui.weight.WeightHistoryRoute

/**
 * Navigates only when [from] is the resumed destination. A second tap while the transition runs
 * (from is no longer resumed) is ignored, so repeated taps never stack duplicate screens.
 */
fun NavHostController.navigateFrom(from: NavBackStackEntry, route: Route) {
    if (from.lifecycle.currentState == Lifecycle.State.RESUMED) {
        navigate(route) { launchSingleTop = true }
    }
}

/** Back navigation guarded the same way, so a double tap on Back pops only once. */
fun NavHostController.popFrom(from: NavBackStackEntry) {
    if (from.lifecycle.currentState == Lifecycle.State.RESUMED) popBackStack()
}

/** Leaves setup/problem screens for home and removes them from the back stack. */
private fun NavHostController.goHomeClearing() {
    navigate(Route.Home) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

@Composable
fun FitTrackNavHost(
    navController: NavHostController,
    start: Route,
    profileStatus: DocumentState<Profile>,
    onRetryProfile: () -> Unit,
) {
    val motion = FitTrack.motion
    NavHost(
        navController = navController,
        startDestination = start,
        enterTransition = { fadeIn(tween(motion.medium)) },
        exitTransition = { fadeOut(tween(motion.short)) },
        popEnterTransition = { fadeIn(tween(motion.medium)) },
        popExitTransition = { fadeOut(tween(motion.short)) },
    ) {
        composable<Route.Home> { entry ->
            DashboardRoute(onLogFood = { date, meal -> navController.navigateFrom(entry, Route.FoodPicker(date.toString(), meal.name)) })
        }
        composable<Route.ProfileSetup> { entry ->
            val args = entry.toRoute<Route.ProfileSetup>()
            ProfileFormRoute(
                mode = if (args.replaceUnreadable) ProfileFormMode.REPLACE_UNREADABLE else ProfileFormMode.SETUP,
                onSaved = { navController.goHomeClearing() },
                // Setup is the first screen when no profile exists; going back means leaving the app.
                onBack = if (args.replaceUnreadable) ({ navController.popFrom(entry) }) else null,
            )
        }
        composable<Route.ProfileOverview> { entry ->
            ProfileRoute(profileNavigation(navController, entry), onBack = null)
        }
        composable<Route.EditProfile> { entry ->
            ProfileFormRoute(
                mode = ProfileFormMode.EDIT,
                onSaved = { navController.popFrom(entry) },
                onBack = { navController.popFrom(entry) },
            )
        }
        composable<Route.Targets> { entry -> TargetsRoute(onBack = { navController.popFrom(entry) }) }
        composable<Route.WeightHistory> { entry -> WeightHistoryRoute(onBack = { navController.popFrom(entry) }) }
        composable<Route.Settings> { entry -> SettingsRoute(onBack = { navController.popFrom(entry) }) }
        composable<Route.FoodLibrary> { entry ->
            FoodLibraryRoute(
                onBack = null,
                onAdd = { navController.navigateFrom(entry, Route.FoodEditor()) },
                onEdit = { id -> navController.navigateFrom(entry, Route.FoodEditor(id)) },
            )
        }
        composable<Route.FoodEditor> { entry ->
            val args = entry.toRoute<Route.FoodEditor>()
            FoodEditorRoute(
                foodId = args.foodId,
                onBack = { navController.popFrom(entry) },
                onSaved = { navController.popFrom(entry) },
            )
        }
        composable<Route.FoodPicker> { entry ->
            val args = entry.toRoute<Route.FoodPicker>()
            FoodPickerRoute(
                date = LocalDate.parse(args.date),
                meal = Meal.valueOf(args.meal),
                onBack = { navController.popFrom(entry) },
                onCreateFood = { navController.navigateFrom(entry, Route.FoodEditor()) },
                onLogged = { navController.popFrom(entry) },
            )
        }
        composable<Route.WorkoutLog> { entry ->
            WorkoutLogRoute(
                onAdd = { date -> navController.navigateFrom(entry, Route.ExercisePicker(date.toString())) },
                onEdit = { date, id -> navController.navigateFrom(entry, Route.WorkoutBlock(date.toString(), entryId = id)) },
            )
        }
        composable<Route.ExercisePicker> { entry ->
            val args = entry.toRoute<Route.ExercisePicker>()
            ExercisePickerRoute(
                onBack = { navController.popFrom(entry) },
                onNew = { navController.navigateFrom(entry, Route.ExerciseEditor()) },
                onEdit = { id -> navController.navigateFrom(entry, Route.ExerciseEditor(id)) },
                onSelect = { id -> navController.navigateFrom(entry, Route.WorkoutBlock(args.date, exerciseId = id)) },
            )
        }
        composable<Route.ExerciseEditor> { entry ->
            val args = entry.toRoute<Route.ExerciseEditor>()
            ExerciseEditorRoute(
                exerciseId = args.exerciseId,
                onBack = { navController.popFrom(entry) },
                onSaved = { navController.popFrom(entry) },
            )
        }
        composable<Route.WorkoutBlock> { entry ->
            val args = entry.toRoute<Route.WorkoutBlock>()
            WorkoutBlockRoute(
                date = LocalDate.parse(args.date),
                exerciseId = args.exerciseId,
                entryId = args.entryId,
                onBack = { navController.popFrom(entry) },
                // Saving returns to the workout tab and removes the picker from the back stack.
                onSaved = { navController.popBackStack<Route.WorkoutLog>(inclusive = false) },
            )
        }
        composable<Route.StartupProblem> { entry ->
            StartupProblemScreen(
                status = profileStatus,
                onRetry = onRetryProfile,
                onStartNew = { navController.navigateFrom(entry, Route.ProfileSetup(replaceUnreadable = true)) },
                onRecovered = { navController.goHomeClearing() },
            )
        }
    }
}

private fun profileNavigation(nav: NavHostController, entry: NavBackStackEntry) = ProfileNavigation(
    onEdit = { nav.navigateFrom(entry, Route.EditProfile) },
    onTargets = { nav.navigateFrom(entry, Route.Targets) },
    onWeight = { nav.navigateFrom(entry, Route.WeightHistory) },
    onSettings = { nav.navigateFrom(entry, Route.Settings) },
)

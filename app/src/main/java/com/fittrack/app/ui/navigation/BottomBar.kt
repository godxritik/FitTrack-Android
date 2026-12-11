package com.fittrack.app.ui.navigation

import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavHostController


import com.fittrack.app.R

/** Top-level destinations shown in the bottom bar. Workout and Progress are added in their milestones. */
enum class TopTab(val label: Int, val icon: Int, val route: Route) {
    HOME(R.string.nav_tab_home, R.drawable.ic_home, Route.Home),
    FOOD(R.string.nav_tab_food, R.drawable.ic_restaurant, Route.FoodLibrary),
    WORKOUT(R.string.nav_tab_workout, R.drawable.ic_fitness, Route.WorkoutLog),
    PROFILE(R.string.nav_tab_profile, R.drawable.ic_person, Route.ProfileOverview),
}

/** The tab a destination belongs to, or null for screens pushed on top of a tab (the bar is hidden there). */
fun NavDestination.topTab(): TopTab? = TopTab.entries.firstOrNull { route == it.route::class.qualifiedName }

/** Switches tabs, keeping each tab's back stack and state (saveState / restoreState). */
fun NavHostController.navigateTab(tab: TopTab) {
    navigate(tab.route) {
        popUpTo(graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun AppBottomBar(selected: TopTab, onSelect: (TopTab) -> Unit) {
    NavigationBar {
        TopTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}

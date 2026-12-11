package com.fittrack.app.ui.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.fittrack.app.ui.navigation.AppBottomBar
import com.fittrack.app.ui.navigation.navigateTab
import com.fittrack.app.ui.navigation.topTab
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import com.fittrack.app.R
import com.fittrack.app.di.AppContainer
import com.fittrack.app.ui.components.LoadingState
import com.fittrack.app.ui.navigation.FitTrackNavHost
import com.fittrack.app.ui.navigation.Route
import com.fittrack.app.ui.theme.FitTrackTheme
import com.fittrack.app.ui.theme.isDark

/**
 * Root composable: provides the DI container, applies the theme preference immediately, and
 * picks the start destination once the profile state is known (temporary M3 routing, ARCHITECTURE §10).
 * [onDarkThemeChanged] lets the activity update the system bar icon colours.
 */
@Composable
fun FitTrackAppRoot(container: AppContainer, onDarkThemeChanged: (Boolean) -> Unit = {}) {
    CompositionLocalProvider(LocalAppContainer provides container) {
        val appViewModel: AppViewModel = viewModel(factory = ViewModelFactories.app(container))
        val state by appViewModel.state.collectAsStateWithLifecycle()
        val dark = state.theme.isDark()
        val darkChanged by rememberUpdatedState(onDarkThemeChanged)
        LaunchedEffect(dark) { darkChanged(dark) }
        FitTrackTheme(darkTheme = dark) {
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                val start: Route? = when (val s = state.start) {
                    StartDestination.Loading -> null
                    StartDestination.Setup -> Route.ProfileSetup()
                    StartDestination.Home -> Route.Home
                    is StartDestination.Problem -> Route.StartupProblem
                }
                if (start == null) {
                    LoadingState(stringResource(R.string.state_loading))
                } else {
                    val navController = rememberNavController()
                    // The start destination is fixed for this launch; later changes navigate normally.
                    val fixedStart = remember { start }
                    val entry by navController.currentBackStackEntryAsState()
                    val tab = entry?.destination?.topTab()
                    Scaffold(
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        bottomBar = { if (tab != null) AppBottomBar(tab) { navController.navigateTab(it) } },
                    ) { padding ->
                        Box(Modifier.padding(padding).fillMaxSize()) {
                            FitTrackNavHost(navController, fixedStart, state.profileStatus, appViewModel::retryProfile)
                        }
                    }
                }
            }
        }
    }
}

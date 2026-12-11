package com.fittrack.app.ui.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.settings.ThemePreference
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.ProfileRepository
import com.fittrack.app.domain.repository.SettingsRepository
import com.fittrack.app.domain.usecase.RepairInitialWeight
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the app starts (decided once per launch). */
sealed interface StartDestination {
    data object Loading : StartDestination

    /** No profile yet: temporary M3 setup (M12 replaces this with onboarding). */
    data object Setup : StartDestination
    data object Home : StartDestination

    /** The profile exists but cannot be read; the user decides what to do. */
    data class Problem(val kind: DataErrorKind) : StartDestination
}

data class AppUiState(
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val start: StartDestination = StartDestination.Loading,
    /** Live profile status, so the problem screen can react to a successful retry. */
    val profileStatus: DocumentState<Profile> = DocumentState.Loading,
)

/**
 * App-level state: theme and the temporary M3 start routing (valid profile → home, none → setup,
 * unreadable → problem screen). Also runs the one-off repair for an interrupted profile creation.
 */
class AppViewModel(
    private val profiles: ProfileRepository,
    private val settings: SettingsRepository,
    private val repairInitialWeight: RepairInitialWeight,
    /** Writes the starter food library once if it is missing (M4). Failures surface on the library screen. */
    private val seedFoods: suspend () -> Unit,
) : ViewModel() {

    private val _state = MutableStateFlow(AppUiState())
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private var repaired = false

    init {
        viewModelScope.launch { seedFoods() }

        viewModelScope.launch {
            settings.observe().collect { s ->
                // Unreadable settings fall back to the system theme; the Settings screen reports the problem.
                val theme = (s as? DocumentState.Available)?.value?.theme ?: ThemePreference.SYSTEM
                _state.update { it.copy(theme = theme) }
            }
        }
        viewModelScope.launch {
            profiles.observe().collect { p ->
                _state.update { s ->
                    val start = if (s.start == StartDestination.Loading) startFor(p) else s.start
                    s.copy(start = start, profileStatus = p)
                }
                if (p is DocumentState.Available && !repaired) {
                    repaired = true
                    repairInitialWeight()
                }
            }
        }
    }

    fun retryProfile() = profiles.retry()

    private fun startFor(p: DocumentState<Profile>): StartDestination = when (p) {
        DocumentState.Loading -> StartDestination.Loading
        DocumentState.Missing -> StartDestination.Setup
        is DocumentState.Available -> StartDestination.Home
        is DocumentState.Failed -> StartDestination.Problem(p.error.kind)
    }
}

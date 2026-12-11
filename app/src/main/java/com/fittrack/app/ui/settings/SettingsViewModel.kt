package com.fittrack.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.settings.AppSettings
import com.fittrack.app.domain.model.settings.ThemePreference
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.ProfileRepository
import com.fittrack.app.domain.repository.SettingsRepository
import com.fittrack.app.domain.units.HeightUnit
import com.fittrack.app.ui.common.UserMessage
import com.fittrack.app.ui.common.toUserMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val loading: Boolean = true,
    val settings: AppSettings = AppSettings(),
    /** Settings file could not be read; values shown are defaults and changes are refused until resolved. */
    val settingsError: DataErrorKind? = null,
    val hasProfile: Boolean = false,
    val workoutMode: CalorieMode = CalorieMode.NET,
    val addBack: Boolean = false,
    val addBackEligible: Boolean = false,
    val busy: Boolean = false,
    val message: UserMessage? = null,
) {
    val canResetSettings: Boolean get() = settingsError != null && settingsError != DataErrorKind.UNSUPPORTED_VERSION
}

/**
 * Appearance and units (`settings.json`) plus the two calculation preferences, which are stored in
 * the profile so each value has exactly one source. Unit changes affect display only.
 */
class SettingsViewModel(
    private val settings: SettingsRepository,
    private val profiles: ProfileRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(settings.observe(), profiles.observe()) { s, p -> s to p }.collect { (s, p) ->
                val profile = (p as? DocumentState.Available)?.value
                _state.update { current ->
                    current.copy(
                        loading = s is DocumentState.Loading,
                        settings = (s as? DocumentState.Available)?.value ?: current.settings,
                        settingsError = (s as? DocumentState.Failed)?.error?.kind,
                        hasProfile = profile != null,
                        workoutMode = profile?.workoutCalorieMode ?: CalorieMode.NET,
                        addBack = profile?.remainingIncludesExercise ?: false,
                        addBackEligible = profile?.let(::eligible) ?: false,
                    )
                }
            }
        }
    }

    fun setTheme(theme: ThemePreference) = changeSettings { it.copy(theme = theme) }
    fun setWeightUnit(unit: WeightUnit) = changeSettings { it.copy(weightUnit = unit) }
    fun setHeightUnit(unit: HeightUnit) = changeSettings { it.copy(heightUnit = unit) }

    fun setWorkoutMode(mode: CalorieMode) = changeProfile { it.copy(workoutCalorieMode = mode) }

    /** Ignored unless the profile is eligible (manual target declared to exclude exercise). */
    fun setAddBack(enabled: Boolean) {
        if (!_state.value.addBackEligible) return
        changeProfile { it.copy(remainingIncludesExercise = enabled) }
    }

    fun retry() = settings.retry()

    /** Explicit user action after confirming: replaces an unreadable settings file with defaults. */
    fun resetSettings() {
        if (!_state.value.canResetSettings) return
        run { settings.resetUnreadable().also { if (it is DataResult.Ok) settings.retry() } }
    }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    private fun changeSettings(change: (AppSettings) -> AppSettings) {
        if (_state.value.settingsError != null) return
        run { settings.update(change) }
    }

    private fun changeProfile(change: (Profile) -> Profile) {
        if (!_state.value.hasProfile) return
        run { profiles.update(change) }
    }

    private fun run(block: suspend () -> DataResult<*>) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val result = block()
            _state.update {
                it.copy(busy = false, message = (result as? DataResult.Err)?.error?.toUserMessage())
            }
        }
    }

    private fun eligible(p: Profile) = p.calorieMode == TargetMode.MANUAL && p.manualTargetExcludesExercise
}

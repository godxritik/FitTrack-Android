package com.fittrack.app.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fittrack.app.domain.calc.AutoUnavailableReason
import com.fittrack.app.domain.calc.CalorieTargetResult
import com.fittrack.app.domain.calc.EffectiveWeight
import com.fittrack.app.domain.calc.MacroTargets
import com.fittrack.app.domain.calc.ProfileTargetsCalculator
import com.fittrack.app.domain.calc.TargetCalculator
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.settings.AppSettings
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.ProfileRepository
import com.fittrack.app.domain.repository.RecoveryNotice
import com.fittrack.app.domain.repository.SettingsRepository
import com.fittrack.app.domain.repository.StorageNotices
import com.fittrack.app.domain.repository.WeightRepository
import com.fittrack.app.ui.common.UserMessage
import com.fittrack.app.ui.common.toUserMessage
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Everything the profile overview and the temporary home show. */
data class ProfileOverview(
    val profile: Profile,
    val ageYears: Int?,
    val effectiveWeight: EffectiveWeight,
    val automatic: CalorieTargetResult?,
    val automaticUnavailable: AutoUnavailableReason?,
    val active: CalorieTargetResult?,
    /** The calorie target is below the review threshold (shown as a gentle note, not an error). */
    val targetNeedsReview: Boolean,
    val macros: MacroTargets?,
    val macrosIncompatible: Boolean,
    val settings: AppSettings,
)

sealed interface ProfileOverviewUiState {
    data object Loading : ProfileOverviewUiState
    data object Missing : ProfileOverviewUiState
    data class Error(val message: UserMessage) : ProfileOverviewUiState
    data class Ready(val overview: ProfileOverview, val notices: List<RecoveryNotice> = emptyList()) : ProfileOverviewUiState
}

/**
 * Read-only view of the profile and its derived targets. Targets are never stored: they are
 * recalculated here from the profile and the latest weight measurement whenever either changes,
 * so a new measurement updates automatic targets while a manual target stays as entered.
 */
class ProfileOverviewViewModel(
    private val profiles: ProfileRepository,
    private val weights: WeightRepository,
    private val settings: SettingsRepository,
    private val notices: StorageNotices,
    private val targets: ProfileTargetsCalculator,
    private val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow<ProfileOverviewUiState>(ProfileOverviewUiState.Loading)
    val state: StateFlow<ProfileOverviewUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(profiles.observe(), weights.observe(), settings.observe(), notices.notices) { p, w, s, n ->
                build(p, w, s, n)
            }.collect { _state.value = it }
        }
    }

    fun retry() {
        profiles.retry()
        weights.retry()
    }

    fun dismissNotice(id: Long) = notices.dismiss(id)

    private fun build(
        profile: DocumentState<Profile>,
        weightState: DocumentState<com.fittrack.app.domain.model.progress.WeightLog>,
        settingsState: DocumentState<AppSettings>,
        notices: List<RecoveryNotice>,
    ): ProfileOverviewUiState = when (profile) {
        DocumentState.Loading -> ProfileOverviewUiState.Loading
        DocumentState.Missing -> ProfileOverviewUiState.Missing
        is DocumentState.Failed -> ProfileOverviewUiState.Error(profile.error.toUserMessage())
        is DocumentState.Available -> {
            if (weightState is DocumentState.Loading) {
                ProfileOverviewUiState.Loading
            } else {
                // An unreadable weight history must not stop the profile from showing; the baseline weight is used.
                val log = (weightState as? DocumentState.Available)?.value
                val summary = targets.summarize(profile.value, log)
                val macros = summary.macros
                ProfileOverviewUiState.Ready(
                    ProfileOverview(
                        profile = profile.value,
                        ageYears = TargetCalculator.ageYears(profile.value.birthDate, LocalDate.now(clock)),
                        effectiveWeight = summary.effectiveWeight,
                        automatic = summary.automatic,
                        automaticUnavailable = summary.automaticUnavailable,
                        active = summary.active,
                        targetNeedsReview = summary.activeWarnings.any { it.code == IssueCode.SUSPICIOUS_DATA },
                        macros = macros?.getOrNull(),
                        macrosIncompatible = macros is CalcResult.Failure,
                        settings = (settingsState as? DocumentState.Available)?.value ?: AppSettings(),
                    ),
                    notices,
                )
            }
        }
    }
}

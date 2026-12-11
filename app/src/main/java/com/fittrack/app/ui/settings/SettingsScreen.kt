package com.fittrack.app.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fittrack.app.R
import com.fittrack.app.domain.model.settings.ThemePreference
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.units.HeightUnit
import com.fittrack.app.ui.app.LocalAppContainer
import com.fittrack.app.ui.app.ViewModelFactories
import com.fittrack.app.ui.common.Labels
import com.fittrack.app.ui.common.MessageEffect
import com.fittrack.app.ui.components.ChoiceList
import com.fittrack.app.ui.components.ConfirmDialog
import com.fittrack.app.ui.components.FtScaffold
import com.fittrack.app.ui.components.LoadingState
import com.fittrack.app.ui.components.Notice
import com.fittrack.app.ui.components.ScreenColumn
import com.fittrack.app.ui.components.SectionHeader
import com.fittrack.app.ui.components.SegmentedChoice
import com.fittrack.app.ui.components.SwitchRow
import com.fittrack.app.ui.components.TertiaryButton
import com.fittrack.app.ui.theme.FitTrackTheme

@Composable
fun SettingsRoute(onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val vm: SettingsViewModel = viewModel(factory = ViewModelFactories.settings(container))
    val state by vm.state.collectAsStateWithLifecycle()
    SettingsScreen(
        state,
        SettingsActions(vm::setTheme, vm::setWeightUnit, vm::setHeightUnit, vm::setWorkoutMode, vm::setAddBack, vm::retry, vm::resetSettings, vm::onMessageShown),
        onBack,
    )
}

data class SettingsActions(
    val onTheme: (ThemePreference) -> Unit = {},
    val onWeightUnit: (WeightUnit) -> Unit = {},
    val onHeightUnit: (HeightUnit) -> Unit = {},
    val onWorkoutMode: (CalorieMode) -> Unit = {},
    val onAddBack: (Boolean) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onReset: () -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Composable
fun SettingsScreen(state: SettingsUiState, actions: SettingsActions, onBack: () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    MessageEffect(state.message, snackbar, actions.onMessageShown)
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    FtScaffold(title = stringResource(R.string.title_settings), onBack = onBack, snackbarHostState = snackbar, modifier = Modifier.testTag("screen_settings")) { padding ->
        if (state.loading) {
            LoadingState(stringResource(R.string.state_loading))
            return@FtScaffold
        }
        ScreenColumn(padding) {
            val editable = state.settingsError == null
            state.settingsError?.let { kind ->
                Notice(
                    text = stringResource(if (kind == DataErrorKind.UNSUPPORTED_VERSION) R.string.settings_newer_version else R.string.settings_unreadable),
                    warning = true,
                    action = {
                        TertiaryButton(stringResource(R.string.action_retry), actions.onRetry)
                        if (state.canResetSettings) TertiaryButton(stringResource(R.string.action_reset_settings), { confirmReset = true })
                    },
                )
            }

            SectionHeader(stringResource(R.string.section_appearance))
            ChoiceList(
                options = ThemePreference.entries,
                selected = state.settings.theme,
                onSelect = { if (editable) actions.onTheme(it) },
                label = { Labels.theme(it) },
                modifier = Modifier.testTag("theme_choice"),
            )

            SectionHeader(stringResource(R.string.section_units))
            Text(stringResource(R.string.field_weight_unit), style = MaterialTheme.typography.labelLarge)
            SegmentedChoice(WeightUnit.entries, state.settings.weightUnit, { if (editable) actions.onWeightUnit(it) }, { Labels.weightUnit(it) }, Modifier.testTag("weight_unit_choice"))
            Text(stringResource(R.string.field_height_unit), style = MaterialTheme.typography.labelLarge)
            SegmentedChoice(HeightUnit.entries, state.settings.heightUnit, { if (editable) actions.onHeightUnit(it) }, { Labels.heightUnit(it) }, Modifier.testTag("height_unit_choice"))
            Text(stringResource(R.string.units_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            SectionHeader(stringResource(R.string.section_calculations))
            if (state.hasProfile) {
                Text(stringResource(R.string.field_workout_mode), style = MaterialTheme.typography.labelLarge)
                SegmentedChoice(listOf(CalorieMode.NET, CalorieMode.GROSS), state.workoutMode, actions.onWorkoutMode, { Labels.calorieMode(it) }, Modifier.testTag("workout_mode_choice"))
                Text(stringResource(R.string.workout_mode_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SwitchRow(
                    title = stringResource(R.string.field_add_back),
                    description = stringResource(if (state.addBackEligible) R.string.field_add_back_help else R.string.field_add_back_unavailable),
                    checked = state.addBack && state.addBackEligible,
                    onCheckedChange = actions.onAddBack,
                    enabled = state.addBackEligible,
                    modifier = Modifier.testTag("settings_switch_add_back"),
                )
            } else {
                Text(stringResource(R.string.settings_needs_profile), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (confirmReset) {
        ConfirmDialog(
            title = stringResource(R.string.reset_settings_title),
            text = stringResource(R.string.reset_settings_text),
            confirmLabel = stringResource(R.string.action_reset_settings),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = { confirmReset = false; actions.onReset() },
            onDismiss = { confirmReset = false },
            destructive = true,
        )
    }
}

@Preview(name = "Settings · dark", showBackground = true, backgroundColor = 0xFF0F1113, heightDp = 1000)
@Composable
private fun SettingsPreview() = FitTrackTheme(darkTheme = true) {
    SettingsScreen(SettingsUiState(loading = false, hasProfile = true), SettingsActions(), onBack = {})
}

@Preview(name = "Settings · light", showBackground = true, heightDp = 1000)
@Composable
private fun SettingsPreviewLight() = FitTrackTheme(darkTheme = false) {
    SettingsScreen(SettingsUiState(loading = false, hasProfile = true), SettingsActions(), onBack = {})
}

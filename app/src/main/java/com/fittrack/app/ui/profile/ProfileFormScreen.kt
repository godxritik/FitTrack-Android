package com.fittrack.app.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fittrack.app.R
import com.fittrack.app.domain.model.profile.ActivityLevel
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.units.HeightUnit
import com.fittrack.app.ui.app.LocalAppContainer
import com.fittrack.app.ui.app.ViewModelFactories
import com.fittrack.app.ui.common.Labels
import com.fittrack.app.ui.common.MessageEffect
import com.fittrack.app.ui.components.ChoiceList
import com.fittrack.app.ui.components.DateField
import com.fittrack.app.ui.components.ErrorState
import com.fittrack.app.ui.components.FtScaffold
import com.fittrack.app.ui.components.FtTextField
import com.fittrack.app.ui.components.LoadingState
import com.fittrack.app.ui.components.Notice
import com.fittrack.app.ui.components.NumberField
import com.fittrack.app.ui.components.PrimaryButton
import com.fittrack.app.ui.components.ScreenColumn
import com.fittrack.app.ui.components.SectionHeader
import com.fittrack.app.ui.components.SegmentedChoice
import com.fittrack.app.ui.components.TertiaryButton
import com.fittrack.app.ui.theme.FitTrack
import com.fittrack.app.ui.theme.FitTrackTheme
import java.time.LocalDate

@Composable
fun ProfileFormRoute(mode: ProfileFormMode, onSaved: () -> Unit, onBack: (() -> Unit)?) {
    val container = LocalAppContainer.current
    val vm: ProfileFormViewModel = viewModel(key = "profileForm-$mode", factory = ViewModelFactories.profileForm(container, mode))
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.saved) {
        if (state.saved) {
            vm.onSavedHandled()
            onSaved()
        }
    }
    ProfileFormScreen(
        state = state,
        today = LocalDate.now(container.clock),
        actions = ProfileFormActions(
            onName = vm::onName, onBirthDate = vm::onBirthDate, onSex = vm::onSex,
            onHeightUnit = vm::onHeightUnit, onHeightCm = vm::onHeightCm, onHeightFeet = vm::onHeightFeet, onHeightInches = vm::onHeightInches,
            onWeightUnit = vm::onWeightUnit, onWeight = vm::onWeight, onActivity = vm::onActivity, onGoal = vm::onGoal,
            onGoalWeight = vm::onGoalWeight, onCalorieMode = vm::onCalorieMode, onManualTarget = vm::onManualTarget,
            onSave = vm::save, onMessageShown = vm::onMessageShown,
        ),
        onBack = onBack,
    )
}

/** Stateless callbacks, so the screen can be previewed and tested without a ViewModel. */
data class ProfileFormActions(
    val onName: (String) -> Unit = {},
    val onBirthDate: (LocalDate) -> Unit = {},
    val onSex: (Sex) -> Unit = {},
    val onHeightUnit: (HeightUnit) -> Unit = {},
    val onHeightCm: (String) -> Unit = {},
    val onHeightFeet: (String) -> Unit = {},
    val onHeightInches: (String) -> Unit = {},
    val onWeightUnit: (WeightUnit) -> Unit = {},
    val onWeight: (String) -> Unit = {},
    val onActivity: (ActivityLevel) -> Unit = {},
    val onGoal: (Goal) -> Unit = {},
    val onGoalWeight: (String) -> Unit = {},
    val onCalorieMode: (TargetMode) -> Unit = {},
    val onManualTarget: (String) -> Unit = {},
    val onSave: () -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Composable
fun ProfileFormScreen(state: ProfileFormUiState, today: LocalDate, actions: ProfileFormActions, onBack: (() -> Unit)?) {
    val snackbar = remember { SnackbarHostState() }
    MessageEffect(state.message, snackbar, actions.onMessageShown)
    val title = stringResource(if (state.mode == ProfileFormMode.EDIT) R.string.title_edit_profile else R.string.title_setup)
    FtScaffold(title = title, onBack = onBack, snackbarHostState = snackbar, modifier = Modifier.testTag("screen_profile_form")) { padding ->
        when {
            state.loading -> LoadingState(stringResource(R.string.state_loading))
            state.loadError != null -> ErrorState(title = stringResource(R.string.error_title), body = Labels.message(state.loadError))
            else -> ScreenColumn(padding) { FormContent(state, today, actions) }
        }
    }
}

@Composable
private fun FormContent(state: ProfileFormUiState, today: LocalDate, a: ProfileFormActions) {
    val focus = LocalFocusManager.current
    if (state.mode != ProfileFormMode.EDIT) {
        Text(stringResource(R.string.setup_intro), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.setup_temporary_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    SectionHeader(stringResource(R.string.section_about_you))
    FtTextField(
        value = state.name,
        onValueChange = a.onName,
        label = stringResource(R.string.field_name),
        supporting = stringResource(R.string.field_optional),
        error = state.errors[ProfileField.NAME]?.let { Labels.fieldError(it) },
        modifier = Modifier.testTag("field_name"),
    )
    DateField(
        value = state.birthDate,
        onValueChange = a.onBirthDate,
        label = stringResource(R.string.field_birth_date),
        latest = today,
        preferInput = true,
        error = state.errors[ProfileField.BIRTH_DATE]?.let { Labels.fieldError(it) },
        modifier = Modifier.testTag("field_birth_date"),
    )
    Text(stringResource(R.string.field_sex), style = MaterialTheme.typography.labelLarge)
    SegmentedChoice(options = Sex.entries, selected = state.sex, onSelect = a.onSex, label = { Labels.sex(it) })
    Text(stringResource(R.string.field_sex_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    SectionHeader(stringResource(R.string.section_body))
    SegmentedChoice(options = HeightUnit.entries, selected = state.heightUnit, onSelect = a.onHeightUnit, label = { Labels.heightUnit(it) })
    val heightError = state.errors[ProfileField.HEIGHT]?.let { Labels.fieldError(it, Labels.Subject.HEIGHT) }
    when (state.heightUnit) {
        HeightUnit.CM -> NumberField(
            value = state.heightCm, onValueChange = a.onHeightCm, label = stringResource(R.string.field_height),
            unit = stringResource(R.string.unit_cm), error = heightError, modifier = Modifier.testTag("field_height_cm"),
        )
        HeightUnit.FT_IN -> Row(horizontalArrangement = Arrangement.spacedBy(FitTrack.spacing.m)) {
            NumberField(
                value = state.heightFeet, onValueChange = a.onHeightFeet, label = stringResource(R.string.field_height_feet),
                unit = stringResource(R.string.unit_ft), decimal = false, error = heightError, modifier = Modifier.weight(1f).testTag("field_height_ft"),
            )
            NumberField(
                value = state.heightInches, onValueChange = a.onHeightInches, label = stringResource(R.string.field_height_inches),
                unit = stringResource(R.string.unit_in), modifier = Modifier.weight(1f).testTag("field_height_in"),
            )
        }
    }
    SegmentedChoice(options = WeightUnit.entries, selected = state.weightUnit, onSelect = a.onWeightUnit, label = { Labels.weightUnit(it) })
    if (state.showsWeight) {
        NumberField(
            value = state.weight, onValueChange = a.onWeight, label = stringResource(R.string.field_current_weight),
            unit = Labels.weightUnit(state.weightUnit),
            error = state.errors[ProfileField.WEIGHT]?.let { Labels.fieldError(it, Labels.Subject.WEIGHT) },
            modifier = Modifier.testTag("field_weight"),
        )
    } else {
        Text(stringResource(R.string.edit_weight_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    SectionHeader(stringResource(R.string.section_activity))
    Text(stringResource(R.string.activity_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    ChoiceList(
        options = ActivityLevel.entries, selected = state.activity, onSelect = a.onActivity,
        label = { Labels.activity(it) }, description = { Labels.activityDescription(it) },
    )

    SectionHeader(stringResource(R.string.section_goal))
    ChoiceList(options = Goal.entries, selected = state.goal, onSelect = a.onGoal, label = { Labels.goal(it) })
    NumberField(
        value = state.goalWeight, onValueChange = a.onGoalWeight, label = stringResource(R.string.field_goal_weight),
        unit = Labels.weightUnit(state.weightUnit), supporting = stringResource(R.string.field_optional),
        error = state.errors[ProfileField.GOAL_WEIGHT]?.let { Labels.fieldError(it, Labels.Subject.WEIGHT) },
        modifier = Modifier.testTag("field_goal_weight"),
    )

    SectionHeader(stringResource(R.string.section_calorie_target))
    SegmentedChoice(
        options = TargetMode.entries,
        selected = state.calorieMode,
        onSelect = a.onCalorieMode,
        label = { stringResource(if (it == TargetMode.AUTO) R.string.mode_auto else R.string.mode_manual) },
        enabled = { it == TargetMode.MANUAL || state.autoUnavailable == null },
    )
    state.autoUnavailable?.let { reason ->
        Notice(
            text = Labels.autoUnavailable(reason),
            action = if (state.calorieMode == TargetMode.AUTO) {
                { TertiaryButton(stringResource(R.string.action_use_manual), { a.onCalorieMode(TargetMode.MANUAL) }) }
            } else {
                null
            },
        )
    }
    if (state.calorieMode == TargetMode.MANUAL) {
        NumberField(
            value = state.manualTarget, onValueChange = a.onManualTarget, label = stringResource(R.string.field_manual_target),
            unit = stringResource(R.string.unit_kcal), decimal = false, imeAction = ImeAction.Done, onDone = { focus.clearFocus() },
            supporting = stringResource(R.string.field_manual_target_help),
            error = state.errors[ProfileField.MANUAL_TARGET]?.let { Labels.fieldError(it, Labels.Subject.CALORIE_TARGET) },
            modifier = Modifier.testTag("field_manual_target"),
        )
    } else {
        Text(stringResource(R.string.mode_auto_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    PrimaryButton(
        text = stringResource(if (state.mode == ProfileFormMode.EDIT) R.string.action_save_changes else R.string.action_create_profile),
        onClick = a.onSave,
        enabled = state.canSave,
        loading = state.saving,
        modifier = Modifier.testTag("button_save_profile"),
    )
    if (state.missing.isNotEmpty()) {
        val names = state.missing.map { fieldName(it) }.joinToString(", ")
        Text(stringResource(R.string.missing_fields, names), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun fieldName(field: ProfileField): String = stringResource(
    when (field) {
        ProfileField.NAME -> R.string.field_name
        ProfileField.BIRTH_DATE -> R.string.field_birth_date
        ProfileField.SEX -> R.string.field_sex
        ProfileField.HEIGHT -> R.string.field_height
        ProfileField.WEIGHT -> R.string.field_current_weight
        ProfileField.ACTIVITY -> R.string.section_activity
        ProfileField.GOAL -> R.string.section_goal
        ProfileField.GOAL_WEIGHT -> R.string.field_goal_weight
        ProfileField.MANUAL_TARGET -> R.string.field_manual_target
    },
)

@Preview(name = "Setup · dark", showBackground = true, backgroundColor = 0xFF0F1113)
@Composable
private fun SetupPreviewDark() = FitTrackTheme(darkTheme = true) {
    ProfileFormScreen(
        state = ProfileFormUiState(mode = ProfileFormMode.SETUP, sex = Sex.OTHER, calorieMode = TargetMode.AUTO,
            autoUnavailable = com.fittrack.app.domain.calc.AutoUnavailableReason.NO_APPLICABLE_EQUATION, missing = listOf(ProfileField.BIRTH_DATE)),
        today = LocalDate.of(2026, 12, 11), actions = ProfileFormActions(), onBack = null,
    )
}

@Preview(name = "Edit · light", showBackground = true)
@Composable
private fun EditPreviewLight() = FitTrackTheme(darkTheme = false) {
    ProfileFormScreen(
        state = ProfileFormUiState(mode = ProfileFormMode.EDIT, name = "Asha", birthDate = LocalDate.of(1996, 4, 2), sex = Sex.FEMALE,
            heightCm = "165", activity = ActivityLevel.MODERATE, goal = Goal.LOSE, canSave = true),
        today = LocalDate.of(2026, 12, 11), actions = ProfileFormActions(), onBack = {},
    )
}

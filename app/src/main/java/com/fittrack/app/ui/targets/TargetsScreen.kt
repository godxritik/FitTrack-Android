package com.fittrack.app.ui.targets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fittrack.app.R
import com.fittrack.app.domain.calc.CalorieTargetResult
import com.fittrack.app.domain.calc.MacroTargets
import com.fittrack.app.domain.calc.TargetSource
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.ui.app.LocalAppContainer
import com.fittrack.app.ui.app.ViewModelFactories
import com.fittrack.app.ui.common.Labels
import com.fittrack.app.ui.common.MessageEffect
import com.fittrack.app.ui.common.NumberText
import com.fittrack.app.ui.components.DetailRow
import com.fittrack.app.ui.components.ErrorState
import com.fittrack.app.ui.components.FtScaffold
import com.fittrack.app.ui.components.LoadingState
import com.fittrack.app.ui.components.MetricDisplay
import com.fittrack.app.ui.components.Notice
import com.fittrack.app.ui.components.NumberField
import com.fittrack.app.ui.components.Panel
import com.fittrack.app.ui.components.PrimaryButton
import com.fittrack.app.ui.components.RowDivider
import com.fittrack.app.ui.components.ScreenColumn
import com.fittrack.app.ui.components.SectionHeader
import com.fittrack.app.ui.components.SegmentedChoice
import com.fittrack.app.ui.components.SwitchRow
import com.fittrack.app.ui.components.TertiaryButton
import com.fittrack.app.ui.profile.MacroBreakdown
import com.fittrack.app.ui.theme.FitTrack
import com.fittrack.app.ui.theme.FitTrackTheme

@Composable
fun TargetsRoute(onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val vm: TargetsViewModel = viewModel(factory = ViewModelFactories.targets(container))
    val state by vm.state.collectAsStateWithLifecycle()
    TargetsScreen(
        state,
        TargetsActions(
            onMode = vm::onMode, onManualTarget = vm::onManualTarget, onAdjustment = vm::onAdjustment,
            onExcludesExercise = vm::onExcludesExercise, onAddBack = vm::onAddBack,
            onProtein = vm::onProtein, onCarbs = vm::onCarbs, onFat = vm::onFat, onFibre = vm::onFibre,
            onResetMacros = vm::resetMacros, onSave = vm::save, onMessageShown = vm::onMessageShown,
        ),
        onBack = onBack,
    )
}

data class TargetsActions(
    val onMode: (TargetMode) -> Unit = {},
    val onManualTarget: (String) -> Unit = {},
    val onAdjustment: (String) -> Unit = {},
    val onExcludesExercise: (Boolean) -> Unit = {},
    val onAddBack: (Boolean) -> Unit = {},
    val onProtein: (String) -> Unit = {},
    val onCarbs: (String) -> Unit = {},
    val onFat: (String) -> Unit = {},
    val onFibre: (String) -> Unit = {},
    val onResetMacros: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Composable
fun TargetsScreen(state: TargetsUiState, actions: TargetsActions, onBack: () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    MessageEffect(state.message, snackbar, actions.onMessageShown)
    FtScaffold(title = stringResource(R.string.title_targets), onBack = onBack, snackbarHostState = snackbar, modifier = Modifier.testTag("screen_targets")) { padding ->
        when {
            state.loading -> LoadingState(stringResource(R.string.state_loading))
            state.loadError != null -> ErrorState(stringResource(R.string.error_title), Labels.message(state.loadError))
            else -> ScreenColumn(padding) { TargetsContent(state, actions) }
        }
    }
}

@Composable
private fun TargetsContent(s: TargetsUiState, a: TargetsActions) {
    SegmentedChoice(
        options = TargetMode.entries,
        selected = s.calorieMode,
        onSelect = a.onMode,
        label = { stringResource(if (it == TargetMode.AUTO) R.string.mode_auto else R.string.mode_manual) },
        modifier = Modifier.testTag("target_mode"),
    )

    Panel {
        val active = s.active
        if (active != null) {
            MetricDisplay(
                label = stringResource(R.string.label_daily_target),
                value = NumberText.display(active.calorieTarget, 0),
                unit = stringResource(R.string.unit_kcal),
                tag = stringResource(if (active.source == TargetSource.AUTO) R.string.tag_estimate else R.string.tag_manual),
                caption = stringResource(R.string.target_preview_caption),
                modifier = Modifier.testTag("metric_preview_target"),
            )
        } else {
            Text(stringResource(R.string.target_unavailable), style = MaterialTheme.typography.bodyLarge)
        }
        if (s.targetNeedsReview) Notice(stringResource(R.string.target_review), warning = true)
    }

    when (s.calorieMode) {
        TargetMode.AUTO -> AutomaticSection(s, a)
        TargetMode.MANUAL -> ManualSection(s, a)
    }

    ExerciseSection(s, a)
    MacroSection(s, a)

    PrimaryButton(
        text = stringResource(R.string.action_save_targets),
        onClick = a.onSave,
        enabled = s.canSave,
        loading = s.saving,
        modifier = Modifier.testTag("button_save_targets"),
    )
}

@Composable
private fun AutomaticSection(s: TargetsUiState, a: TargetsActions) {
    SectionHeader(stringResource(R.string.section_auto_estimate))
    val reason = s.autoUnavailable
    val auto = s.automatic
    if (reason != null || auto == null) {
        Notice(
            text = reason?.let { Labels.autoUnavailable(it) } ?: stringResource(R.string.target_unavailable),
            action = { TertiaryButton(stringResource(R.string.action_use_manual), { a.onMode(TargetMode.MANUAL) }) },
        )
        return
    }
    DetailRow(stringResource(R.string.label_bmr), Labels.kcal(auto.bmrKcal ?: 0.0), tag = stringResource(R.string.tag_estimate))
    RowDivider()
    DetailRow(stringResource(R.string.label_tdee), Labels.kcal(auto.tdeeKcal ?: 0.0), tag = stringResource(R.string.tag_estimate))
    RowDivider()
    s.activityMultiplier?.let { DetailRow(stringResource(R.string.label_multiplier), "× ${NumberText.display(it, 3)}") }
    RowDivider()
    DetailRow(stringResource(R.string.label_adjustment), adjustmentText(auto))

    if (s.goal == Goal.LOSE || s.goal == Goal.GAIN) {
        val default = s.defaultAdjustmentKcal?.let { NumberText.display(it, 0) }.orEmpty()
        NumberField(
            value = s.adjustment,
            onValueChange = a.onAdjustment,
            label = stringResource(if (s.goal == Goal.LOSE) R.string.field_deficit else R.string.field_surplus),
            unit = stringResource(R.string.unit_kcal),
            decimal = false,
            placeholder = default,
            supporting = stringResource(R.string.field_adjustment_help, default),
            error = s.errors[TargetField.ADJUSTMENT]?.let { Labels.fieldError(it, Labels.Subject.ADJUSTMENT) },
            modifier = Modifier.testTag("field_adjustment"),
        )
    }
    Explanation(auto, s)
}

@Composable
private fun adjustmentText(auto: CalorieTargetResult): String {
    val adj = auto.goalAdjustmentKcal ?: 0.0
    return if (adj == 0.0) stringResource(R.string.adjustment_none) else "${NumberText.signed(adj, 0)} ${stringResource(R.string.unit_kcal)}"
}

/** Expandable step-by-step breakdown built from the calculator's results (no recalculation). */
@Composable
private fun Explanation(auto: CalorieTargetResult, s: TargetsUiState) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val stateText = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    TertiaryButton(
        text = stringResource(if (expanded) R.string.action_hide_calculation else R.string.action_show_calculation),
        onClick = { expanded = !expanded },
        modifier = Modifier.semantics { role = Role.Button; stateDescription = stateText }.testTag("toggle_explanation"),
    )
    AnimatedVisibility(visible = expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(FitTrack.spacing.s), modifier = Modifier.testTag("explanation")) {
            val bmr = NumberText.display(auto.bmrKcal ?: 0.0, 0)
            val tdee = NumberText.display(auto.tdeeKcal ?: 0.0, 0)
            val multiplier = NumberText.display(s.activityMultiplier ?: 0.0, 3)
            Step(stringResource(R.string.explain_bmr, bmr))
            Step(stringResource(R.string.explain_tdee, tdee, bmr, multiplier))
            Step(stringResource(R.string.explain_adjustment, adjustmentText(auto)))
            Step(stringResource(R.string.explain_target, NumberText.display(auto.calorieTarget, 0)))
            Text(stringResource(R.string.explain_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Step(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun ManualSection(s: TargetsUiState, a: TargetsActions) {
    SectionHeader(stringResource(R.string.section_manual_target))
    NumberField(
        value = s.manualTarget,
        onValueChange = a.onManualTarget,
        label = stringResource(R.string.field_manual_target),
        unit = stringResource(R.string.unit_kcal),
        decimal = false,
        supporting = stringResource(R.string.field_manual_target_help),
        error = s.errors[TargetField.MANUAL_TARGET]?.let { Labels.fieldError(it, Labels.Subject.CALORIE_TARGET) },
        modifier = Modifier.testTag("field_manual_target"),
    )
    s.automatic?.let { auto ->
        Text(
            stringResource(R.string.manual_reference, NumberText.display(auto.tdeeKcal ?: 0.0, 0), NumberText.display(auto.calorieTarget, 0)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    s.autoUnavailable?.let { Text(Labels.autoUnavailable(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    SwitchRow(
        title = stringResource(R.string.field_excludes_exercise),
        description = stringResource(R.string.field_excludes_exercise_help),
        checked = s.excludesExercise,
        onCheckedChange = a.onExcludesExercise,
        modifier = Modifier.testTag("switch_excludes_exercise"),
    )
}

@Composable
private fun ExerciseSection(s: TargetsUiState, a: TargetsActions) {
    SectionHeader(stringResource(R.string.section_exercise_calories))
    Text(
        stringResource(if (s.calorieMode == TargetMode.AUTO) R.string.exercise_policy_auto else R.string.exercise_policy_manual),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SwitchRow(
        title = stringResource(R.string.field_add_back),
        description = stringResource(if (s.addBackEligible) R.string.field_add_back_help else R.string.field_add_back_unavailable),
        checked = s.addBack && s.addBackEligible,
        onCheckedChange = a.onAddBack,
        enabled = s.addBackEligible,
        modifier = Modifier.testTag("switch_add_back"),
    )
}

@Composable
private fun MacroSection(s: TargetsUiState, a: TargetsActions) {
    SectionHeader(stringResource(R.string.section_macros))
    Text(stringResource(R.string.macro_override_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val g = stringResource(R.string.unit_g)
    val m: MacroTargets? = s.macros
    @Composable
    fun field(label: Int, value: String, onChange: (String) -> Unit, auto: Double?, error: TargetField, tag: String) = NumberField(
        value = value,
        onValueChange = onChange,
        label = stringResource(label),
        unit = g,
        placeholder = auto?.let { NumberText.display(it, 0) },
        supporting = if (value.isBlank()) stringResource(R.string.macro_auto_hint) else stringResource(R.string.macro_custom_hint),
        error = s.errors[error]?.let { Labels.fieldError(it) },
        modifier = Modifier.testTag(tag),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(FitTrack.spacing.m)) {
        Column(Modifier.weight(1f)) { field(R.string.macro_protein, s.protein, a.onProtein, m?.proteinG, TargetField.PROTEIN, "field_protein") }
        Column(Modifier.weight(1f)) { field(R.string.macro_carbs, s.carbs, a.onCarbs, m?.carbsG, TargetField.CARBS, "field_carbs") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(FitTrack.spacing.m)) {
        Column(Modifier.weight(1f)) { field(R.string.macro_fat, s.fat, a.onFat, m?.fatG, TargetField.FAT, "field_fat") }
        Column(Modifier.weight(1f)) { field(R.string.macro_fibre, s.fibre, a.onFibre, m?.fibreG, TargetField.FIBRE, "field_fibre") }
    }
    TertiaryButton(stringResource(R.string.action_reset_macros), a.onResetMacros, modifier = Modifier.testTag("button_reset_macros"))
    if (m != null) {
        MacroBreakdown(m)
        s.macroEnergy?.let { e ->
            DetailRow(stringResource(R.string.macro_kcal_protein), Labels.kcal(e.proteinKcal))
            DetailRow(stringResource(R.string.macro_kcal_carbs), Labels.kcal(e.carbsKcal))
            DetailRow(stringResource(R.string.macro_kcal_fat), Labels.kcal(e.fatKcal))
            RowDivider()
            DetailRow(stringResource(R.string.macro_kcal_total), Labels.kcal(e.totalKcal), modifier = Modifier.testTag("macro_total_kcal"))
            Text(stringResource(R.string.macro_fibre_not_counted), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else if (s.errors.containsKey(TargetField.CARBS) || s.errors.containsKey(TargetField.PROTEIN)) {
        Notice(stringResource(R.string.err_macros_exceed), warning = true)
    }
}

@Preview(name = "Targets · auto · dark", showBackground = true, backgroundColor = 0xFF0F1113, heightDp = 1800)
@Composable
private fun TargetsPreview() = FitTrackTheme(darkTheme = true) {
    val auto = CalorieTargetResult(2308.6, TargetSource.AUTO, 1747.5, 2708.6, -400.0, emptyList())
    val macros = MacroTargets(140.4, 260.2, 64.1, 32.3, emptyMap(), emptyList())
    TargetsScreen(
        TargetsUiState(loading = false, goal = Goal.LOSE, automatic = auto, active = auto, macros = macros, macroEnergy = MacroEnergy.of(macros), activityMultiplier = 1.55, defaultAdjustmentKcal = 400.0),
        TargetsActions(), onBack = {},
    )
}

@Preview(name = "Targets · manual · light", showBackground = true, heightDp = 1600)
@Composable
private fun TargetsManualPreview() = FitTrackTheme(darkTheme = false) {
    val manual = CalorieTargetResult(2100.0, TargetSource.MANUAL, null, null, null, emptyList())
    TargetsScreen(
        TargetsUiState(loading = false, goal = Goal.MAINTAIN, calorieMode = TargetMode.MANUAL, manualTarget = "2100", active = manual,
            autoUnavailable = com.fittrack.app.domain.calc.AutoUnavailableReason.NO_APPLICABLE_EQUATION),
        TargetsActions(), onBack = {},
    )
}

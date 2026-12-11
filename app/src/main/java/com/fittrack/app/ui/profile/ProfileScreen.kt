package com.fittrack.app.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fittrack.app.R
import com.fittrack.app.domain.calc.CalorieTargetResult
import com.fittrack.app.domain.calc.EffectiveWeight
import com.fittrack.app.domain.calc.MacroTargets
import com.fittrack.app.domain.calc.TargetSource
import com.fittrack.app.domain.calc.WeightSource
import com.fittrack.app.domain.model.profile.ActivityLevel
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.settings.AppSettings
import com.fittrack.app.ui.app.LocalAppContainer
import com.fittrack.app.ui.app.ViewModelFactories
import com.fittrack.app.ui.common.Labels
import com.fittrack.app.ui.components.DetailRow
import com.fittrack.app.ui.components.ErrorState
import com.fittrack.app.ui.components.FtScaffold
import com.fittrack.app.ui.components.LoadingState
import com.fittrack.app.ui.components.MacroSegment
import com.fittrack.app.ui.components.MacroSplitBar
import com.fittrack.app.ui.components.MetricDisplay
import com.fittrack.app.ui.components.NavRow
import com.fittrack.app.ui.components.Notice
import com.fittrack.app.ui.components.Panel
import com.fittrack.app.ui.components.RowDivider
import com.fittrack.app.ui.components.ScreenColumn
import com.fittrack.app.ui.components.SectionHeader
import com.fittrack.app.ui.targets.MacroEnergy
import com.fittrack.app.ui.theme.FitTrack
import com.fittrack.app.ui.theme.FitTrackTheme
import java.time.Instant
import java.time.LocalDate

/** Where the profile screen can go. */
data class ProfileNavigation(
    val onEdit: () -> Unit,
    val onTargets: () -> Unit,
    val onWeight: () -> Unit,
    val onSettings: () -> Unit,
)

@Composable
fun ProfileRoute(nav: ProfileNavigation, onBack: (() -> Unit)?) {
    val container = LocalAppContainer.current
    val vm: ProfileOverviewViewModel = viewModel(factory = ViewModelFactories.profileOverview(container))
    val state by vm.state.collectAsStateWithLifecycle()
    ProfileScreen(state, nav, onBack, onRetry = vm::retry)
}

@Composable
fun ProfileScreen(state: ProfileOverviewUiState, nav: ProfileNavigation, onBack: (() -> Unit)?, onRetry: () -> Unit) {
    FtScaffold(title = stringResource(R.string.title_profile), onBack = onBack) { padding ->
        when (state) {
            ProfileOverviewUiState.Loading -> LoadingState(stringResource(R.string.state_loading))
            ProfileOverviewUiState.Missing -> ErrorState(stringResource(R.string.error_title), stringResource(R.string.msg_not_found))
            is ProfileOverviewUiState.Error -> ErrorState(
                stringResource(R.string.error_title), Labels.message(state.message),
                primaryLabel = stringResource(R.string.action_retry), onPrimary = onRetry,
            )
            is ProfileOverviewUiState.Ready -> ScreenColumn(padding, Modifier.testTag("profile_overview")) {
                ProfileContent(state.overview, nav)
            }
        }
    }
}

@Composable
private fun ProfileContent(o: ProfileOverview, nav: ProfileNavigation) {
    val p = o.profile
    val settings = o.settings
    Text(
        p.name ?: stringResource(R.string.profile_unnamed),
        style = MaterialTheme.typography.headlineSmall,
    )
    o.ageYears?.let { Text(pluralStringResource(R.plurals.profile_age, it, it), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }

    Panel {
        TargetSummary(o)
    }

    SectionHeader(stringResource(R.string.section_body))
    DetailRow(stringResource(R.string.field_height), Labels.height(p.heightCm, settings.heightUnit))
    RowDivider()
    DetailRow(
        stringResource(R.string.field_current_weight),
        Labels.weight(o.effectiveWeight.kg, settings.weightUnit),
        tag = stringResource(if (o.effectiveWeight.source == WeightSource.HISTORY) R.string.tag_measured else R.string.tag_starting),
    )
    o.effectiveWeight.measuredOn?.let {
        Text(stringResource(R.string.measured_on, Labels.date(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    RowDivider()
    DetailRow(stringResource(R.string.section_goal), Labels.goal(p.goal))
    p.goalWeightKg?.let {
        RowDivider()
        DetailRow(stringResource(R.string.field_goal_weight), Labels.weight(it, settings.weightUnit))
    }
    RowDivider()
    DetailRow(stringResource(R.string.section_activity), Labels.activity(p.activityLevel))

    SectionHeader(stringResource(R.string.section_energy))
    val auto = o.automatic
    if (auto != null) {
        DetailRow(stringResource(R.string.label_bmr), Labels.kcal(auto.bmrKcal ?: 0.0), tag = stringResource(R.string.tag_estimate))
        RowDivider()
        DetailRow(stringResource(R.string.label_tdee), Labels.kcal(auto.tdeeKcal ?: 0.0), tag = stringResource(R.string.tag_estimate))
    } else {
        o.automaticUnavailable?.let { Text(Labels.autoUnavailable(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }

    o.macros?.let { macros ->
        SectionHeader(stringResource(R.string.section_macros))
        MacroBreakdown(macros)
    }

    SectionHeader(stringResource(R.string.section_manage))
    NavRow(stringResource(R.string.nav_edit_profile), nav.onEdit, Modifier.testTag("nav_edit_profile"))
    RowDivider()
    NavRow(stringResource(R.string.nav_targets), nav.onTargets, Modifier.testTag("nav_targets"))
    RowDivider()
    NavRow(stringResource(R.string.nav_weight), nav.onWeight, Modifier.testTag("nav_weight"))
    RowDivider()
    NavRow(stringResource(R.string.nav_settings), nav.onSettings, Modifier.testTag("nav_settings"))
}

/** Calorie target block shared by the profile screen and the temporary home. */
@Composable
fun TargetSummary(o: ProfileOverview) {
    val active = o.active
    if (active == null) {
        Text(stringResource(R.string.target_unavailable), style = MaterialTheme.typography.bodyLarge)
        o.automaticUnavailable?.let { Text(Labels.autoUnavailable(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        return
    }
    MetricDisplay(
        label = stringResource(R.string.label_daily_target),
        value = com.fittrack.app.ui.common.NumberText.display(active.calorieTarget, 0),
        unit = stringResource(R.string.unit_kcal),
        tag = stringResource(if (active.source == TargetSource.AUTO) R.string.tag_estimate else R.string.tag_manual),
        caption = stringResource(if (active.source == TargetSource.AUTO) R.string.target_caption_auto else R.string.target_caption_manual),
        modifier = Modifier.testTag("metric_daily_target"),
    )
    if (o.targetNeedsReview) Notice(stringResource(R.string.target_review), warning = true)
    if (o.macrosIncompatible) Notice(stringResource(R.string.err_macros_exceed), warning = true)
}

@Composable
fun MacroBreakdown(m: MacroTargets) {
    val energy = MacroEnergy.of(m)
    val protein = stringResource(R.string.macro_protein)
    val carbs = stringResource(R.string.macro_carbs)
    val fat = stringResource(R.string.macro_fat)
    val segments = listOf(
        MacroSegment(protein, energy.proteinKcal, Labels.grams(m.proteinG), FitTrack.colors.protein),
        MacroSegment(carbs, energy.carbsKcal, Labels.grams(m.carbsG), FitTrack.colors.carbohydrate),
        MacroSegment(fat, energy.fatKcal, Labels.grams(m.fatG), FitTrack.colors.fat),
    )
    val summary = stringResource(
        R.string.macro_summary,
        Labels.grams(m.proteinG), Labels.grams(m.carbsG), Labels.grams(m.fatG), Labels.grams(m.fibreG),
    )
    MacroSplitBar(segments, summary)
    Row(horizontalArrangement = Arrangement.spacedBy(FitTrack.spacing.s)) {
        Text(stringResource(R.string.macro_fibre_line, Labels.grams(m.fibreG)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(stringResource(R.string.macro_planning_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

internal fun previewOverview(): ProfileOverview {
    val p = Profile(
        id = "p", name = "Ravi", birthDate = LocalDate.of(1996, 12, 11), sex = Sex.MALE, heightCm = 178.0, weightKg = 80.0,
        activityLevel = ActivityLevel.MODERATE, goal = Goal.LOSE, goalWeightKg = 72.0,
        createdAt = Instant.parse("2026-12-01T00:00:00Z"), updatedAt = Instant.parse("2026-12-01T00:00:00Z"),
    )
    val auto = CalorieTargetResult(2308.6, TargetSource.AUTO, 1747.5, 2708.6, -400.0, emptyList())
    val macros = MacroTargets(140.4, 260.2, 64.1, 32.3, emptyMap(), emptyList())
    return ProfileOverview(p, 30, EffectiveWeight(78.0, WeightSource.HISTORY, LocalDate.of(2026, 12, 10)), auto, null, auto, false, macros, false, AppSettings())
}

@Preview(name = "Profile · dark", showBackground = true, backgroundColor = 0xFF0F1113, heightDp = 1400)
@Composable
private fun ProfilePreviewDark() = FitTrackTheme(darkTheme = true) {
    ProfileScreen(ProfileOverviewUiState.Ready(previewOverview()), ProfileNavigation({}, {}, {}, {}), onBack = {}, onRetry = {})
}

@Preview(name = "Profile · light", showBackground = true, heightDp = 1400)
@Composable
private fun ProfilePreviewLight() = FitTrackTheme(darkTheme = false) {
    ProfileScreen(ProfileOverviewUiState.Ready(previewOverview()), ProfileNavigation({}, {}, {}, {}), onBack = {}, onRetry = {})
}

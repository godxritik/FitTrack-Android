package com.fittrack.app.ui.food

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.fittrack.app.ui.theme.FitTrack
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fittrack.app.R
import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.units.MeasurementUnit
import com.fittrack.app.ui.app.LocalAppContainer
import com.fittrack.app.ui.app.ViewModelFactories
import com.fittrack.app.ui.common.Labels
import com.fittrack.app.ui.common.MessageEffect
import com.fittrack.app.ui.common.NumberText
import com.fittrack.app.ui.components.ChoiceList
import com.fittrack.app.ui.components.DetailRow
import com.fittrack.app.ui.components.EmptyState
import com.fittrack.app.ui.components.ErrorState
import com.fittrack.app.ui.components.FtScaffold
import com.fittrack.app.ui.components.FtTextField
import com.fittrack.app.ui.components.LoadingState
import com.fittrack.app.ui.components.NavRow
import com.fittrack.app.ui.components.Notice
import com.fittrack.app.ui.components.NumberField
import com.fittrack.app.ui.components.Panel
import com.fittrack.app.ui.components.PrimaryButton
import com.fittrack.app.ui.components.RowDivider
import com.fittrack.app.ui.components.ScreenColumn
import com.fittrack.app.ui.components.SectionHeader
import com.fittrack.app.ui.components.SegmentedChoice
import com.fittrack.app.ui.components.TertiaryButton
import java.time.LocalDate

// ---------------------------------------------------------------- Food picker

@Composable
fun FoodPickerRoute(date: LocalDate, meal: Meal, onBack: () -> Unit, onCreateFood: () -> Unit, onLogged: () -> Unit) {
    val container = LocalAppContainer.current
    val vm: FoodPickerViewModel = viewModel(factory = ViewModelFactories.foodPicker(container, date, meal))
    val state by vm.state.collectAsStateWithLifecycle()
    val sheet by vm.flow.sheet.collectAsStateWithLifecycle()
    FoodPickerScreen(
        state, sheet, onBack, onCreateFood,
        onQuery = vm::setQuery,
        onSelect = vm::select,
        onToggleFavourite = vm::toggleFavourite,
        onMessageShown = vm::messageShown,
        onDraft = vm::onDraft,
        onDismissSheet = vm::dismissSheet,
        onConfirm = { vm.confirmSheet(onLogged) },
    )
}

@Composable
fun FoodPickerScreen(
    state: FoodPickerUiState,
    sheet: QuantitySheet?,
    onBack: () -> Unit,
    onCreateFood: () -> Unit,
    onQuery: (String) -> Unit,
    onSelect: (Food) -> Unit,
    onToggleFavourite: (Food) -> Unit,
    onMessageShown: () -> Unit,
    onDraft: (QuantityDraft) -> Unit,
    onDismissSheet: () -> Unit,
    onConfirm: () -> Unit,
) {
    val host = remember { SnackbarHostState() }
    MessageEffect(state.message, host, onMessageShown)
    FtScaffold(title = stringResource(R.string.title_food_picker), onBack = onBack, snackbarHostState = host) { padding ->
        ScreenColumn(padding) {
            when {
                state.loading -> LoadingState(stringResource(R.string.state_loading))
                state.loadError != null -> ErrorState(stringResource(R.string.error_title), Labels.message(state.loadError))
                state.libraryEmpty -> EmptyState(
                    stringResource(R.string.empty_library_title),
                    stringResource(R.string.empty_library_body),
                ) { PrimaryButton(stringResource(R.string.action_add_food), onCreateFood) }
                else -> {
                    FtTextField(value = state.query, onValueChange = onQuery, label = stringResource(R.string.field_search))
                    val browsing = state.query.isBlank()
                    if (browsing && state.favourites.isNotEmpty()) {
                        SectionHeader(stringResource(R.string.section_favourites))
                        state.favourites.forEach { FoodRow(it, true, onSelect, onToggleFavourite) }
                    }
                    if (browsing && state.frequent.isNotEmpty()) {
                        SectionHeader(stringResource(R.string.section_frequent))
                        state.frequent.forEach { FoodRow(it, it.id in state.favouriteIds, onSelect, onToggleFavourite) }
                    }
                    SectionHeader(stringResource(R.string.section_results))
                    if (state.results.isEmpty()) {
                        EmptyState(stringResource(R.string.empty_search_title), stringResource(R.string.empty_search_body))
                    } else {
                        state.results.forEach { FoodRow(it, it.id in state.favouriteIds, onSelect, onToggleFavourite) }
                    }
                    TertiaryButton(stringResource(R.string.action_add_food), onCreateFood)
                }
            }
        }
    }
    sheet?.let {
        QuantitySheetDialog(it, onDraft, onDismissSheet, onConfirm)
    }
}

@Composable
private fun FoodRow(food: Food, isFavourite: Boolean, onSelect: (Food) -> Unit, onToggleFavourite: (Food) -> Unit) {
    NavRow(
        title = food.name,
        onClick = { onSelect(food) },
        subtitle = food.alternativeNames.takeIf { it.isNotEmpty() }?.joinToString(", "),
    )
    Row {
        TertiaryButton(
            stringResource(if (isFavourite) R.string.action_favourite_on else R.string.action_favourite_off),
            { onToggleFavourite(food) },
        )
    }
    RowDivider()
}

// ---------------------------------------------------------------- Quantity sheet

/**
 * Asks for quantity and unit (never prefilled), then only the extra detail the chosen unit needs.
 * The preview is the value that would be saved.
 */
@Composable
fun QuantitySheetDialog(
    sheet: QuantitySheet,
    onDraft: (QuantityDraft) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val draft = sheet.draft
    val states = sheet.target.states
    val blocked = sheet.check as? DraftCheck.Blocked
    val ready = sheet.check as? DraftCheck.Ready
    AlertDialog(
        onDismissRequest = { if (!sheet.saving) onDismiss() },
        title = { Text(sheet.target.foodName) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.sheet_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (states.size > 1) {
                    ChoiceList(
                        options = states.map { it.preparation }.distinct(),
                        selected = draft.preparation,
                        onSelect = { onDraft(draft.copy(preparation = it)) },
                        label = { Labels.preparation(it) },
                    )
                    if (draft.preparation == Preparation.OTHER) {
                        FtTextField(
                            value = draft.otherLabel,
                            onValueChange = { onDraft(draft.copy(otherLabel = it)) },
                            label = stringResource(R.string.field_other_preparation),
                        )
                    }
                }
                NumberField(
                    value = draft.quantity,
                    onValueChange = { onDraft(draft.copy(quantity = NumberText.sanitize(it))) },
                    label = stringResource(R.string.field_quantity),
                )
                ChoiceList(
                    options = sheet.options,
                    selected = sheet.options.firstOrNull { it.unit == draft.unit },
                    onSelect = { onDraft(draft.copy(unit = it.unit)) },
                    label = { it.label ?: Labels.unit(it.unit) },
                )
                if (draft.unit == MeasurementUnit.CUSTOM) {
                    FtTextField(
                        value = draft.unitLabel,
                        onValueChange = { onDraft(draft.copy(unitLabel = it)) },
                        label = stringResource(R.string.field_unit_label),
                    )
                }
                if (blocked?.missing == MissingInput.DENSITY || draft.density.isNotBlank()) {
                    NumberField(
                        value = draft.density,
                        onValueChange = { onDraft(draft.copy(density = NumberText.sanitize(it))) },
                        label = stringResource(R.string.field_density),
                    )
                }
                if (blocked?.missing == MissingInput.SERVING_WEIGHT || draft.servingGrams.isNotBlank()) {
                    NumberField(
                        value = draft.servingGrams,
                        onValueChange = { onDraft(draft.copy(servingGrams = NumberText.sanitize(it))) },
                        label = stringResource(R.string.field_grams_per_unit),
                    )
                }
                if (draft.density.isNotBlank() || draft.servingGrams.isNotBlank() || blocked?.missing == MissingInput.DENSITY || blocked?.missing == MissingInput.SERVING_WEIGHT) {
                    RememberRow(checked = draft.remember, onChange = { onDraft(draft.copy(remember = it)) })
                }
                SegmentedChoice(
                    options = Meal.entries,
                    selected = draft.meal,
                    onSelect = { onDraft(draft.copy(meal = it)) },
                    label = { Labels.meal(it) },
                )
                FtTextField(
                    value = draft.notes,
                    onValueChange = { onDraft(draft.copy(notes = it)) },
                    label = stringResource(R.string.field_notes),
                )
                blocked?.let {
                    Notice(
                        if (it.missing != null) Labels.missingInput(it.missing, draft.unit) else stringResource(R.string.sheet_blocked),
                    )
                }
                ready?.let { PreviewBlock(it.entry) }
                sheet.message?.let { Notice(Labels.message(it), warning = true) }
            }
        },
        confirmButton = {
            PrimaryButton(
                stringResource(if (sheet.target.editing) R.string.action_save_entry else R.string.action_log),
                onConfirm,
                enabled = ready != null && !sheet.saving,
                loading = sheet.saving,
            )
        },
        dismissButton = {
            TertiaryButton(stringResource(R.string.action_cancel), onDismiss, enabled = !sheet.saving)
        },
    )
}

@Composable
private fun PreviewBlock(entry: FoodLogEntry) {
    Panel {
        SectionHeader(stringResource(R.string.sheet_preview))
        Text(
            stringResource(R.string.sheet_amount, Labels.grams(entry.resolvedGrams)),
            style = MaterialTheme.typography.bodyMedium,
        )
        NutrientId.entries.forEach { id ->
            entry.nutrients.knownAmount(id)?.let { value ->
                DetailRow(Labels.nutrient(id), "${NumberText.display(value, 1)} ${unitText(id.unit)}")
            }
        }
    }
}

@Composable
private fun RememberRow(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(Modifier.padding(start = FitTrack.spacing.s)) {
            Text(stringResource(R.string.remember_conversion), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.remember_conversion_help),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

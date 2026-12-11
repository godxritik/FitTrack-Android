package com.fittrack.app.ui.food

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fittrack.app.R
import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.food.FoodCategory
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientUnit
import com.fittrack.app.domain.units.MeasurementUnit
import com.fittrack.app.ui.app.LocalAppContainer
import com.fittrack.app.ui.app.ViewModelFactories
import com.fittrack.app.ui.common.FieldError
import com.fittrack.app.ui.common.Labels
import com.fittrack.app.ui.common.MessageEffect
import com.fittrack.app.ui.common.UserMessage
import com.fittrack.app.ui.components.ChoiceList
import com.fittrack.app.ui.components.ConfirmDialog
import com.fittrack.app.ui.components.EmptyState
import com.fittrack.app.ui.components.ErrorState
import com.fittrack.app.ui.components.FtScaffold
import com.fittrack.app.ui.components.FtTextField
import com.fittrack.app.ui.components.LoadingState
import com.fittrack.app.ui.components.NavRow
import com.fittrack.app.ui.components.NumberField
import com.fittrack.app.ui.components.Panel
import com.fittrack.app.ui.components.PrimaryButton
import com.fittrack.app.ui.components.RowDivider
import com.fittrack.app.ui.components.ScreenColumn
import com.fittrack.app.ui.components.SecondaryButton
import com.fittrack.app.ui.components.SectionHeader
import com.fittrack.app.ui.components.TertiaryButton

// ---------------------------------------------------------------- Library

@Composable
fun FoodLibraryRoute(onBack: (() -> Unit)?, onAdd: () -> Unit, onEdit: (String) -> Unit) {
    val container = LocalAppContainer.current
    val vm: FoodLibraryViewModel = viewModel(factory = ViewModelFactories.foodLibrary(container))
    val state by vm.state.collectAsStateWithLifecycle()
    FoodLibraryScreen(
        state, onBack, onAdd, onEdit,
        onQuery = vm::setQuery,
        onToggleFavourite = vm::toggleFavourite,
        onRequestDelete = vm::requestDelete,
        onCancelDelete = vm::cancelDelete,
        onConfirmDelete = vm::confirmDelete,
        onMessageShown = vm::messageShown,
    )
}

@Composable
fun FoodLibraryScreen(
    state: FoodLibraryUiState,
    onBack: (() -> Unit)?,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onQuery: (String) -> Unit,
    onToggleFavourite: (Food) -> Unit,
    onRequestDelete: (Food) -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val host = remember { SnackbarHostState() }
    MessageEffect(state.message, host, onMessageShown)
    FtScaffold(title = stringResource(R.string.title_food_library), onBack = onBack, snackbarHostState = host) { padding ->
        ScreenColumn(padding) {
            when {
                state.loading -> LoadingState(stringResource(R.string.state_loading))
                state.loadError != null -> ErrorState(stringResource(R.string.error_title), Labels.message(state.loadError))
                state.totalCount == 0 -> EmptyState(
                    stringResource(R.string.empty_library_title),
                    stringResource(R.string.empty_library_body),
                ) { PrimaryButton(stringResource(R.string.action_add_food), onAdd) }
                else -> {
                    FtTextField(
                        value = state.query,
                        onValueChange = onQuery,
                        label = stringResource(R.string.field_search),
                    )
                    PrimaryButton(stringResource(R.string.action_add_food), onAdd)
                    if (state.foods.isEmpty()) {
                        EmptyState(stringResource(R.string.empty_search_title), stringResource(R.string.empty_search_body))
                    } else {
                        SectionHeader(stringResource(R.string.section_results))
                        state.foods.forEach { food ->
                            val isFavourite = food.id in state.favouriteIds
                            NavRow(
                                title = food.name,
                                onClick = { onEdit(food.id) },
                                subtitle = food.alternativeNames.takeIf { it.isNotEmpty() }?.joinToString(", "),
                            )
                            Row {
                                TertiaryButton(
                                    stringResource(if (isFavourite) R.string.action_favourite_on else R.string.action_favourite_off),
                                    { onToggleFavourite(food) },
                                )
                                TertiaryButton(stringResource(R.string.action_delete), { onRequestDelete(food) })
                            }
                            RowDivider()
                        }
                    }
                }
            }
        }
    }
    state.pendingDelete?.let {
        ConfirmDialog(
            title = stringResource(R.string.food_delete_title),
            text = stringResource(R.string.food_delete_text),
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = onConfirmDelete,
            onDismiss = onCancelDelete,
            destructive = true,
        )
    }
}

// ---------------------------------------------------------------- Editor

@Composable
fun FoodEditorRoute(foodId: String?, onBack: (() -> Unit)?, onSaved: () -> Unit) {
    val container = LocalAppContainer.current
    val vm: FoodEditorViewModel = viewModel(factory = ViewModelFactories.foodEditor(container, foodId))
    val state by vm.state.collectAsStateWithLifecycle()
    FoodEditorScreen(
        state, onBack, onSaved,
        onName = vm::setName,
        onAlternatives = vm::setAlternatives,
        onCategory = vm::setCategory,
        onAddState = vm::addState,
        onRemoveState = vm::removeState,
        onPreparation = vm::setPreparation,
        onOtherLabel = vm::setOtherLabel,
        onValue = vm::setValue,
        onDensity = vm::setDensity,
        onAddServing = vm::addServing,
        onRemoveServing = vm::removeServing,
        onNextServingUnit = vm::nextServingUnit,
        onServingLabel = vm::setServingLabel,
        onServingGrams = vm::setServingGrams,
        onSave = vm::save,
        onMessageShown = vm::messageShown,
    )
}

@Composable
fun FoodEditorScreen(
    state: FoodEditorUiState,
    onBack: (() -> Unit)?,
    onSaved: () -> Unit,
    onName: (String) -> Unit,
    onAlternatives: (String) -> Unit,
    onCategory: (FoodCategory) -> Unit,
    onAddState: () -> Unit,
    onRemoveState: (String) -> Unit,
    onPreparation: (String, Preparation) -> Unit,
    onOtherLabel: (String, String) -> Unit,
    onValue: (String, NutrientId, String) -> Unit,
    onDensity: (String, String) -> Unit,
    onAddServing: (String) -> Unit,
    onRemoveServing: (String, String) -> Unit,
    onNextServingUnit: (String, String) -> Unit,
    onServingLabel: (String, String, String) -> Unit,
    onServingGrams: (String, String, String) -> Unit,
    onSave: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val host = remember { SnackbarHostState() }
    MessageEffect(state.message, host, onMessageShown)
    LaunchedEffect(state.saved) { if (state.saved) onSaved() }
    FtScaffold(
        title = stringResource(if (state.isNew) R.string.title_food_new else R.string.title_food_edit),
        onBack = onBack,
        snackbarHostState = host,
    ) { padding ->
        ScreenColumn(padding) {
            when {
                state.loading -> LoadingState(stringResource(R.string.state_loading))
                state.loadError != null -> ErrorState(stringResource(R.string.error_title), Labels.message(state.loadError))
                else -> {
                    FtTextField(
                        value = state.name,
                        onValueChange = onName,
                        label = stringResource(R.string.field_food_name),
                        error = if ("name" in state.invalid) stringResource(R.string.err_required) else null,
                    )
                    FtTextField(
                        value = state.alternatives,
                        onValueChange = onAlternatives,
                        label = stringResource(R.string.field_other_names),
                        supporting = stringResource(R.string.food_alt_names_help),
                    )

                    SectionHeader(stringResource(R.string.field_category))
                    Panel {
                        ChoiceList(
                            options = FoodCategory.entries,
                            selected = state.category,
                            onSelect = onCategory,
                            label = { Labels.category(it) },
                        )
                    }
                    state.states.forEachIndexed { index, st ->
                        SectionHeader(stringResource(R.string.section_preparations) + " ${index + 1}")
                        Panel {
                            ChoiceList(
                                options = Preparation.entries,
                                selected = st.preparation,
                                onSelect = { onPreparation(st.key, it) },
                                label = { Labels.preparation(it) },
                            )
                            if (st.preparation == Preparation.OTHER) {
                                FtTextField(
                                    value = st.otherLabel,
                                    onValueChange = { onOtherLabel(st.key, it) },
                                    label = stringResource(R.string.field_other_preparation),
                                )
                            }
                            Text(
                                stringResource(R.string.food_values_help),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(stringResource(R.string.section_nutrition_per_100g), style = MaterialTheme.typography.labelLarge)
                            NutrientId.entries.forEach { nutrient ->
                                NumberField(
                                    value = st.values[nutrient].orEmpty(),
                                    onValueChange = { onValue(st.key, nutrient, it) },
                                    label = Labels.nutrient(nutrient),
                                    unit = unitText(nutrient.unit),
                                    error = if ("value:${st.key}:${nutrient.name}" in state.invalid) {
                                        Labels.fieldError(FieldError.NOT_A_NUMBER)
                                    } else {
                                        null
                                    },
                                )
                            }
                            NumberField(
                                value = st.density,
                                onValueChange = { onDensity(st.key, it) },
                                label = stringResource(R.string.field_density),
                                error = if ("density:${st.key}" in state.invalid) Labels.fieldError(FieldError.NOT_A_NUMBER) else null,
                            )
                            Text(
                                stringResource(R.string.section_serving_help),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            st.servings.forEach { sv ->
                                TertiaryButton(
                                    stringResource(R.string.field_serving_unit, Labels.unit(sv.unit)),
                                    { onNextServingUnit(st.key, sv.key) },
                                )
                                if (sv.unit == MeasurementUnit.CUSTOM) {
                                    FtTextField(
                                        value = sv.label,
                                        onValueChange = { onServingLabel(st.key, sv.key, it) },
                                        label = stringResource(R.string.field_unit_label),
                                    )
                                }
                                NumberField(
                                    value = sv.grams,
                                    onValueChange = { onServingGrams(st.key, sv.key, it) },
                                    label = stringResource(R.string.field_grams_per_unit),
                                    error = if ("grams:${sv.key}" in state.invalid) Labels.fieldError(FieldError.NOT_A_NUMBER) else null,
                                )
                                TertiaryButton(stringResource(R.string.action_remove_serving), { onRemoveServing(st.key, sv.key) })
                            }
                            SecondaryButton(stringResource(R.string.action_add_serving), { onAddServing(st.key) })
                            if (state.states.size > 1) {
                                TertiaryButton(stringResource(R.string.action_remove_state), { onRemoveState(st.key) })
                            }
                        }
                    }
                    SecondaryButton(stringResource(R.string.action_add_state), onAddState)
                    PrimaryButton(
                        stringResource(R.string.action_save),
                        onSave,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.saving,
                        loading = state.saving,
                    )
                }
            }
        }
    }
}

@Composable
internal fun unitText(unit: NutrientUnit): String = stringResource(
    when (unit) {
        NutrientUnit.KCAL -> R.string.unit_kcal
        NutrientUnit.GRAM -> R.string.unit_g
        NutrientUnit.MILLIGRAM -> R.string.unit_mg
    },
)


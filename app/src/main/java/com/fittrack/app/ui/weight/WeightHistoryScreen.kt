package com.fittrack.app.ui.weight

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fittrack.app.R
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.ui.app.LocalAppContainer
import com.fittrack.app.ui.app.ViewModelFactories
import com.fittrack.app.ui.common.Labels
import com.fittrack.app.ui.common.MessageEffect
import com.fittrack.app.ui.components.ConfirmDialog
import com.fittrack.app.ui.components.DateField
import com.fittrack.app.ui.components.EmptyState
import com.fittrack.app.ui.components.ErrorState
import com.fittrack.app.ui.components.FtScaffold
import com.fittrack.app.ui.components.InfoTag
import com.fittrack.app.ui.components.LoadingState
import com.fittrack.app.ui.components.MetricDisplay
import com.fittrack.app.ui.components.NumberField
import com.fittrack.app.ui.components.Panel
import com.fittrack.app.ui.components.PrimaryButton
import com.fittrack.app.ui.components.RowDivider
import com.fittrack.app.ui.components.ScreenColumn
import com.fittrack.app.ui.components.SectionHeader
import com.fittrack.app.ui.theme.FitTrack
import com.fittrack.app.ui.theme.FitTrackTheme
import com.fittrack.app.ui.theme.NumericBody
import com.fittrack.app.ui.common.NumberText
import com.fittrack.app.domain.units.BodyMeasurements
import java.time.LocalDate

@Composable
fun WeightHistoryRoute(onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val vm: WeightHistoryViewModel = viewModel(factory = ViewModelFactories.weightHistory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    WeightHistoryScreen(
        state,
        WeightActions(
            onAdd = vm::startAdd, onEdit = vm::startEdit, onEditorDate = vm::onEditorDate, onEditorText = vm::onEditorText,
            onSaveEditor = vm::saveEditor, onCancelEditor = vm::cancelEditor, onRequestDelete = vm::requestDelete,
            onConfirmDelete = vm::confirmDelete, onCancelDelete = vm::cancelDelete, onRetry = vm::retry, onMessageShown = vm::onMessageShown,
        ),
        onBack = onBack,
    )
}

data class WeightActions(
    val onAdd: () -> Unit = {},
    val onEdit: (String) -> Unit = {},
    val onEditorDate: (LocalDate) -> Unit = {},
    val onEditorText: (String) -> Unit = {},
    val onSaveEditor: () -> Unit = {},
    val onCancelEditor: () -> Unit = {},
    val onRequestDelete: (String) -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onCancelDelete: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Composable
fun WeightHistoryScreen(state: WeightHistoryUiState, actions: WeightActions, onBack: () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    MessageEffect(state.message, snackbar, actions.onMessageShown)
    FtScaffold(title = stringResource(R.string.title_weight), onBack = onBack, snackbarHostState = snackbar, modifier = Modifier.testTag("screen_weight")) { padding ->
        when {
            state.loading -> LoadingState(stringResource(R.string.state_loading))
            state.loadError != null -> ErrorState(
                stringResource(R.string.error_title), Labels.message(state.loadError),
                primaryLabel = stringResource(R.string.action_retry), onPrimary = actions.onRetry,
            )
            else -> ScreenColumn(padding) { WeightContent(state, actions) }
        }
    }
    state.editor?.let { editor -> state.today?.let { WeightEditorDialog(editor, state.unit, it, actions) } }
    state.pendingDelete?.let { row ->
        ConfirmDialog(
            title = stringResource(R.string.delete_weight_title),
            text = stringResource(R.string.delete_weight_text, Labels.weight(row.weightKg, state.unit), Labels.date(row.date)),
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = actions.onConfirmDelete,
            onDismiss = actions.onCancelDelete,
            destructive = true,
            busy = state.deleting,
        )
    }
}

@Composable
private fun WeightContent(s: WeightHistoryUiState, a: WeightActions) {
    Panel {
        s.currentKg?.let { kg ->
            MetricDisplay(
                label = stringResource(R.string.label_current_weight),
                value = NumberText.display(BodyMeasurements.fromKg(kg, s.unit), 1),
                unit = Labels.weightUnit(s.unit),
                tag = stringResource(if (s.currentFromBaseline) R.string.tag_starting else R.string.tag_measured),
                modifier = Modifier.testTag("metric_current_weight"),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(FitTrack.spacing.xl)) {
            s.startingKg?.let { MetricDisplay(stringResource(R.string.label_starting_weight), NumberText.display(BodyMeasurements.fromKg(it, s.unit), 1), unit = Labels.weightUnit(s.unit), large = false) }
            s.changeKg?.let { MetricDisplay(stringResource(R.string.label_change), NumberText.signed(BodyMeasurements.fromKg(it, s.unit), 1), unit = Labels.weightUnit(s.unit), large = false, modifier = Modifier.testTag("metric_change")) }
        }
        s.targetKg?.let { Text(stringResource(R.string.label_target_weight_value, Labels.weight(it, s.unit)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    PrimaryButton(stringResource(R.string.action_add_weight), a.onAdd, modifier = Modifier.testTag("button_add_weight"))
    SectionHeader(stringResource(R.string.section_history))
    if (s.rows.isEmpty()) {
        EmptyState(stringResource(R.string.weight_empty_title), stringResource(R.string.weight_empty_body))
    } else {
        Column(Modifier.testTag("weight_list")) {
            s.rows.forEachIndexed { index, row ->
                if (index > 0) RowDivider()
                WeightRowItem(row, s.unit, onClick = { a.onEdit(row.id) })
            }
        }
        Text(stringResource(R.string.weight_policy_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WeightRowItem(row: WeightRow, unit: WeightUnit, onClick: () -> Unit) {
    val editLabel = stringResource(R.string.action_edit)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = FitTrack.spacing.row)
            .clickable(role = Role.Button, onClickLabel = editLabel, onClick = onClick)
            .padding(vertical = FitTrack.spacing.s)
            .testTag("weight_row_${row.date}"),
    ) {
        Text(Labels.date(row.date), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(Labels.weight(row.weightKg, unit), style = NumericBody)
    }
}

@Composable
private fun WeightEditorDialog(editor: WeightEditor, unit: WeightUnit, today: LocalDate, a: WeightActions) {
    AlertDialog(
        onDismissRequest = a.onCancelEditor,
        title = { Text(stringResource(if (editor.isNew) R.string.add_weight_title else R.string.edit_weight_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FitTrack.spacing.m)) {
                DateField(
                    value = editor.date, onValueChange = a.onEditorDate, label = stringResource(R.string.field_date), latest = today,
                    error = editor.dateError?.let { Labels.fieldError(it) },
                    modifier = Modifier.testTag("field_weight_date"),
                )
                NumberField(
                    value = editor.text, onValueChange = a.onEditorText, label = stringResource(R.string.field_weight),
                    unit = Labels.weightUnit(unit), imeAction = ImeAction.Done, onDone = a.onSaveEditor,
                    error = editor.weightError?.let { Labels.fieldError(it, Labels.Subject.WEIGHT) },
                    modifier = Modifier.testTag("field_weight_value"),
                )
                if (!editor.isNew) {
                    val id = editor.editingId
                    TextButton(onClick = { id?.let(a.onRequestDelete) }, enabled = !editor.saving, modifier = Modifier.testTag("button_delete_weight")) {
                        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = a.onSaveEditor, enabled = !editor.saving, modifier = Modifier.testTag("button_save_weight")) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = a.onCancelEditor, enabled = !editor.saving) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Preview(name = "Weight · dark", showBackground = true, backgroundColor = 0xFF0F1113)
@Composable
private fun WeightPreview() = FitTrackTheme(darkTheme = true) {
    val rows = listOf(
        WeightRow("b", LocalDate.of(2026, 12, 10), 78.0),
        WeightRow("a", LocalDate.of(2026, 12, 1), 80.0),
    )
    WeightHistoryScreen(
        WeightHistoryUiState(loading = false, rows = rows, currentKg = 78.0, startingKg = 80.0, changeKg = -2.0, targetKg = 72.0, today = LocalDate.of(2026, 12, 11)),
        WeightActions(), onBack = {},
    )
}

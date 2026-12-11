package com.fittrack.app.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fittrack.app.R
import com.fittrack.app.domain.calc.CompendiumMet
import com.fittrack.app.domain.calc.WorkoutTotals
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.model.workout.BodyPart
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.CompendiumActivity
import com.fittrack.app.domain.model.workout.DurationSource
import com.fittrack.app.domain.model.workout.EquipmentType
import com.fittrack.app.domain.model.workout.Exercise
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.Intensity
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.model.workout.WorkoutSet
import com.fittrack.app.ui.app.LocalAppContainer
import com.fittrack.app.ui.app.ViewModelFactories
import com.fittrack.app.ui.common.Labels
import com.fittrack.app.ui.common.MessageEffect
import com.fittrack.app.ui.common.NumberText
import com.fittrack.app.ui.components.ChoiceList
import com.fittrack.app.ui.components.ConfirmDialog
import com.fittrack.app.ui.components.DetailRow
import com.fittrack.app.ui.components.EmptyState
import com.fittrack.app.ui.components.ErrorState
import com.fittrack.app.ui.components.FtScaffold
import com.fittrack.app.ui.components.FtTextField
import com.fittrack.app.ui.components.LoadingState
import com.fittrack.app.ui.components.NavRow
import com.fittrack.app.ui.components.NumberField
import com.fittrack.app.ui.components.Notice
import com.fittrack.app.ui.components.Panel
import com.fittrack.app.ui.components.PrimaryButton
import com.fittrack.app.ui.components.RowDivider
import com.fittrack.app.ui.components.ScreenColumn
import com.fittrack.app.ui.components.SecondaryButton
import com.fittrack.app.ui.components.SectionHeader
import com.fittrack.app.ui.components.SegmentedChoice
import com.fittrack.app.ui.components.TertiaryButton
import com.fittrack.app.ui.theme.FitTrack
import java.time.LocalDate

// ---------------------------------------------------------------- Workout tab (day and history)

@Composable
fun WorkoutLogRoute(onAdd: (LocalDate) -> Unit, onEdit: (LocalDate, String) -> Unit) {
    val container = LocalAppContainer.current
    val vm: WorkoutLogViewModel = viewModel(factory = ViewModelFactories.workoutLog(container))
    val state by vm.state.collectAsStateWithLifecycle()
    WorkoutLogScreen(
        state = state,
        onAdd = { onAdd(state.date) },
        onEdit = { onEdit(state.date, it.id) },
        onPrevious = { vm.shiftDay(-1) },
        onNext = { vm.shiftDay(1) },
        onToday = vm::goToday,
        onRequestDelete = vm::requestDelete,
        onCancelDelete = vm::cancelDelete,
        onConfirmDelete = vm::confirmDelete,
        onMessageShown = vm::messageShown,
    )
}

@Composable
fun WorkoutLogScreen(
    state: WorkoutDayUiState,
    onAdd: () -> Unit,
    onEdit: (WorkoutEntry) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onRequestDelete: (WorkoutEntry) -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val host = remember { SnackbarHostState() }
    MessageEffect(state.message, host, onMessageShown)
    FtScaffold(
        title = stringResource(R.string.title_workout),
        snackbarHostState = host,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(painterResource(R.drawable.ic_fitness), contentDescription = null) },
                text = { Text(stringResource(R.string.action_add_exercise)) },
            )
        },
    ) { padding ->
        ScreenColumn(padding) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TertiaryButton(stringResource(R.string.action_previous_day), onPrevious)
                Text(Labels.date(state.date), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TertiaryButton(stringResource(R.string.action_next_day), onNext)
            }
            if (!state.isToday) TertiaryButton(stringResource(R.string.action_today), onToday)
            when {
                state.loading -> LoadingState(stringResource(R.string.state_loading))
                state.loadError != null -> ErrorState(stringResource(R.string.error_title), Labels.message(state.loadError))
                else -> {
                    SummaryPanel(state.totals, state.mode)
                    SectionHeader(stringResource(R.string.workout_today))
                    if (state.entries.isEmpty()) {
                        EmptyState(stringResource(R.string.dash_no_workouts), stringResource(R.string.workout_empty_body))
                    }
                    state.entries.forEach { entry ->
                        BlockRow(entry, onEdit = { onEdit(entry) }, onDelete = { onRequestDelete(entry) })
                    }
                    SectionHeader(stringResource(R.string.workout_history))
                    if (state.history.isEmpty()) {
                        Text(stringResource(R.string.workout_history_empty), style = MaterialTheme.typography.bodyMedium)
                    }
                    state.history.forEach { day ->
                        Text(Labels.date(day.date), style = MaterialTheme.typography.titleSmall)
                        day.exercises.forEach { ex ->
                            val volume = ex.volumeKg?.let { " · " + stringResource(R.string.workout_volume_value, NumberText.display(it, 0)) } ?: ""
                            val best = ex.bestLoadKg?.let { " · " + stringResource(R.string.workout_best_value, NumberText.display(it, 1)) } ?: ""
                            Text(
                                "${ex.name} · ${stringResource(R.string.workout_sets_count, ex.sets)}$volume$best",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(FitTrack.spacing.s))
                    }
                    Spacer(Modifier.height(FitTrack.spacing.row * 2))
                }
            }
        }
    }
    state.pendingDelete?.let {
        ConfirmDialog(
            title = stringResource(R.string.workout_entry_delete_title),
            text = stringResource(R.string.workout_entry_delete_text),
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = onConfirmDelete,
            onDismiss = onCancelDelete,
            destructive = true,
        )
    }
}

@Composable
private fun SummaryPanel(totals: WorkoutTotals, mode: CalorieMode) {
    Panel {
        DetailRow(stringResource(R.string.dash_exercises_completed), totals.entryCount.toString())
        if (totals.entryCount > 0) {
            val duration = NumberText.display(totals.durationMin, 0) + " " + stringResource(R.string.unit_min)
            DetailRow(
                stringResource(R.string.dash_workout_duration),
                if (totals.estimatedDurationEntries > 0) "$duration · ${stringResource(R.string.dash_duration_estimated)}" else duration,
            )
        }
        DetailRow(stringResource(R.string.workout_gross), "${NumberText.display(totals.grossKcal, 0)} ${stringResource(R.string.unit_kcal)}")
        DetailRow(stringResource(R.string.workout_net), "${NumberText.display(totals.netKcal, 0)} ${stringResource(R.string.unit_kcal)}")
        Text(
            stringResource(if (mode == CalorieMode.NET) R.string.workout_mode_net_note else R.string.workout_mode_gross_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BlockRow(entry: WorkoutEntry, onEdit: () -> Unit, onDelete: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(entry.exercise.name, style = MaterialTheme.typography.bodyLarge)
        Text(setsSummary(entry), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val calories = entry.calories
        if (calories == null) {
            Text(stringResource(R.string.workout_no_estimate), style = MaterialTheme.typography.bodySmall)
        } else {
            val source = stringResource(
                if (calories.durationSource == DurationSource.MEASURED) R.string.workout_measured else R.string.workout_estimated,
            )
            Text(
                "${stringResource(R.string.workout_gross)} ${NumberText.display(calories.grossKcal, 0)} · " +
                    "${stringResource(R.string.workout_net)} ${NumberText.display(calories.netKcal, 0)} " +
                    "${stringResource(R.string.unit_kcal)} · ${NumberText.display(calories.durationHours * 60, 0)} ${stringResource(R.string.unit_min)} ($source)",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row {
            TertiaryButton(stringResource(R.string.action_edit), onEdit)
            TertiaryButton(stringResource(R.string.action_delete), onDelete)
        }
    }
    RowDivider()
}

/** Short description of one block: reps × weight per set, or duration/distance/speed for cardio. */
@Composable
private fun setsSummary(entry: WorkoutEntry): String {
    if (entry.exercise.category == ExerciseCategory.CARDIO) {
        val set = entry.sets.firstOrNull() ?: return stringResource(R.string.state_not_set)
        return stringResource(
            R.string.workout_cardio_line,
            set.durationMin?.let { NumberText.display(it, 1) } ?: stringResource(R.string.state_not_set),
            set.distanceKm?.let { NumberText.display(it, 2) } ?: stringResource(R.string.state_not_set),
            set.speedKmh?.let { NumberText.display(it, 1) } ?: stringResource(R.string.state_not_set),
        )
    }
    if (entry.sets.isEmpty()) return stringResource(R.string.state_not_set)
    return entry.sets.map { setLine(it) }.joinToString("  ·  ")
}

@Composable
private fun setLine(set: WorkoutSet): String {
    val reps = set.reps?.toString() ?: stringResource(R.string.state_not_set)
    val kg = set.weight ?: return stringResource(R.string.workout_set_reps, reps)
    val unit = set.weightUnit ?: WeightUnit.KG
    return stringResource(R.string.workout_set_line, reps, NumberText.display(kg, 1), Labels.weightUnit(unit))
}

// ---------------------------------------------------------------- Exercise picker

@Composable
fun ExercisePickerRoute(
    onBack: () -> Unit,
    onNew: () -> Unit,
    onEdit: (String) -> Unit,
    onSelect: (String) -> Unit,
) {
    val container = LocalAppContainer.current
    val vm: ExercisePickerViewModel = viewModel(factory = ViewModelFactories.exercisePicker(container))
    val state by vm.state.collectAsStateWithLifecycle()
    ExercisePickerScreen(
        state = state,
        onBack = onBack,
        onNew = onNew,
        onEdit = onEdit,
        onSelect = onSelect,
        onQuery = vm::setQuery,
        onBodyPart = vm::setBodyPart,
        onRequestDelete = vm::requestDelete,
        onCancelDelete = vm::cancelDelete,
        onConfirmDelete = vm::confirmDelete,
        onMessageShown = vm::messageShown,
    )
}

@Composable
fun ExercisePickerScreen(
    state: ExercisePickerUiState,
    onBack: () -> Unit,
    onNew: () -> Unit,
    onEdit: (String) -> Unit,
    onSelect: (String) -> Unit,
    onQuery: (String) -> Unit,
    onBodyPart: (BodyPart?) -> Unit,
    onRequestDelete: (Exercise) -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val host = remember { SnackbarHostState() }
    MessageEffect(state.message, host, onMessageShown)
    FtScaffold(
        title = stringResource(R.string.title_exercise_picker),
        onBack = onBack,
        snackbarHostState = host,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew,
                icon = { Icon(painterResource(R.drawable.ic_fitness), contentDescription = null) },
                text = { Text(stringResource(R.string.action_new_exercise)) },
            )
        },
    ) { padding ->
        ScreenColumn(padding) {
            when {
                state.loading -> LoadingState(stringResource(R.string.state_loading))
                state.loadError != null -> ErrorState(stringResource(R.string.error_title), Labels.message(state.loadError))
                else -> {
                    FtTextField(value = state.query, onValueChange = onQuery, label = stringResource(R.string.field_search))
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TertiaryButton(
                            (if (state.bodyPart == null) "• " else "") + stringResource(R.string.filter_all),
                            { onBodyPart(null) },
                        )
                        BodyPart.entries.forEach { part ->
                            TertiaryButton(
                                (if (state.bodyPart == part) "• " else "") + Labels.bodyPart(part),
                                { onBodyPart(part) },
                            )
                        }
                    }
                    if (state.exercises.isEmpty()) {
                        EmptyState(stringResource(R.string.empty_exercises_title), stringResource(R.string.empty_exercises_body))
                    }
                    state.exercises.forEach { exercise ->
                        NavRow(
                            title = exercise.name,
                            onClick = { onSelect(exercise.id) },
                            subtitle = "${Labels.exerciseCategory(exercise.category)} · ${Labels.equipment(exercise.equipment)}",
                        )
                        Row {
                            TertiaryButton(stringResource(R.string.action_edit), { onEdit(exercise.id) })
                            TertiaryButton(stringResource(R.string.action_delete), { onRequestDelete(exercise) })
                        }
                        RowDivider()
                    }
                }
            }
        }
    }
    state.pendingDelete?.let {
        ConfirmDialog(
            title = stringResource(R.string.exercise_delete_title),
            text = stringResource(R.string.exercise_delete_text),
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = onConfirmDelete,
            onDismiss = onCancelDelete,
            destructive = true,
        )
    }
}

// ---------------------------------------------------------------- Exercise editor

@Composable
fun ExerciseEditorRoute(exerciseId: String?, onBack: () -> Unit, onSaved: () -> Unit) {
    val container = LocalAppContainer.current
    val vm: ExerciseEditorViewModel = viewModel(factory = ViewModelFactories.exerciseEditor(container, exerciseId))
    val state by vm.state.collectAsStateWithLifecycle()
    ExerciseEditorScreen(
        state = state,
        onBack = onBack,
        onSaved = onSaved,
        onName = vm::setName,
        onBodyPart = vm::setBodyPart,
        onCategory = vm::setCategory,
        onEquipment = vm::setEquipment,
        onReference = vm::setReference,
        onSave = vm::save,
        onMessageShown = vm::messageShown,
    )
}

@Composable
fun ExerciseEditorScreen(
    state: ExerciseEditorUiState,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onName: (String) -> Unit,
    onBodyPart: (BodyPart) -> Unit,
    onCategory: (ExerciseCategory) -> Unit,
    onEquipment: (EquipmentType) -> Unit,
    onReference: (CompendiumActivity?) -> Unit,
    onSave: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val host = remember { SnackbarHostState() }
    MessageEffect(state.message, host, onMessageShown)
    LaunchedEffect(state.saved) { if (state.saved) onSaved() }
    FtScaffold(
        title = stringResource(if (state.isNew) R.string.title_exercise_new else R.string.title_exercise_edit),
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
                        label = stringResource(R.string.field_exercise_name),
                        error = if (state.nameMissing) stringResource(R.string.err_required) else null,
                    )
                    SectionHeader(stringResource(R.string.field_body_part))
                    ChoiceList(BodyPart.entries, state.bodyPart, onBodyPart, label = { Labels.bodyPart(it) })
                    SectionHeader(stringResource(R.string.field_exercise_category))
                    ChoiceList(ExerciseCategory.entries, state.category, onCategory, label = { Labels.exerciseCategory(it) })
                    SectionHeader(stringResource(R.string.field_equipment))
                    ChoiceList(EquipmentType.entries, state.equipment, onEquipment, label = { Labels.equipment(it) })
                    SectionHeader(stringResource(R.string.field_calorie_reference))
                    Text(
                        stringResource(R.string.help_calorie_reference),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ChoiceList(
                        options = listOf<CompendiumActivity?>(null) + CompendiumMet.ALL,
                        selected = state.reference,
                        onSelect = onReference,
                        label = { it?.let { activity -> "${activity.description} · ${NumberText.display(activity.met, 1)} MET" } ?: stringResource(R.string.calorie_none) },
                    )
                    PrimaryButton(stringResource(R.string.action_save), onSave, modifier = Modifier.fillMaxWidth(), enabled = !state.saving, loading = state.saving)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Workout block (one exercise)

@Composable
fun WorkoutBlockRoute(date: LocalDate, exerciseId: String?, entryId: String?, onBack: () -> Unit, onSaved: () -> Unit) {
    val container = LocalAppContainer.current
    val vm: WorkoutBlockViewModel = viewModel(factory = ViewModelFactories.workoutBlock(container, date, exerciseId, entryId))
    val state by vm.state.collectAsStateWithLifecycle()
    WorkoutBlockScreen(
        state = state,
        onBack = onBack,
        onSave = { vm.save(onSaved) },
        onSetField = vm::setSetField,
        onAddSet = vm::addSet,
        onRemoveSet = vm::removeSet,
        onDuplicateSet = vm::duplicateSet,
        onMeasured = vm::setMeasured,
        onRest = vm::setRest,
        onIntensity = vm::setIntensity,
        onNotes = vm::setNotes,
        onMessageShown = vm::messageShown,
    )
}

@Composable
fun WorkoutBlockScreen(
    state: WorkoutBlockUiState,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onSetField: (String, (SetDraft) -> SetDraft) -> Unit,
    onAddSet: () -> Unit,
    onRemoveSet: (String) -> Unit,
    onDuplicateSet: (String) -> Unit,
    onMeasured: (String) -> Unit,
    onRest: (String) -> Unit,
    onIntensity: (Intensity?) -> Unit,
    onNotes: (String) -> Unit,
    onMessageShown: () -> Unit,
) {
    val host = remember { SnackbarHostState() }
    MessageEffect(state.message, host, onMessageShown)
    val cardio = state.category == ExerciseCategory.CARDIO
    FtScaffold(
        title = state.exerciseName.ifEmpty { stringResource(R.string.title_workout_block) },
        onBack = onBack,
        snackbarHostState = host,
    ) { padding ->
        ScreenColumn(padding) {
            when {
                state.loading -> LoadingState(stringResource(R.string.state_loading))
                state.loadError != null -> ErrorState(stringResource(R.string.error_title), Labels.message(state.loadError))
                else -> {
                    PreviousPanel(state)
                    RecordsPanel(state)
                    SectionHeader(stringResource(R.string.workout_sets))
                    state.sets.forEachIndexed { index, set ->
                        Panel {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.workout_set_label, index + 1),
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                TertiaryButton(stringResource(R.string.action_duplicate_set), { onDuplicateSet(set.key) })
                                TertiaryButton(stringResource(R.string.action_remove_set), { onRemoveSet(set.key) })
                            }
                            if (cardio) {
                                NumberField(set.duration, { v -> onSetField(set.key) { it.copy(duration = NumberText.sanitize(v)) } }, stringResource(R.string.field_duration_minutes))
                                NumberField(set.distance, { v -> onSetField(set.key) { it.copy(distance = NumberText.sanitize(v)) } }, stringResource(R.string.field_distance))
                                NumberField(set.speed, { v -> onSetField(set.key) { it.copy(speed = NumberText.sanitize(v)) } }, stringResource(R.string.field_speed))
                                NumberField(set.incline, { v -> onSetField(set.key) { it.copy(incline = NumberText.sanitize(v)) } }, stringResource(R.string.field_incline))
                            } else {
                                NumberField(
                                    set.reps, { v -> onSetField(set.key) { it.copy(reps = NumberText.sanitize(v, maxLength = 4)) } },
                                    stringResource(R.string.field_reps), decimal = false,
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    NumberField(
                                        set.weight, { v -> onSetField(set.key) { it.copy(weight = NumberText.sanitize(v)) } },
                                        stringResource(R.string.field_weight), modifier = Modifier.weight(1f),
                                    )
                                    TertiaryButton(
                                        Labels.weightUnit(set.unit),
                                        { onSetField(set.key) { it.copy(unit = if (it.unit == WeightUnit.KG) WeightUnit.LB else WeightUnit.KG) } },
                                    )
                                }
                                Text(
                                    stringResource(
                                        when (state.category) {
                                            ExerciseCategory.ASSISTED -> R.string.workout_load_help_assisted
                                            ExerciseCategory.BODYWEIGHT -> R.string.workout_load_help_bodyweight
                                            else -> R.string.workout_load_help_weighted
                                        },
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    SecondaryButton(stringResource(R.string.action_add_set), onAddSet)
                    NumberField(
                        state.restSeconds, onRest, stringResource(R.string.field_rest_seconds), decimal = false,
                    )
                    NumberField(
                        state.measuredMinutes, onMeasured, stringResource(R.string.field_measured_minutes),
                        supporting = stringResource(R.string.help_measured_minutes),
                    )
                    SectionHeader(stringResource(R.string.field_intensity))
                    SegmentedChoice(Intensity.entries, state.intensity, onIntensity, label = { Labels.intensity(it) })
                    FtTextField(state.notes, onNotes, stringResource(R.string.field_notes))
                    PreviewPanel(state)
                    PrimaryButton(
                        stringResource(R.string.action_save),
                        onSave,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.preview != null && !state.saving,
                        loading = state.saving,
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviousPanel(state: WorkoutBlockUiState) {
    Panel {
        SectionHeader(stringResource(R.string.workout_previous))
        val entry = state.previousEntry
        if (entry == null) {
            Text(stringResource(R.string.workout_no_previous), style = MaterialTheme.typography.bodyMedium)
            return@Panel
        }
        Text(Labels.date(entry.date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        entry.sets.forEach { set -> Text(setLine(set), style = MaterialTheme.typography.bodyMedium) }
        state.previous?.maxLoadKg?.let {
            DetailRow(stringResource(R.string.workout_max_load), "${NumberText.display(it, 1)} ${stringResource(R.string.unit_kg)}")
        }
        state.previous?.volumeKg?.let {
            DetailRow(stringResource(R.string.workout_volume), "${NumberText.display(it, 0)} ${stringResource(R.string.unit_kg)}")
        }
        state.comparison.maxLoadDeltaKg?.let {
            DetailRow(stringResource(R.string.workout_compare_load), "${NumberText.signed(it, 1)} ${stringResource(R.string.unit_kg)}")
        }
        state.comparison.volumeDeltaKg?.let {
            DetailRow(stringResource(R.string.workout_compare_volume), "${NumberText.signed(it, 0)} ${stringResource(R.string.unit_kg)}")
        }
    }
}

@Composable
private fun RecordsPanel(state: WorkoutBlockUiState) {
    val records = state.records
    if (records.sessions == 0) return
    Panel {
        SectionHeader(stringResource(R.string.workout_records))
        records.maxLoadKg?.let { DetailRow(stringResource(R.string.workout_pr_load), "${NumberText.display(it, 1)} ${stringResource(R.string.unit_kg)}") }
        records.bestE1rmKg?.let {
            DetailRow(stringResource(R.string.workout_pr_e1rm), "${NumberText.display(it, 1)} ${stringResource(R.string.unit_kg)} · ${stringResource(R.string.workout_estimate_tag)}")
        }
        records.bestVolumeKg?.let { DetailRow(stringResource(R.string.workout_pr_volume), "${NumberText.display(it, 0)} ${stringResource(R.string.unit_kg)}") }
    }
}

@Composable
private fun PreviewPanel(state: WorkoutBlockUiState) {
    val preview = state.preview
    if (preview == null) {
        Notice(stringResource(R.string.workout_check_inputs), warning = true)
        state.issues.firstOrNull()?.let { Text(issueText(it), style = MaterialTheme.typography.bodySmall) }
        return
    }
    Panel {
        SectionHeader(stringResource(R.string.workout_preview))
        val calories = preview.calories
        if (calories == null) {
            Text(stringResource(R.string.workout_no_estimate), style = MaterialTheme.typography.bodyMedium)
        } else {
            DetailRow(stringResource(R.string.workout_gross), "${NumberText.display(calories.grossKcal, 0)} ${stringResource(R.string.unit_kcal)}")
            DetailRow(stringResource(R.string.workout_net), "${NumberText.display(calories.netKcal, 0)} ${stringResource(R.string.unit_kcal)}")
            val source = stringResource(
                if (calories.durationSource == DurationSource.MEASURED) R.string.workout_measured else R.string.workout_estimated,
            )
            DetailRow(
                stringResource(R.string.workout_duration),
                "${NumberText.display(calories.durationHours * 60, 0)} ${stringResource(R.string.unit_min)} ($source)",
            )
            Text(stringResource(R.string.workout_formula_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.sessionE1rm?.let {
            DetailRow(stringResource(R.string.workout_e1rm_session), "${NumberText.display(it, 1)} ${stringResource(R.string.unit_kg)} · ${stringResource(R.string.workout_estimate_tag)}")
        }
    }
}

@Composable
private fun issueText(issue: DomainIssue): String = stringResource(R.string.workout_check_field, issue.field.orEmpty())


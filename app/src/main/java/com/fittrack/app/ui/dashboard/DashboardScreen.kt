package com.fittrack.app.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fittrack.app.R
import com.fittrack.app.domain.calc.Completeness
import com.fittrack.app.domain.calc.DailyTotals
import com.fittrack.app.domain.calc.MacroKind
import com.fittrack.app.domain.calc.MacroTargets
import com.fittrack.app.domain.calc.NutrientTotal
import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientUnit
import com.fittrack.app.domain.repository.DocumentKind
import com.fittrack.app.domain.repository.RecoveryNotice
import com.fittrack.app.domain.units.MeasurementUnit
import com.fittrack.app.ui.app.LocalAppContainer
import com.fittrack.app.ui.app.ViewModelFactories
import com.fittrack.app.ui.common.Labels
import com.fittrack.app.ui.common.MessageEffect
import com.fittrack.app.ui.common.NumberText
import com.fittrack.app.ui.components.ConfirmDialog
import com.fittrack.app.ui.components.DetailRow
import com.fittrack.app.ui.components.ErrorState
import com.fittrack.app.ui.components.FtScaffold
import com.fittrack.app.ui.components.InfoTag
import com.fittrack.app.ui.components.LoadingState
import com.fittrack.app.ui.components.MetricDisplay
import com.fittrack.app.ui.components.Notice
import com.fittrack.app.ui.components.Panel
import com.fittrack.app.ui.components.ScreenColumn
import com.fittrack.app.ui.components.SectionHeader
import com.fittrack.app.ui.components.TertiaryButton
import com.fittrack.app.ui.food.QuantitySheet
import com.fittrack.app.ui.food.QuantitySheetDialog
import com.fittrack.app.ui.food.QuantityDraft
import com.fittrack.app.ui.food.unitText
import com.fittrack.app.ui.theme.FitTrack
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
fun DashboardRoute(onLogFood: (LocalDate, Meal) -> Unit) {
    val container = LocalAppContainer.current
    val vm: DashboardViewModel = viewModel(factory = ViewModelFactories.dashboard(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val sheet by vm.sheet.collectAsStateWithLifecycle()
    DashboardScreen(
        state = state,
        sheet = sheet,
        onLogFood = onLogFood,
        onPrevious = { vm.shiftDay(-1) },
        onNext = { vm.shiftDay(1) },
        onToday = vm::goToday,
        onSetDate = vm::setDate,
        onEdit = vm::edit,
        onRequestDelete = vm::requestDelete,
        onCancelDelete = vm::cancelDelete,
        onConfirmDelete = vm::confirmDelete,
        onDraft = vm::onDraft,
        onDismissSheet = vm::dismissSheet,
        onConfirm = { vm.confirmSheet() },
        onMessageShown = vm::messageShown,
        onDismissNotice = vm::dismissNotice,
    )
}

@Composable
fun DashboardScreen(
    state: DashboardUiState,
    sheet: QuantitySheet?,
    onLogFood: (LocalDate, Meal) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onSetDate: (LocalDate) -> Unit,
    onEdit: (FoodLogEntry) -> Unit,
    onRequestDelete: (FoodLogEntry) -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDraft: (QuantityDraft) -> Unit,
    onDismissSheet: () -> Unit,
    onConfirm: () -> Unit,
    onMessageShown: () -> Unit,
    onDismissNotice: (Long) -> Unit,
) {
    val host = remember { SnackbarHostState() }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showMealChooser by rememberSaveable { mutableStateOf(false) }
    var expandedMeals by rememberSaveable { mutableIntStateOf(0) }
    var nutritionOpen by rememberSaveable { mutableStateOf(false) }
    MessageEffect(state.message, host, onMessageShown)

    FtScaffold(
        title = stringResource(R.string.app_name),
        snackbarHostState = host,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showMealChooser = true },
                icon = { Icon(painterResource(R.drawable.ic_restaurant), contentDescription = null) },
                text = { Text(stringResource(R.string.action_log_food)) },
            )
        },
    ) { padding ->
        ScreenColumn(padding) {
            state.notices.forEach { RecoveryNoticeBanner(it, onDismissNotice) }
            DateBar(state.date, state.isToday, onPrevious, onNext, onToday, onPick = { showDatePicker = true })
            val totals = state.totals
            when {
                state.loading -> LoadingState(stringResource(R.string.state_loading))
                state.loadError != null -> ErrorState(stringResource(R.string.error_title), Labels.message(state.loadError))
                totals != null -> DayContent(
                    state = state,
                    totals = totals,
                    expandedMeals = expandedMeals,
                    onToggleMeal = { index -> expandedMeals = expandedMeals xor (1 shl index) },
                    nutritionOpen = nutritionOpen,
                    onToggleNutrition = { nutritionOpen = !nutritionOpen },
                    onLogFood = onLogFood,
                    onEdit = onEdit,
                    onRequestDelete = onRequestDelete,
                )
            }
            Spacer(Modifier.height(FitTrack.spacing.row * 2))
        }
    }

    sheet?.let { QuantitySheetDialog(it, onDraft, onDismissSheet, onConfirm) }
    state.pendingDelete?.let {
        ConfirmDialog(
            title = stringResource(R.string.entry_delete_title),
            text = stringResource(R.string.entry_delete_text),
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = onConfirmDelete,
            onDismiss = onCancelDelete,
            destructive = true,
        )
    }
    if (showDatePicker) {
        DashboardDatePicker(
            initial = state.date,
            onPick = {
                showDatePicker = false
                onSetDate(it)
            },
            onDismiss = { showDatePicker = false },
        )
    }
    if (showMealChooser) {
        AlertDialog(
            onDismissRequest = { showMealChooser = false },
            title = { Text(stringResource(R.string.dash_choose_meal)) },
            text = {
                Column {
                    Meal.entries.forEach { meal ->
                        TertiaryButton(Labels.meal(meal), {
                            showMealChooser = false
                            onLogFood(state.date, meal)
                        })
                    }
                }
            },
            confirmButton = { TertiaryButton(stringResource(R.string.action_cancel), { showMealChooser = false }) },
        )
    }
}

@Composable
private fun ColumnScope.DayContent(
    state: DashboardUiState,
    totals: DailyTotals,
    expandedMeals: Int,
    onToggleMeal: (Int) -> Unit,
    nutritionOpen: Boolean,
    onToggleNutrition: () -> Unit,
    onLogFood: (LocalDate, Meal) -> Unit,
    onEdit: (FoodLogEntry) -> Unit,
    onRequestDelete: (FoodLogEntry) -> Unit,
) {
    SummaryPanel(state, totals)
    WorkoutPanel(state, totals)
    if (totals.calorieTarget == null) Notice(stringResource(R.string.target_unavailable))
    SectionHeader(stringResource(R.string.dash_macros))
    MacroPanel(totals, state.macroTargets)
    Panel {
        DetailRow(
            stringResource(R.string.label_current_weight),
            state.weightKg?.let { Labels.weight(it, state.weightUnit) } ?: stringResource(R.string.state_not_set),
        )
        state.goal?.let { DetailRow(stringResource(R.string.section_goal), Labels.goal(it)) }
    }
    SectionHeader(stringResource(R.string.dash_meals))
    state.sections.forEachIndexed { index, section ->
        MealCard(
            section = section,
            open = ((expandedMeals shr index) and 1) == 1,
            flagged = state.flagged,
            onToggle = { onToggleMeal(index) },
            onAdd = { onLogFood(state.date, section.meal) },
            onEdit = onEdit,
            onRequestDelete = onRequestDelete,
        )
    }
    NutritionPanel(totals, nutritionOpen, onToggleNutrition)
}

@Composable
private fun ColumnScope.SummaryPanel(state: DashboardUiState, totals: DailyTotals) {
    val target = totals.calorieTarget?.kcal
    val remaining = totals.remainingBaseKcal
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitTrack.spacing.l)) {
            CalorieRing(totals.consumedKcal, target, Modifier.size(FitTrack.spacing.row * 2.5f))
            Column(Modifier.weight(1f)) {
                MetricDisplay(
                    label = stringResource(R.string.dash_target),
                    value = target?.let { NumberText.display(it, 0) } ?: stringResource(R.string.state_not_set),
                    unit = target?.let { stringResource(R.string.unit_kcal) },
                    large = false,
                )
                MetricDisplay(
                    label = stringResource(R.string.dash_consumed),
                    value = NumberText.display(totals.consumedKcal, 0),
                    unit = stringResource(R.string.unit_kcal),
                    large = false,
                )
                // Workouts arrive in M6. Until then no burned value is shown or invented.
                MetricDisplay(
                    label = stringResource(R.string.dash_burned),
                    value = if (totals.workouts.entryCount == 0) {
                        stringResource(R.string.dash_burned_pending)
                    } else {
                        NumberText.display(if (state.workoutMode == CalorieMode.NET) totals.workouts.netKcal else totals.workouts.grossKcal, 0)
                    },
                    unit = if (totals.workouts.entryCount == 0) null else stringResource(R.string.unit_kcal),
                    large = false,
                )
                when {
                    remaining == null -> MetricDisplay(
                        label = stringResource(R.string.dash_remaining),
                        value = stringResource(R.string.state_not_set),
                    )
                    // Exceeding the target is shown as "over", never clamped to zero.
                    remaining < 0 -> MetricDisplay(
                        label = stringResource(R.string.dash_remaining),
                        value = stringResource(R.string.dash_over_by, NumberText.display(-remaining, 0) + " " + stringResource(R.string.unit_kcal)),
                    )
                    else -> MetricDisplay(
                        label = stringResource(R.string.dash_remaining),
                        value = NumberText.display(remaining, 0),
                        unit = stringResource(R.string.unit_kcal),
                    )
                }
            }
        }
        totals.exerciseAdjustedRemainingKcal?.let {
            Text(
                stringResource(R.string.dash_with_exercise, NumberText.display(it, 0)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CalorieRing(consumed: Double, target: Double?, modifier: Modifier) {
    val fraction = if (target != null && target > 0.0) (consumed / target).toFloat() else 0f
    val over = target != null && consumed > target
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val arc = if (over) FitTrack.colors.warning else MaterialTheme.colorScheme.primary
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension / 9f
            drawArc(color = track, startAngle = -90f, sweepAngle = 360f, useCenter = false, style = Stroke(width = stroke))
            if (fraction > 0f) {
                drawArc(
                    color = arc,
                    startAngle = -90f,
                    sweepAngle = 360f * fraction.coerceAtMost(1f),
                    useCenter = false,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Text(
            NumberText.display(consumed, 0),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ColumnScope.MacroPanel(totals: DailyTotals, targets: MacroTargets?) {
    Panel {
        MacroRow(R.string.macro_protein, NutrientId.PROTEIN, MacroKind.PROTEIN, totals, targets?.proteinG, FitTrack.colors.protein)
        MacroRow(R.string.macro_carbs, NutrientId.CARBOHYDRATE, MacroKind.CARBOHYDRATE, totals, targets?.carbsG, FitTrack.colors.carbohydrate)
        MacroRow(R.string.macro_fat, NutrientId.FAT, MacroKind.FAT, totals, targets?.fatG, FitTrack.colors.fat)
        MacroRow(R.string.macro_fibre, NutrientId.FIBRE, MacroKind.FIBRE, totals, targets?.fibreG, MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun MacroRow(
    label: Int,
    nutrient: NutrientId,
    kind: MacroKind,
    totals: DailyTotals,
    target: Double?,
    color: androidx.compose.ui.graphics.Color,
) {
    val total = totals.nutrients.getValue(nutrient)
    val fraction = (totals.macroProgress[kind] ?: 0.0).toFloat().coerceIn(0f, 1f)
    val gramUnit = stringResource(R.string.unit_g)
    val amount = amountText(total)
    val line = listOfNotNull(amount, target?.let { "/ ${NumberText.display(it, 0)} $gramUnit" }).joinToString(" ")
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(line, style = MaterialTheme.typography.bodyMedium)
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth(),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
    }
}

@Composable
private fun amountText(total: NutrientTotal): String = when (total.completeness) {
    Completeness.UNKNOWN -> stringResource(R.string.dash_unknown)
    Completeness.PARTIAL -> stringResource(R.string.dash_at_least, NumberText.display(total.knownTotal, 1))
    Completeness.NO_ENTRIES, Completeness.COMPLETE -> NumberText.display(total.knownTotal, 1)
}

@Composable
private fun MealCard(
    section: MealSection,
    open: Boolean,
    flagged: Set<String>,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (FoodLogEntry) -> Unit,
    onRequestDelete: (FoodLogEntry) -> Unit,
) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Labels.meal(section.meal), style = MaterialTheme.typography.titleMedium)
                Text(
                    mealSummary(section),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TertiaryButton(stringResource(if (open) R.string.action_collapse else R.string.action_expand), onToggle)
        }
        if (open) {
            if (section.entries.isEmpty()) {
                Text(stringResource(R.string.meal_empty), style = MaterialTheme.typography.bodyMedium)
            }
            section.entries.forEach { entry ->
                EntryRow(entry, flagged = entry.id in flagged, onEdit = onEdit, onDelete = onRequestDelete)
            }
        }
        TertiaryButton(stringResource(R.string.action_add_food), onAdd)
    }
}

@Composable
private fun mealSummary(section: MealSection): String {
    if (section.entries.isEmpty()) return stringResource(R.string.meal_empty)
    val kcal = Labels.kcal(section.energy.knownTotal)
    return if (section.energy.unknownEntries > 0) "$kcal · ${stringResource(R.string.dash_incomplete)}" else kcal
}

@Composable
private fun EntryRow(entry: FoodLogEntry, flagged: Boolean, onEdit: (FoodLogEntry) -> Unit, onDelete: (FoodLogEntry) -> Unit) {
    val unitName = if (entry.unit == MeasurementUnit.CUSTOM) entry.unitLabel.orEmpty() else Labels.unit(entry.unit)
    val kcal = entry.nutrients.knownAmount(NutrientId.ENERGY)?.let { Labels.kcal(it) } ?: stringResource(R.string.dash_unknown)
    Column {
        Text(entry.foodName, style = MaterialTheme.typography.bodyLarge)
        Text(
            "${NumberText.display(entry.quantity, 2)} $unitName · $kcal",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (flagged) InfoTag(stringResource(R.string.flag_review))
        Row {
            TertiaryButton(stringResource(R.string.action_edit), { onEdit(entry) })
            TertiaryButton(stringResource(R.string.action_delete), { onDelete(entry) })
        }
    }
}

@Composable
private fun ColumnScope.NutritionPanel(totals: DailyTotals, open: Boolean, onToggle: () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.dash_nutrition), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TertiaryButton(stringResource(if (open) R.string.action_collapse else R.string.action_expand), onToggle)
        }
        if (open) {
            NutrientId.entries.forEach { id ->
                DetailRow(Labels.nutrient(id), nutrientText(totals.nutrients.getValue(id), id))
            }
        }
    }
}

@Composable
private fun nutrientText(total: NutrientTotal, id: NutrientId): String {
    val unit = unitText(id.unit)
    val decimals = if (id.unit == NutrientUnit.GRAM) 1 else 0
    val value = "${NumberText.display(total.knownTotal, decimals)} $unit"
    return when (total.completeness) {
        Completeness.UNKNOWN -> stringResource(R.string.dash_unknown)
        Completeness.PARTIAL -> stringResource(R.string.dash_at_least, value)
        Completeness.NO_ENTRIES, Completeness.COMPLETE -> value
    }
}

@Composable
private fun DateBar(
    date: LocalDate,
    isToday: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onPick: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TertiaryButton(stringResource(R.string.action_previous_day), onPrevious)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(Labels.date(date), style = MaterialTheme.typography.titleMedium)
            TertiaryButton(stringResource(R.string.action_pick_date), onPick)
        }
        TertiaryButton(stringResource(R.string.action_next_day), onNext)
    }
    if (!isToday) TertiaryButton(stringResource(R.string.action_today), onToday)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardDatePicker(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
            }) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DatePicker(state = state)
    }
}

@Composable
private fun RecoveryNoticeBanner(notice: RecoveryNotice, onDismiss: (Long) -> Unit) {
    val what = stringResource(
        when (notice.document) {
            DocumentKind.PROFILE -> R.string.doc_profile
            DocumentKind.WEIGHT_HISTORY -> R.string.doc_weight
            DocumentKind.SETTINGS -> R.string.doc_settings
            DocumentKind.FOOD_LIBRARY -> R.string.doc_foods
            DocumentKind.FOOD_LOG -> R.string.doc_food_log
            DocumentKind.FAVOURITES -> R.string.doc_favourites
            DocumentKind.EXERCISE_LIBRARY -> R.string.doc_exercises
            DocumentKind.WORKOUT_LOG -> R.string.doc_workouts
        },
    )
    Notice(
        text = stringResource(R.string.recovery_notice, what),
        warning = true,
        action = { TertiaryButton(stringResource(R.string.action_dismiss), { onDismiss(notice.id) }) },
    )
}

@Composable
private fun ColumnScope.WorkoutPanel(state: DashboardUiState, totals: DailyTotals) {
    val workouts = totals.workouts
    Panel {
        Text(stringResource(R.string.dash_workout), style = MaterialTheme.typography.titleMedium)
        if (workouts.entryCount == 0) {
            Text(stringResource(R.string.dash_no_workouts), style = MaterialTheme.typography.bodyMedium)
            return@Panel
        }
        DetailRow(stringResource(R.string.dash_exercises_completed), workouts.entryCount.toString())
        val duration = NumberText.display(workouts.durationMin, 0) + " " + stringResource(R.string.unit_min)
        DetailRow(
            stringResource(R.string.dash_workout_duration),
            if (workouts.estimatedDurationEntries > 0) "$duration · ${stringResource(R.string.dash_duration_estimated)}" else duration,
        )
        val burned = if (state.workoutMode == CalorieMode.NET) workouts.netKcal else workouts.grossKcal
        DetailRow(
            stringResource(R.string.dash_burned),
            "${NumberText.display(burned, 0)} ${stringResource(R.string.unit_kcal)} · ${
                stringResource(if (state.workoutMode == CalorieMode.NET) R.string.calorie_mode_net else R.string.calorie_mode_gross)
            }",
        )
    }
}

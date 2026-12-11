package com.fittrack.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fittrack.app.domain.calc.AllowancePolicy
import com.fittrack.app.domain.calc.AutoUnavailableReason
import com.fittrack.app.domain.calc.BaselineBasis
import com.fittrack.app.domain.calc.CalorieTargetResult
import com.fittrack.app.domain.calc.DailyTotals
import com.fittrack.app.domain.calc.DailyTotalsCalculator
import com.fittrack.app.domain.calc.DayCalorieTarget
import com.fittrack.app.domain.calc.MacroTargets
import com.fittrack.app.domain.calc.NutrientTotal
import com.fittrack.app.domain.calc.ProfileTargetsCalculator
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.progress.WeightLog
import com.fittrack.app.domain.model.settings.AppSettings
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.DayWorkoutLog
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DayLogState
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.FoodLibraryRepository
import com.fittrack.app.domain.repository.FoodLogRepository
import com.fittrack.app.domain.repository.ProfileRepository
import com.fittrack.app.domain.repository.RecoveryNotice
import com.fittrack.app.domain.repository.SettingsRepository
import com.fittrack.app.domain.repository.StorageNotices
import com.fittrack.app.domain.repository.WeightRepository
import com.fittrack.app.domain.repository.WorkoutRepository
import com.fittrack.app.ui.common.UserMessage
import com.fittrack.app.ui.common.toUserMessage
import com.fittrack.app.ui.food.QuantityDraft
import com.fittrack.app.ui.food.QuantityFlow
import com.fittrack.app.ui.food.QuantitySheet
import com.fittrack.app.ui.food.editDraftFor
import com.fittrack.app.ui.food.editTargetFor
import com.fittrack.app.ui.food.rememberConversion
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One meal on the selected day with its energy total. Unknown energy is counted, never treated as zero. */
data class MealSection(val meal: Meal, val entries: List<FoodLogEntry>, val energy: NutrientTotal)

data class DashboardUiState(
    val loading: Boolean = true,
    val loadError: UserMessage? = null,
    val date: LocalDate,
    val isToday: Boolean = true,
    val goal: Goal? = null,
    val workoutMode: CalorieMode = CalorieMode.NET,
    /** Latest measurement, or the starting weight when none exists. */
    val weightKg: Double? = null,
    val weightUnit: WeightUnit = WeightUnit.KG,
    /** Active calorie target (automatic or manual). Null when none can be calculated. */
    val calorieTarget: CalorieTargetResult? = null,
    val targetUnavailable: AutoUnavailableReason? = null,
    val macroTargets: MacroTargets? = null,
    val totals: DailyTotals? = null,
    val sections: List<MealSection> = Meal.entries.map { MealSection(it, emptyList(), NutrientTotal(0.0, 0, 0)) },
    val flagged: Set<String> = emptySet(),
    val pendingDelete: FoodLogEntry? = null,
    val message: UserMessage? = null,
    val notices: List<RecoveryNotice> = emptyList(),
)

/**
 * Daily dashboard: targets, consumed and remaining calories, macros and meals for one local date.
 * Every number comes from the existing calculators (no calculation here). Workout records do not exist
 * until M6, so [workouts] is empty and burned calories are reported as not tracked.
 */
class DashboardViewModel(
    initialDate: LocalDate,
    private val log: FoodLogRepository,
    private val library: FoodLibraryRepository,
    private val workouts: WorkoutRepository,
    profiles: ProfileRepository,
    weights: WeightRepository,
    settings: SettingsRepository,
    private val notices: StorageNotices,
    private val targets: ProfileTargetsCalculator,
    private val clock: Clock,
    zone: ZoneId,
) : ViewModel() {

    private data class Local(val pendingDelete: FoodLogEntry? = null, val message: UserMessage? = null)

    private data class ProfileInputs(
        val profile: DocumentState<Profile>,
        val weights: DocumentState<WeightLog>,
        val settings: DocumentState<AppSettings>,
    )

    private val date = MutableStateFlow(initialDate)
    private val local = MutableStateFlow(Local())


    val flow = QuantityFlow(viewModelScope, zone)

    val sheet: StateFlow<QuantitySheet?> = flow.sheet

    private val profileInputs = combine(profiles.observe(), weights.observe(), settings.observe()) { p, w, s ->
        ProfileInputs(p, w, s)
    }

    val state: StateFlow<DashboardUiState> = combine(
        date.flatMapLatest { d -> combine(log.observeDay(d), workouts.observeDay(d)) { food, work -> Triple(d, food, work) } },
        profileInputs,
        local,
        notices.notices,
    ) { (d, day, work), inputs, l, n -> build(d, day, work, inputs, l, n) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, DashboardUiState(date = initialDate, isToday = initialDate == LocalDate.now(clock)))

    fun shiftDay(days: Long) {
        date.value = date.value.plusDays(days)
    }

    fun setDate(day: LocalDate) {
        date.value = day
    }

    fun goToday() {
        date.value = LocalDate.now(clock)
    }

    fun edit(entry: FoodLogEntry) = flow.open(editTargetFor(entry), editDraftFor(entry))

    fun onDraft(draft: QuantityDraft) = flow.update { draft }

    fun dismissSheet() = flow.dismiss()

    fun confirmSheet(onSaved: () -> Unit = {}) = flow.confirm(
        { entry, editing -> if (editing) log.replace(entry) else log.add(entry) },
        { entry, draft -> rememberConversion(library, entry, draft) },
        onSaved,
    )

    fun requestDelete(entry: FoodLogEntry) {
        local.value = local.value.copy(pendingDelete = entry)
    }

    fun cancelDelete() {
        local.value = local.value.copy(pendingDelete = null)
    }

    fun confirmDelete() {
        val entry = local.value.pendingDelete ?: return
        viewModelScope.launch {
            val message = when (val result = log.delete(entry.date, entry.id)) {
                is DataResult.Ok -> UserMessage.DELETED
                is DataResult.Err -> result.error.toUserMessage()
            }
            local.value = Local(pendingDelete = null, message = message)
        }
    }

    fun messageShown() {
        local.value = local.value.copy(message = null)
    }

    fun dismissNotice(id: Long) = notices.dismiss(id)

    private fun build(
        day: LocalDate,
        dayState: DocumentState<DayLogState>,
        workState: DocumentState<DayWorkoutLog>,
        inputs: ProfileInputs,
        l: Local,
        recoveryNotices: List<RecoveryNotice>,
    ): DashboardUiState {
        val base = DashboardUiState(
            date = day,
            isToday = day == LocalDate.now(clock),
            pendingDelete = l.pendingDelete,
            message = l.message,
            notices = recoveryNotices,
        )
        val profile = (inputs.profile as? DocumentState.Available)?.value
        val failure = (inputs.profile as? DocumentState.Failed)?.error?.toUserMessage()
            ?: (dayState as? DocumentState.Failed)?.error?.toUserMessage()
            ?: if (inputs.profile == DocumentState.Missing) UserMessage.NOT_FOUND else null
        val loading = inputs.profile == DocumentState.Loading || dayState == DocumentState.Loading || workState == DocumentState.Loading
        if (loading) return base
        if (profile == null || failure != null) return base.copy(loading = false, loadError = failure)

        val settings = (inputs.settings as? DocumentState.Available)?.value ?: AppSettings()
        val dayLog = (dayState as? DocumentState.Available)?.value
        val entries = dayLog?.entries.orEmpty()
        val summary = targets.summarize(profile, (inputs.weights as? DocumentState.Available)?.value)
        val active = summary.active
        val macros = summary.macros?.getOrNull()
        val dayWorkouts = (workState as? DocumentState.Available)?.value?.entries.orEmpty()
        val totals = DailyTotalsCalculator.calculate(
            date = day,
            foods = entries,
            workouts = dayWorkouts,
            calorieTarget = active?.let { DayCalorieTarget(it.calorieTarget, baselineFor(profile)) },
            macroTargets = macros,
            policy = AllowancePolicy(exerciseAdjustmentEnabled = profile.exerciseAddBackEffective),
        )
        return base.copy(
            loading = false,
            goal = profile.goal,
            workoutMode = profile.workoutCalorieMode,
            weightKg = summary.effectiveWeight.kg,
            weightUnit = settings.weightUnit,
            calorieTarget = active,
            targetUnavailable = if (active == null) summary.automaticUnavailable else null,
            macroTargets = macros,
            totals = totals,
            sections = Meal.entries.map { meal ->
                val mealEntries = entries.filter { it.meal == meal }
                val known = mealEntries.mapNotNull { it.nutrients.knownAmount(NutrientId.ENERGY) }
                MealSection(
                    meal = meal,
                    entries = mealEntries,
                    energy = NutrientTotal(known.sum(), known.size, mealEntries.size - known.size),
                )
            },
            flagged = dayLog?.flaggedIds.orEmpty(),
        )
    }

    private fun baselineFor(profile: Profile): BaselineBasis =
        if (profile.calorieMode == TargetMode.MANUAL && profile.manualTargetExcludesExercise) {
            BaselineBasis.USER_DECLARED_EXCLUDES_EXERCISE
        } else {
            BaselineBasis.ACTIVITY_INCLUDES_EXERCISE
        }
}

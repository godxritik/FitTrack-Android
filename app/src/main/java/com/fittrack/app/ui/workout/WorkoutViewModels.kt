package com.fittrack.app.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fittrack.app.domain.calc.CompendiumMet
import com.fittrack.app.domain.calc.DailyTotalsCalculator
import com.fittrack.app.domain.calc.ExercisePerformance
import com.fittrack.app.domain.calc.ExercisePerformanceCalculator
import com.fittrack.app.domain.calc.MetCalorieEstimator
import com.fittrack.app.domain.calc.PerformanceComparison
import com.fittrack.app.domain.calc.PersonalRecords
import com.fittrack.app.domain.calc.ProfileTargetsCalculator
import com.fittrack.app.domain.calc.ProgressiveOverload
import com.fittrack.app.domain.calc.WorkoutEntryFactory
import com.fittrack.app.domain.calc.WorkoutRequest
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.workout.BodyPart
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.CompendiumActivity
import com.fittrack.app.domain.model.workout.EquipmentType
import com.fittrack.app.domain.model.workout.Exercise
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.ExerciseRef
import com.fittrack.app.domain.model.workout.Intensity
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.model.workout.WorkoutSet
import com.fittrack.app.domain.calc.WorkoutTotals
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.ExerciseLibraryRepository
import com.fittrack.app.domain.repository.ProfileRepository
import com.fittrack.app.domain.repository.SettingsRepository
import com.fittrack.app.domain.repository.WeightRepository
import com.fittrack.app.domain.repository.WorkoutRepository
import com.fittrack.app.domain.usecase.IdGenerator
import com.fittrack.app.ui.common.NumberText
import com.fittrack.app.ui.common.UserMessage
import com.fittrack.app.ui.common.toUserMessage
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Day view and history

data class HistoryExercise(val name: String, val sets: Int, val volumeKg: Double?, val bestLoadKg: Double?)

data class HistoryDay(val date: LocalDate, val exercises: List<HistoryExercise>)

data class WorkoutDayUiState(
    val loading: Boolean = true,
    val loadError: UserMessage? = null,
    val date: LocalDate,
    val isToday: Boolean = true,
    val entries: List<WorkoutEntry> = emptyList(),
    val totals: WorkoutTotals = WorkoutTotals(0, 0.0, 0.0, 0),
    val mode: CalorieMode = CalorieMode.NET,
    val history: List<HistoryDay> = emptyList(),
    val pendingDelete: WorkoutEntry? = null,
    val message: UserMessage? = null,
)

/** One day of workout blocks with totals (gross and net) and grouped history. Totals come from the M2 calculator. */
class WorkoutLogViewModel(
    initialDate: LocalDate,
    private val workouts: WorkoutRepository,
    private val profiles: ProfileRepository,
    private val clock: Clock,
) : ViewModel() {

    private data class Local(val pendingDelete: WorkoutEntry? = null, val message: UserMessage? = null)

    private val date = MutableStateFlow(initialDate)
    private val local = MutableStateFlow(Local())

    val state: StateFlow<WorkoutDayUiState> = date.flatMapLatest { d ->
        combine(workouts.observeDay(d), profiles.observe(), local) { day, profile, l ->
            build(d, day, profile, l)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, WorkoutDayUiState(date = initialDate, isToday = initialDate == LocalDate.now(clock)))

    private suspend fun build(
        day: LocalDate,
        dayState: DocumentState<com.fittrack.app.domain.model.workout.DayWorkoutLog>,
        profile: DocumentState<Profile>,
        l: Local,
    ): WorkoutDayUiState {
        val base = WorkoutDayUiState(date = day, isToday = day == LocalDate.now(clock), pendingDelete = l.pendingDelete, message = l.message)
        if (dayState == DocumentState.Loading || profile == DocumentState.Loading) return base
        if (dayState is DocumentState.Failed) return base.copy(loading = false, loadError = dayState.error.toUserMessage())
        val entries = (dayState as? DocumentState.Available)?.value?.entries.orEmpty().sortedBy { it.loggedAt }
        val mode = (profile as? DocumentState.Available)?.value?.workoutCalorieMode ?: CalorieMode.NET
        val totals = DailyTotalsCalculator.calculate(day, emptyList(), entries, null, null).workouts
        return base.copy(
            loading = false,
            entries = entries,
            totals = totals,
            mode = mode,
            history = history(workouts.allEntries()),
        )
    }

    fun shiftDay(days: Long) {
        date.value = date.value.plusDays(days)
    }

    fun goToday() {
        date.value = LocalDate.now(clock)
    }

    fun requestDelete(entry: WorkoutEntry) {
        local.value = local.value.copy(pendingDelete = entry)
    }

    fun cancelDelete() {
        local.value = local.value.copy(pendingDelete = null)
    }

    fun confirmDelete() {
        val entry = local.value.pendingDelete ?: return
        viewModelScope.launch {
            val message = when (val result = workouts.delete(entry.date, entry.id)) {
                is DataResult.Ok -> UserMessage.DELETED
                is DataResult.Err -> result.error.toUserMessage()
            }
            local.value = Local(message = message)
        }
    }

    fun messageShown() {
        local.value = local.value.copy(message = null)
    }

    companion object {
        /** Grouped by date (newest first), then by exercise name, with sets, volume and best load. */
        fun history(all: List<WorkoutEntry>): List<HistoryDay> = all.groupBy { it.date }
            .toList()
            .sortedByDescending { it.first }
            .map { (day, blocks) ->
                HistoryDay(
                    date = day,
                    exercises = blocks.groupBy { it.exercise.name.trim() }.map { (name, group) ->
                        val summaries = group.map { ExercisePerformanceCalculator.summarize(it) }
                        HistoryExercise(
                            name = name,
                            sets = group.sumOf { it.sets.size },
                            volumeKg = summaries.mapNotNull { it.volumeKg }.takeIf { it.isNotEmpty() }?.sum(),
                            bestLoadKg = summaries.mapNotNull { it.maxLoadKg }.maxOrNull(),
                        )
                    }.sortedBy { it.name },
                )
            }
    }
}

// ---------------------------------------------------------------- Exercise picker

data class ExercisePickerUiState(
    val loading: Boolean = true,
    val loadError: UserMessage? = null,
    val query: String = "",
    val bodyPart: BodyPart? = null,
    val exercises: List<Exercise> = emptyList(),
    val pendingDelete: Exercise? = null,
    val message: UserMessage? = null,
)

/** Exercise library search and filters. Deleting a library exercise never changes logged blocks (they keep snapshots). */
class ExercisePickerViewModel(private val library: ExerciseLibraryRepository) : ViewModel() {

    private data class Local(
        val query: String = "",
        val bodyPart: BodyPart? = null,
        val pendingDelete: Exercise? = null,
        val message: UserMessage? = null,
    )

    private val local = MutableStateFlow(Local())

    val state: StateFlow<ExercisePickerUiState> = combine(library.observe(), local) { lib, l ->
        when (lib) {
            DocumentState.Loading -> ExercisePickerUiState(loading = true)
            DocumentState.Missing -> ExercisePickerUiState(loading = false)
            is DocumentState.Failed -> ExercisePickerUiState(loading = false, loadError = lib.error.toUserMessage())
            is DocumentState.Available -> {
                val q = l.query.trim().lowercase()
                ExercisePickerUiState(
                    loading = false,
                    query = l.query,
                    bodyPart = l.bodyPart,
                    exercises = lib.value.exercises
                        .filter { !it.archived }
                        .filter { q.isEmpty() || it.name.lowercase().contains(q) }
                        .filter { l.bodyPart == null || it.primaryBodyPart == l.bodyPart }
                        .sortedBy { it.name.lowercase() },
                    pendingDelete = l.pendingDelete,
                    message = l.message,
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExercisePickerUiState())

    fun setQuery(text: String) {
        local.value = local.value.copy(query = text)
    }

    fun setBodyPart(part: BodyPart?) {
        local.value = local.value.copy(bodyPart = part)
    }

    fun requestDelete(exercise: Exercise) {
        local.value = local.value.copy(pendingDelete = exercise)
    }

    fun cancelDelete() {
        local.value = local.value.copy(pendingDelete = null)
    }

    fun confirmDelete() {
        val exercise = local.value.pendingDelete ?: return
        viewModelScope.launch {
            val message = when (val result = library.delete(exercise.id)) {
                is DataResult.Ok -> UserMessage.DELETED
                is DataResult.Err -> result.error.toUserMessage()
            }
            local.value = local.value.copy(pendingDelete = null, message = message)
        }
    }

    fun messageShown() {
        local.value = local.value.copy(message = null)
    }
}

// ---------------------------------------------------------------- Exercise editor

data class ExerciseEditorUiState(
    val loading: Boolean = true,
    val loadError: UserMessage? = null,
    val isNew: Boolean = true,
    val name: String = "",
    val bodyPart: BodyPart = BodyPart.CHEST,
    val category: ExerciseCategory = ExerciseCategory.WEIGHTED,
    val equipment: EquipmentType = EquipmentType.OTHER,
    /** Calorie reference, chosen from the verified Compendium list. Null means no calorie estimate. */
    val reference: CompendiumActivity? = null,
    val nameMissing: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val message: UserMessage? = null,
)

class ExerciseEditorViewModel(
    private val exerciseId: String?,
    private val library: ExerciseLibraryRepository,
    private val ids: IdGenerator,
) : ViewModel() {

    private val _state = MutableStateFlow(ExerciseEditorUiState(isNew = exerciseId == null))
    val state: StateFlow<ExerciseEditorUiState> = _state

    init {
        if (exerciseId == null) {
            _state.value = ExerciseEditorUiState(loading = false, isNew = true)
        } else {
            viewModelScope.launch {
                when (val lib = library.observe().first { it != DocumentState.Loading }) {
                    is DocumentState.Available -> {
                        val exercise = lib.value.exercises.firstOrNull { it.id == exerciseId }
                        _state.value = if (exercise == null) {
                            ExerciseEditorUiState(loading = false, isNew = false, loadError = UserMessage.NOT_FOUND)
                        } else {
                            ExerciseEditorUiState(
                                loading = false,
                                isNew = false,
                                name = exercise.name,
                                bodyPart = exercise.primaryBodyPart,
                                category = exercise.category,
                                equipment = exercise.equipment,
                                reference = exercise.compendium,
                            )
                        }
                    }
                    DocumentState.Missing -> _state.value = ExerciseEditorUiState(loading = false, isNew = false, loadError = UserMessage.NOT_FOUND)
                    is DocumentState.Failed -> _state.value = ExerciseEditorUiState(loading = false, isNew = false, loadError = lib.error.toUserMessage())
                    DocumentState.Loading -> Unit
                }
            }
        }
    }

    fun setName(text: String) = edit { it.copy(name = text, nameMissing = false) }

    fun setBodyPart(part: BodyPart) = edit { it.copy(bodyPart = part) }

    fun setCategory(category: ExerciseCategory) = edit { it.copy(category = category) }

    fun setEquipment(equipment: EquipmentType) = edit { it.copy(equipment = equipment) }

    fun setReference(reference: CompendiumActivity?) = edit { it.copy(reference = reference) }

    fun save() {
        val current = _state.value
        if (current.saving) return
        val name = current.name.trim()
        if (name.isEmpty()) {
            _state.value = current.copy(nameMissing = true)
            return
        }
        val exercise = Exercise(
            id = exerciseId ?: ids.newId(),
            name = name,
            primaryBodyPart = current.bodyPart,
            category = current.category,
            equipment = current.equipment,
            compendium = current.reference,
        )
        _state.value = current.copy(saving = true, message = null)
        viewModelScope.launch {
            when (val result = library.save(exercise)) {
                is DataResult.Ok -> _state.value = _state.value.copy(saving = false, saved = true)
                is DataResult.Err -> _state.value = _state.value.copy(saving = false, message = result.error.toUserMessage())
            }
        }
    }

    fun messageShown() = edit { it.copy(message = null) }

    private fun edit(transform: (ExerciseEditorUiState) -> ExerciseEditorUiState) {
        if (_state.value.saving) return
        _state.value = transform(_state.value)
    }
}

// ---------------------------------------------------------------- Workout block (one exercise in a session)

/** One set as typed. Empty text means not entered; nothing is defaulted. */
data class SetDraft(
    val key: String,
    val reps: String = "",
    val weight: String = "",
    val unit: WeightUnit = WeightUnit.KG,
    val duration: String = "",
    val distance: String = "",
    val speed: String = "",
    val incline: String = "",
)

data class WorkoutBlockUiState(
    val loading: Boolean = true,
    val loadError: UserMessage? = null,
    val isNew: Boolean = true,
    val exerciseName: String = "",
    val category: ExerciseCategory = ExerciseCategory.WEIGHTED,
    val sets: List<SetDraft> = emptyList(),
    val measuredMinutes: String = "",
    val restSeconds: String = "",
    val intensity: Intensity? = null,
    val notes: String = "",
    val previous: ExercisePerformance? = null,
    val previousEntry: WorkoutEntry? = null,
    val comparison: PerformanceComparison = PerformanceComparison(null, null, null),
    val records: PersonalRecords = PersonalRecords(null, null, null, 0),
    /** Calorie and duration estimate for the current inputs, or null when inputs are incomplete. */
    val preview: WorkoutEntry? = null,
    val issues: List<DomainIssue> = emptyList(),
    val sessionE1rm: Double? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val message: UserMessage? = null,
)

/**
 * One exercise block: sets (each with its own weight and repetitions), duration, rest, intensity and
 * the calorie preview from [WorkoutEntryFactory]. Previous performance is shown for comparison only.
 */
class WorkoutBlockViewModel(
    private val date: LocalDate,
    private val exerciseId: String?,
    private val entryId: String?,
    private val library: ExerciseLibraryRepository,
    private val workouts: WorkoutRepository,
    private val profiles: ProfileRepository,
    private val weights: WeightRepository,
    private val settings: SettingsRepository,
    private val targets: ProfileTargetsCalculator,
    private val clock: Clock,
    private val zone: ZoneId,
    private val ids: IdGenerator,
    private val estimator: MetCalorieEstimator = MetCalorieEstimator(),
) : ViewModel() {

    private val blockId: String = entryId ?: ids.newId()
    private var editing: WorkoutEntry? = null
    private var bodyWeightKg: Double? = null
    private var mode: CalorieMode = CalorieMode.NET
    private var reference: ExerciseRef? = null
    private var bodyPart: BodyPart = BodyPart.FULL_BODY
    private var defaultUnit: WeightUnit = WeightUnit.KG
    private var previousEntry: WorkoutEntry? = null
    private var allEntries: List<WorkoutEntry> = emptyList()

    private val _state = MutableStateFlow(WorkoutBlockUiState())
    val state: StateFlow<WorkoutBlockUiState> = _state

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val profile = (profiles.observe().first { it != DocumentState.Loading } as? DocumentState.Available)?.value
        val log = (weights.observe().first { it != DocumentState.Loading } as? DocumentState.Available)?.value
        val settingsValue = (settings.observe().first { it != DocumentState.Loading } as? DocumentState.Available)?.value
        mode = profile?.workoutCalorieMode ?: CalorieMode.NET
        bodyWeightKg = profile?.let { targets.summarize(it, log).effectiveWeight.kg }
        defaultUnit = settingsValue?.weightUnit ?: WeightUnit.KG
        allEntries = workouts.allEntries()

        if (entryId != null) {
            val entry = allEntries.firstOrNull { it.id == entryId && it.date == date }
            if (entry == null) {
                _state.value = WorkoutBlockUiState(loading = false, isNew = false, loadError = UserMessage.NOT_FOUND)
                return
            }
            editing = entry
            reference = entry.exercise
            bodyPart = entry.bodyPart
            setupReady(
                name = entry.exercise.name,
                category = entry.exercise.category,
                sets = entry.sets.map { set -> set.toDraft() },
                measured = entry.measuredDurationMin,
                rest = entry.restSec,
                intensity = entry.intensity,
                notes = entry.notes.orEmpty(),
                isNew = false,
            )
        } else {
            val exercise = (library.observe().first { it != DocumentState.Loading } as? DocumentState.Available)
                ?.value?.exercises?.firstOrNull { it.id == exerciseId }
            if (exercise == null) {
                _state.value = WorkoutBlockUiState(loading = false, loadError = UserMessage.NOT_FOUND)
                return
            }
            reference = ExerciseRef(exercise.id, exercise.name, exercise.category, exercise.equipment, exercise.compendium)
            bodyPart = exercise.primaryBodyPart
            setupReady(
                name = exercise.name,
                category = exercise.category,
                sets = listOf(SetDraft(key = ids.newId(), unit = defaultUnit)),
                measured = null,
                rest = null,
                intensity = null,
                notes = "",
                isNew = true,
            )
        }
    }

    private fun setupReady(
        name: String,
        category: ExerciseCategory,
        sets: List<SetDraft>,
        measured: Double?,
        rest: Int?,
        intensity: Intensity?,
        notes: String,
        isNew: Boolean,
    ) {
        val ref = reference ?: return
        previousEntry = ExercisePerformanceCalculator.previousSession(allEntries, ref, date)
        _state.value = WorkoutBlockUiState(
            loading = false,
            isNew = isNew,
            exerciseName = name,
            category = category,
            sets = sets,
            measuredMinutes = measured?.let { NumberText.input(it, maxDecimals = 1) }.orEmpty(),
            restSeconds = rest?.toString().orEmpty(),
            intensity = intensity,
            notes = notes,
            previous = previousEntry?.let { ExercisePerformanceCalculator.summarize(it) },
            previousEntry = previousEntry,
            records = ProgressiveOverload.personalRecords(allEntries, ref, before = date),
        )
        recompute()
    }

    fun setSetField(key: String, transform: (SetDraft) -> SetDraft) = edit { s ->
        s.copy(sets = s.sets.map { if (it.key == key) transform(it) else it })
    }

    fun addSet() = edit { s -> s.copy(sets = s.sets + SetDraft(key = ids.newId(), unit = defaultUnit)) }

    fun removeSet(key: String) = edit { s -> if (s.sets.size <= 1) s else s.copy(sets = s.sets.filterNot { it.key == key }) }

    fun duplicateSet(key: String) = edit { s ->
        val index = s.sets.indexOfFirst { it.key == key }
        if (index < 0) s else s.copy(sets = s.sets.toMutableList().apply { add(index + 1, get(index).copy(key = ids.newId())) })
    }

    fun setMeasured(text: String) = edit { it.copy(measuredMinutes = text) }

    fun setRest(text: String) = edit { it.copy(restSeconds = text) }

    fun setIntensity(value: Intensity?) = edit { it.copy(intensity = value) }

    fun setNotes(text: String) = edit { it.copy(notes = text) }

    fun save(onSaved: () -> Unit) {
        val current = _state.value
        val entry = current.preview ?: return
        if (current.saving) return
        _state.value = current.copy(saving = true, message = null)
        viewModelScope.launch {
            val result = if (editing != null) workouts.replace(entry) else workouts.add(entry)
            when (result) {
                is DataResult.Ok -> {
                    _state.value = _state.value.copy(saving = false, saved = true)
                    onSaved()
                }
                is DataResult.Err -> _state.value = _state.value.copy(saving = false, message = result.error.toUserMessage())
            }
        }
    }

    fun messageShown() = edit { it.copy(message = null) }

    private fun edit(transform: (WorkoutBlockUiState) -> WorkoutBlockUiState) {
        if (_state.value.saving || _state.value.loading) return
        _state.value = transform(_state.value)
        recompute()
    }

    /** Rebuilds the request from the drafts and runs the M2 factory, which is also what gets saved. */
    private fun recompute() {
        val current = _state.value
        val ref = reference ?: return
        val request = WorkoutRequest(
            id = blockId,
            date = date,
            loggedAt = editing?.loggedAt ?: clock.instant(),
            zoneId = zone.id,
            bodyPart = bodyPart,
            exercise = ref,
            sets = current.sets.mapIndexed { i, draft -> draft.toSet(i + 1, current.category) },
            measuredDurationMin = NumberText.parse(current.measuredMinutes),
            sessionDurationMin = null,
            restSec = current.restSeconds.toIntOrNull(),
            intensity = current.intensity,
            rpe = null,
            notes = current.notes,
        )
        val result = WorkoutEntryFactory.create(request, bodyWeightKg, mode, estimator)
        val (preview, issues) = when (result) {
            is CalcResult.Success -> result.value to result.warnings
            is CalcResult.Failure -> null to result.issues
        }
        _state.value = current.copy(
            preview = preview,
            issues = issues,
            comparison = preview?.let { ProgressiveOverload.compare(it, previousEntry) } ?: PerformanceComparison(null, null, null),
            sessionE1rm = preview?.let { ProgressiveOverload.sessionE1rm(it) },
        )
    }

    private fun WorkoutSet.toDraft() = SetDraft(
        key = ids.newId(),
        reps = reps?.toString().orEmpty(),
        weight = weight?.let { NumberText.input(it, maxDecimals = 2) }.orEmpty(),
        unit = weightUnit ?: defaultUnit,
        duration = durationMin?.let { NumberText.input(it, maxDecimals = 1) }.orEmpty(),
        distance = distanceKm?.let { NumberText.input(it, maxDecimals = 2) }.orEmpty(),
        speed = speedKmh?.let { NumberText.input(it, maxDecimals = 1) }.orEmpty(),
        incline = inclinePercent?.let { NumberText.input(it, maxDecimals = 1) }.orEmpty(),
    )

    private fun SetDraft.toSet(index: Int, category: ExerciseCategory): WorkoutSet {
        if (category == ExerciseCategory.CARDIO) {
            return WorkoutSet(
                index = index,
                durationMin = NumberText.parse(duration),
                distanceKm = NumberText.parse(distance),
                speedKmh = NumberText.parse(speed),
                inclinePercent = NumberText.parse(incline),
            )
        }
        val kg = NumberText.parse(weight)
        return WorkoutSet(
            index = index,
            reps = reps.trim().toIntOrNull(),
            weight = kg,
            weightUnit = if (kg != null) unit else null,
        )
    }
}

/** Catalogue of calorie references for the exercise editor. */
val CalorieReferenceOptions: List<CompendiumActivity?> = listOf<CompendiumActivity?>(null) + CompendiumMet.ALL


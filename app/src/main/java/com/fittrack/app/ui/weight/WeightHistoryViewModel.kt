package com.fittrack.app.ui.weight

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fittrack.app.domain.calc.ProfileTargetsCalculator
import com.fittrack.app.domain.calc.WeightSource
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.model.progress.WeightLog
import com.fittrack.app.domain.model.settings.AppSettings
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.ProfileRepository
import com.fittrack.app.domain.repository.SettingsRepository
import com.fittrack.app.domain.repository.WeightRepository
import com.fittrack.app.domain.units.BodyMeasurements
import com.fittrack.app.domain.usecase.IdGenerator
import com.fittrack.app.ui.common.FieldError
import com.fittrack.app.ui.common.NumberText
import com.fittrack.app.ui.common.UserMessage
import com.fittrack.app.ui.common.toFieldError
import com.fittrack.app.ui.common.toUserMessage
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WeightRow(val id: String, val date: LocalDate, val weightKg: Double)

data class WeightEditor(
    /** Null when adding a new measurement. */
    val editingId: String?,
    val date: LocalDate,
    val text: String,
    val weightError: FieldError? = null,
    val dateError: FieldError? = null,
    val saving: Boolean = false,
) {
    val isNew: Boolean get() = editingId == null
}

data class WeightHistoryUiState(
    val loading: Boolean = true,
    val loadError: UserMessage? = null,
    val unit: WeightUnit = WeightUnit.KG,
    val today: LocalDate? = null,
    /** Newest first. */
    val rows: List<WeightRow> = emptyList(),
    val currentKg: Double? = null,
    val currentFromBaseline: Boolean = false,
    val startingKg: Double? = null,
    val changeKg: Double? = null,
    val targetKg: Double? = null,
    val editor: WeightEditor? = null,
    val pendingDelete: WeightRow? = null,
    val deleting: Boolean = false,
    val message: UserMessage? = null,
)

/**
 * Weight history. Values are entered in the preferred unit and stored in kilograms. Policy: one
 * measurement per date (a second one is reported as a conflict, never merged or overwritten), no
 * future dates, and the last remaining measurement cannot be deleted (edit it instead).
 */
class WeightHistoryViewModel(
    private val weights: WeightRepository,
    private val profiles: ProfileRepository,
    private val settings: SettingsRepository,
    private val targets: ProfileTargetsCalculator,
    private val clock: Clock,
    private val ids: IdGenerator,
) : ViewModel() {

    private val _state = MutableStateFlow(WeightHistoryUiState())
    val state: StateFlow<WeightHistoryUiState> = _state.asStateFlow()

    private var log: WeightLog? = null

    init {
        viewModelScope.launch {
            combine(weights.observe(), profiles.observe(), settings.observe()) { w, p, s -> Triple(w, p, s) }
                .collect { (w, p, s) -> onData(w, p, s) }
        }
    }

    fun retry() = weights.retry()

    fun startAdd() = _state.update {
        if (it.editor != null) it else it.copy(editor = WeightEditor(editingId = null, date = LocalDate.now(clock), text = ""))
    }

    fun startEdit(id: String) = _state.update { s ->
        val row = s.rows.firstOrNull { it.id == id } ?: return@update s
        s.copy(editor = WeightEditor(id, row.date, NumberText.input(BodyMeasurements.fromKg(row.weightKg, s.unit), 1)))
    }

    fun onEditorDate(date: LocalDate) = updateEditor { it.copy(date = date, dateError = null) }

    fun onEditorText(text: String) = updateEditor { it.copy(text = NumberText.sanitize(text), weightError = null) }

    fun cancelEditor() = _state.update { if (it.editor?.saving == true) it else it.copy(editor = null) }

    fun saveEditor() {
        val s = _state.value
        val editor = s.editor ?: return
        if (editor.saving) return
        val value = NumberText.parse(editor.text)
        if (value == null) {
            updateEditor { it.copy(weightError = if (it.text.isBlank()) FieldError.REQUIRED else FieldError.NOT_A_NUMBER) }
            return
        }
        val now = clock.instant()
        val existing = editor.editingId?.let { id -> log?.entries?.firstOrNull { it.id == id } }
        val entry = WeightEntry(
            id = editor.editingId ?: ids.newId(),
            date = editor.date,
            weightKg = BodyMeasurements.toKg(value, s.unit),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        updateEditor { it.copy(saving = true) }
        viewModelScope.launch {
            val result = if (editor.isNew) weights.add(entry) else weights.edit(entry)
            when (result) {
                is DataResult.Ok -> _state.update { it.copy(editor = null, message = UserMessage.SAVED) }
                is DataResult.Err -> updateEditor { ed ->
                    val issues = result.error.issues
                    when (result.error.kind) {
                        DataErrorKind.CONFLICT -> ed.copy(saving = false, dateError = FieldError.DATE_TAKEN)
                        DataErrorKind.INVALID -> ed.copy(
                            saving = false,
                            weightError = issues.firstOrNull { it.field == "weightKg" }?.toFieldError(),
                            dateError = issues.firstOrNull { it.field == "date" }?.toFieldError(),
                        )
                        else -> {
                            _state.update { it.copy(message = result.error.toUserMessage()) }
                            ed.copy(saving = false)
                        }
                    }
                }
            }
        }
    }

    fun requestDelete(id: String) = _state.update { s ->
        val row = s.rows.firstOrNull { it.id == id } ?: return@update s
        if (s.rows.size == 1) s.copy(message = UserMessage.LAST_ENTRY) else s.copy(pendingDelete = row, editor = null)
    }

    fun cancelDelete() = _state.update { if (it.deleting) it else it.copy(pendingDelete = null) }

    fun confirmDelete() {
        val row = _state.value.pendingDelete ?: return
        if (_state.value.deleting) return
        _state.update { it.copy(deleting = true) }
        viewModelScope.launch {
            val result = weights.delete(row.id)
            _state.update {
                when (result) {
                    is DataResult.Ok -> it.copy(deleting = false, pendingDelete = null, message = UserMessage.DELETED)
                    is DataResult.Err -> it.copy(
                        deleting = false,
                        pendingDelete = null,
                        message = if (result.error.kind == DataErrorKind.CONFLICT) UserMessage.LAST_ENTRY else result.error.toUserMessage(),
                    )
                }
            }
        }
    }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    private fun updateEditor(change: (WeightEditor) -> WeightEditor) = _state.update { s -> s.editor?.let { s.copy(editor = change(it)) } ?: s }

    private fun onData(w: DocumentState<WeightLog>, p: DocumentState<Profile>, s: DocumentState<AppSettings>) {
        val unit = (s as? DocumentState.Available)?.value?.weightUnit ?: WeightUnit.KG
        val profile = (p as? DocumentState.Available)?.value
        when (w) {
            DocumentState.Loading -> Unit
            is DocumentState.Failed -> _state.update { it.copy(loading = false, loadError = w.error.toUserMessage(), unit = unit) }
            DocumentState.Missing, is DocumentState.Available -> {
                val current = (w as? DocumentState.Available)?.value ?: WeightLog()
                log = current
                val rows = current.newestFirst().map { WeightRow(it.id, it.date, it.weightKg) }
                val effective = profile?.let { targets.effectiveWeight(it, current) }
                val starting = current.earliest()?.weightKg ?: profile?.weightKg
                _state.update {
                    it.copy(
                        loading = false,
                        loadError = null,
                        unit = unit,
                        today = LocalDate.now(clock),
                        rows = rows,
                        currentKg = effective?.kg,
                        currentFromBaseline = effective?.source == WeightSource.PROFILE_BASELINE,
                        startingKg = starting,
                        changeKg = if (effective != null && starting != null) effective.kg - starting else null,
                        targetKg = profile?.goalWeightKg,
                    )
                }
            }
        }
    }
}

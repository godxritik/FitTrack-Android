package com.fittrack.app.ui.targets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fittrack.app.domain.calc.AutoUnavailableReason
import com.fittrack.app.domain.calc.CalorieTargetResult
import com.fittrack.app.domain.calc.MacroTargets
import com.fittrack.app.domain.calc.ProfileTargetsCalculator
import com.fittrack.app.domain.calc.TargetPolicy
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.MacroOverrides
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.progress.WeightLog
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.ProfileRepository
import com.fittrack.app.domain.repository.WeightRepository
import com.fittrack.app.domain.validation.ProfileValidator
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

enum class TargetField { MANUAL_TARGET, ADJUSTMENT, PROTEIN, CARBS, FAT, FIBRE }

/** Energy split of the macro targets. Fibre is shown separately and is not part of the split. */
data class MacroEnergy(val proteinKcal: Double, val carbsKcal: Double, val fatKcal: Double) {
    val totalKcal: Double get() = proteinKcal + carbsKcal + fatKcal

    companion object {
        /** Planning energy factors from the approved macro model (protein 4, carbohydrate 4, fat 9 kcal/g). */
        fun of(m: MacroTargets) = MacroEnergy(m.proteinG * 4.0, m.carbsG * 4.0, m.fatG * 9.0)
    }
}

data class TargetsUiState(
    val loading: Boolean = true,
    val loadError: UserMessage? = null,
    val goal: Goal? = null,
    val calorieMode: TargetMode = TargetMode.AUTO,
    val manualTarget: String = "",
    val adjustment: String = "",
    val defaultAdjustmentKcal: Double? = null,
    val excludesExercise: Boolean = false,
    val addBack: Boolean = false,
    val protein: String = "",
    val carbs: String = "",
    val fat: String = "",
    val fibre: String = "",
    /** Calculation for the values on screen (unsaved), from the domain calculators. */
    val automatic: CalorieTargetResult? = null,
    val autoUnavailable: AutoUnavailableReason? = null,
    val active: CalorieTargetResult? = null,
    val targetNeedsReview: Boolean = false,
    val macros: MacroTargets? = null,
    val macroEnergy: MacroEnergy? = null,
    val activityMultiplier: Double? = null,
    val errors: Map<TargetField, FieldError> = emptyMap(),
    val dirty: Boolean = false,
    val saving: Boolean = false,
    val canSave: Boolean = false,
    val saved: Boolean = false,
    val message: UserMessage? = null,
) {
    /** Exercise add-back is only possible with a manual target declared to exclude exercise (C-02). */
    val addBackEligible: Boolean get() = calorieMode == TargetMode.MANUAL && excludesExercise
}

/**
 * Calorie and macro target configuration. Every number on screen comes from the M2 calculators
 * run on an unsaved copy of the profile; nothing is calculated here. Saving writes only target
 * settings; the profile's other fields and the weight history are untouched.
 */
class TargetsViewModel(
    private val profiles: ProfileRepository,
    private val weights: WeightRepository,
    private val targets: ProfileTargetsCalculator,
    private val policy: TargetPolicy,
    private val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow(TargetsUiState())
    val state: StateFlow<TargetsUiState> = _state.asStateFlow()

    private var stored: Profile? = null
    private var log: WeightLog? = null

    init {
        viewModelScope.launch {
            combine(profiles.observe(), weights.observe()) { p, w -> p to w }.collect { (p, w) ->
                log = (w as? DocumentState.Available)?.value
                when (p) {
                    is DocumentState.Available -> onProfile(p.value)
                    is DocumentState.Failed -> _state.update { it.copy(loading = false, loadError = p.error.toUserMessage()) }
                    DocumentState.Missing -> _state.update { it.copy(loading = false, loadError = UserMessage.NOT_FOUND) }
                    DocumentState.Loading -> Unit
                }
            }
        }
    }

    fun onMode(mode: TargetMode) = edit { it.copy(calorieMode = mode) }
    fun onManualTarget(text: String) = edit { it.copy(manualTarget = NumberText.sanitize(text, 5).filter(Char::isDigit)) }
    fun onAdjustment(text: String) = edit { it.copy(adjustment = NumberText.sanitize(text, 4).filter(Char::isDigit)) }
    fun onExcludesExercise(value: Boolean) = edit { it.copy(excludesExercise = value) }
    fun onAddBack(value: Boolean) = edit { it.copy(addBack = value) }
    fun onProtein(text: String) = edit { it.copy(protein = NumberText.sanitize(text, 6)) }
    fun onCarbs(text: String) = edit { it.copy(carbs = NumberText.sanitize(text, 6)) }
    fun onFat(text: String) = edit { it.copy(fat = NumberText.sanitize(text, 6)) }
    fun onFibre(text: String) = edit { it.copy(fibre = NumberText.sanitize(text, 6)) }

    /** Clears every custom macro value so all macros are automatic again. */
    fun resetMacros() = edit { it.copy(protein = "", carbs = "", fat = "", fibre = "") }

    fun onSavedHandled() = _state.update { it.copy(saved = false) }
    fun onMessageShown() = _state.update { it.copy(message = null) }

    fun save() {
        val s = _state.value
        if (s.saving || !s.canSave) return
        val draft = draft(s) ?: return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val result = profiles.update { current ->
                current.copy(
                    calorieMode = draft.calorieMode,
                    manualCalorieTarget = draft.manualCalorieTarget,
                    goalAdjustmentKcal = draft.goalAdjustmentKcal,
                    manualTargetExcludesExercise = draft.manualTargetExcludesExercise,
                    remainingIncludesExercise = draft.remainingIncludesExercise,
                    macroOverrides = draft.macroOverrides,
                )
            }
            _state.update {
                when (result) {
                    is DataResult.Ok -> it.copy(saving = false, saved = true, dirty = false, message = UserMessage.SAVED)
                    is DataResult.Err -> it.copy(saving = false, message = result.error.toUserMessage())
                }
            }
        }
    }

    private fun onProfile(profile: Profile) {
        val first = stored == null
        stored = profile
        if (first || !_state.value.dirty) {
            _state.update { load(profile, it) }
        }
        recompute()
    }

    private fun load(p: Profile, s: TargetsUiState) = s.copy(
        loading = false,
        loadError = null,
        goal = p.goal,
        calorieMode = p.calorieMode,
        manualTarget = p.manualCalorieTarget?.let { NumberText.input(it, 0) }.orEmpty(),
        adjustment = p.goalAdjustmentKcal?.let { NumberText.input(it, 0) }.orEmpty(),
        excludesExercise = p.manualTargetExcludesExercise,
        addBack = p.remainingIncludesExercise,
        protein = p.macroOverrides.proteinG?.let { NumberText.input(it, 1) }.orEmpty(),
        carbs = p.macroOverrides.carbsG?.let { NumberText.input(it, 1) }.orEmpty(),
        fat = p.macroOverrides.fatG?.let { NumberText.input(it, 1) }.orEmpty(),
        fibre = p.macroOverrides.fibreG?.let { NumberText.input(it, 1) }.orEmpty(),
        dirty = false,
    )

    private fun edit(change: (TargetsUiState) -> TargetsUiState) {
        if (_state.value.saving || stored == null) return
        _state.update { change(it).copy(dirty = true) }
        recompute()
    }

    private fun recompute() = _state.update { s ->
        val base = stored ?: return@update s
        val errors = mutableMapOf<TargetField, FieldError>()
        fun check(field: TargetField, text: String) {
            if (text.isNotBlank() && NumberText.parse(text) == null) errors[field] = FieldError.NOT_A_NUMBER
        }
        check(TargetField.MANUAL_TARGET, s.manualTarget)
        check(TargetField.ADJUSTMENT, s.adjustment)
        check(TargetField.PROTEIN, s.protein)
        check(TargetField.CARBS, s.carbs)
        check(TargetField.FAT, s.fat)
        check(TargetField.FIBRE, s.fibre)
        if (s.calorieMode == TargetMode.MANUAL && s.manualTarget.isBlank()) errors[TargetField.MANUAL_TARGET] = FieldError.REQUIRED

        val defaultAdjustment = when (base.goal) {
            Goal.LOSE -> policy.deficitKcal
            Goal.GAIN -> policy.surplusKcal
            Goal.MAINTAIN -> null
        }
        val draft = if (errors.isEmpty()) draft(s) else null
        if (draft == null) {
            return@update s.copy(errors = errors, canSave = false, defaultAdjustmentKcal = defaultAdjustment)
        }
        val validation = ProfileValidator.validate(draft, LocalDate.now(clock))
        if (validation is CalcResult.Failure) {
            validation.issues.forEach { issue -> fieldFor(issue.field)?.let { errors[it] = issue.toFieldError() } }
        }
        val summary = targets.summarize(draft, log)
        summary.activeIssues.forEach { issue -> fieldFor(issue.field)?.let { errors[it] = issue.toFieldError() } }
        val macrosResult = summary.macros
        if (macrosResult is CalcResult.Failure) {
            val field = if (draft.macroOverrides.carbsG != null) TargetField.CARBS else TargetField.PROTEIN
            errors[field] = FieldError.MACROS_EXCEED_TARGET
        }
        val macros = macrosResult?.getOrNull()
        s.copy(
            errors = errors,
            automatic = summary.automatic,
            autoUnavailable = summary.automaticUnavailable,
            active = summary.active,
            targetNeedsReview = summary.activeWarnings.any { it.code == IssueCode.SUSPICIOUS_DATA },
            macros = macros,
            macroEnergy = macros?.let { MacroEnergy.of(it) },
            activityMultiplier = draft.activityLevel.multiplier,
            defaultAdjustmentKcal = defaultAdjustment,
            canSave = s.dirty && errors.isEmpty() && summary.active != null && macros != null,
        )
    }

    private fun draft(s: TargetsUiState): Profile? {
        val base = stored ?: return null
        fun value(text: String): Double? = text.takeIf { it.isNotBlank() }?.let { NumberText.parse(it) }
        return base.copy(
            calorieMode = s.calorieMode,
            manualCalorieTarget = value(s.manualTarget) ?: base.manualCalorieTarget.takeIf { s.calorieMode == TargetMode.AUTO },
            goalAdjustmentKcal = value(s.adjustment),
            manualTargetExcludesExercise = s.excludesExercise,
            remainingIncludesExercise = s.addBack,
            macroOverrides = MacroOverrides(value(s.protein), value(s.carbs), value(s.fat), value(s.fibre)),
        )
    }

    private fun fieldFor(domainField: String?): TargetField? = when (domainField) {
        "manualCalorieTarget" -> TargetField.MANUAL_TARGET
        "goalAdjustmentKcal" -> TargetField.ADJUSTMENT
        "proteinG" -> TargetField.PROTEIN
        "carbsG" -> TargetField.CARBS
        "fatG" -> TargetField.FAT
        "fibreG" -> TargetField.FIBRE
        else -> null
    }
}

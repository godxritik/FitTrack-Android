package com.fittrack.app.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fittrack.app.domain.calc.AutoUnavailableReason
import com.fittrack.app.domain.calc.ProfileTargetsCalculator
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.model.profile.ActivityLevel
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.ProfileRepository
import com.fittrack.app.domain.repository.SettingsRepository
import com.fittrack.app.domain.usecase.CreateProfile
import com.fittrack.app.domain.usecase.IdGenerator
import com.fittrack.app.domain.units.BodyMeasurements
import com.fittrack.app.domain.units.HeightUnit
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ProfileFormMode {
    /** Temporary M3 setup (replaced by onboarding in M12). */
    SETUP,
    EDIT,

    /** Explicit replacement of an unreadable profile, chosen by the user on the startup problem screen. */
    REPLACE_UNREADABLE,
}

enum class ProfileField { NAME, BIRTH_DATE, SEX, HEIGHT, WEIGHT, ACTIVITY, GOAL, GOAL_WEIGHT, MANUAL_TARGET }

data class ProfileFormUiState(
    val mode: ProfileFormMode,
    val loading: Boolean = false,
    val loadError: UserMessage? = null,
    val name: String = "",
    val birthDate: LocalDate? = null,
    val sex: Sex? = null,
    val heightUnit: HeightUnit = HeightUnit.CM,
    val heightCm: String = "",
    val heightFeet: String = "",
    val heightInches: String = "",
    val weightUnit: WeightUnit = WeightUnit.KG,
    val weight: String = "",
    val activity: ActivityLevel? = null,
    val goal: Goal? = null,
    val goalWeight: String = "",
    val calorieMode: TargetMode = TargetMode.AUTO,
    val manualTarget: String = "",
    val errors: Map<ProfileField, FieldError> = emptyMap(),
    /** Required fields that are still empty (shown as a summary under the save button). */
    val missing: List<ProfileField> = emptyList(),
    /** Set when the automatic target cannot be used for these inputs; a manual target is then required. */
    val autoUnavailable: AutoUnavailableReason? = null,
    val canSave: Boolean = false,
    val saving: Boolean = false,
    /** True once saved; the screen navigates and calls [ProfileFormViewModel.onSavedHandled]. */
    val saved: Boolean = false,
    val message: UserMessage? = null,
) {
    /** Weight is recorded only when the profile is created; afterwards it is managed in weight history. */
    val showsWeight: Boolean get() = mode != ProfileFormMode.EDIT
}

/**
 * Profile setup and editing. Fields are kept as text exactly as typed; parsing and validation run
 * on every change through the M2 validator, so the save button is enabled only for a valid profile.
 * On a failed save the input is kept and the user can retry.
 */
class ProfileFormViewModel(
    private val mode: ProfileFormMode,
    private val profiles: ProfileRepository,
    private val settings: SettingsRepository,
    private val createProfile: CreateProfile,
    private val targets: ProfileTargetsCalculator,
    private val clock: Clock,
    private val ids: IdGenerator,
) : ViewModel() {

    private val _state = MutableStateFlow(ProfileFormUiState(mode = mode, loading = true))
    val state: StateFlow<ProfileFormUiState> = _state.asStateFlow()

    private var original: Profile? = null

    /** Set after a successful save: further taps (before navigation completes) are ignored. */
    private var completed = false

    init {
        viewModelScope.launch {
            val prefs = settings.observe().first { it !is DocumentState.Loading }
            (prefs as? DocumentState.Available)?.value?.let { s ->
                _state.update { it.copy(heightUnit = s.heightUnit, weightUnit = s.weightUnit) }
            }
            if (mode == ProfileFormMode.EDIT) {
                when (val current = profiles.get()) {
                    is DocumentState.Available -> prefill(current.value)
                    is DocumentState.Failed -> _state.update { it.copy(loading = false, loadError = current.error.toUserMessage()) }
                    else -> _state.update { it.copy(loading = false, loadError = UserMessage.NOT_FOUND) }
                }
            } else {
                _state.update { it.copy(loading = false) }
            }
            revalidate()
        }
    }

    fun onName(value: String) = edit { it.copy(name = value.take(MAX_NAME + 1)) }
    fun onBirthDate(value: LocalDate) = edit { it.copy(birthDate = value) }
    fun onSex(value: Sex) = edit { it.copy(sex = value) }
    fun onHeightCm(value: String) = edit { it.copy(heightCm = NumberText.sanitize(value)) }
    fun onHeightFeet(value: String) = edit { it.copy(heightFeet = NumberText.sanitize(value, 2).filter(Char::isDigit)) }
    fun onHeightInches(value: String) = edit { it.copy(heightInches = NumberText.sanitize(value, 4)) }
    fun onWeight(value: String) = edit { it.copy(weight = NumberText.sanitize(value)) }
    fun onActivity(value: ActivityLevel) = edit { it.copy(activity = value) }
    fun onGoal(value: Goal) = edit { it.copy(goal = value) }
    fun onGoalWeight(value: String) = edit { it.copy(goalWeight = NumberText.sanitize(value)) }
    fun onCalorieMode(value: TargetMode) = edit { it.copy(calorieMode = value) }
    fun onManualTarget(value: String) = edit { it.copy(manualTarget = NumberText.sanitize(value, 5).filter(Char::isDigit)) }

    /** Switching units converts what was typed, so nothing the user entered is lost. */
    fun onHeightUnit(unit: HeightUnit) = edit { s ->
        if (unit == s.heightUnit) return@edit s
        val cm = parseHeightCm(s)
        when (unit) {
            HeightUnit.CM -> s.copy(heightUnit = unit, heightCm = cm?.let { NumberText.input(it, 1) } ?: "")
            HeightUnit.FT_IN -> {
                val fi = cm?.let { BodyMeasurements.cmToFeetInches(it, 1) }
                s.copy(heightUnit = unit, heightFeet = fi?.feet?.toString() ?: "", heightInches = fi?.let { NumberText.input(it.inches, 1) } ?: "")
            }
        }
    }

    fun onWeightUnit(unit: WeightUnit) = edit { s ->
        if (unit == s.weightUnit) return@edit s
        fun convert(text: String) = NumberText.parse(text)?.let { NumberText.input(BodyMeasurements.fromKg(BodyMeasurements.toKg(it, s.weightUnit), unit), 1) } ?: text
        s.copy(weightUnit = unit, weight = convert(s.weight), goalWeight = convert(s.goalWeight))
    }

    fun onSavedHandled() = _state.update { it.copy(saved = false) }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    fun save() {
        val current = _state.value
        if (completed || current.saving || !current.canSave) return
        val candidate = buildProfile(current) ?: return
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val result: DataResult<*> = when (mode) {
                ProfileFormMode.SETUP -> createProfile(candidate)
                ProfileFormMode.REPLACE_UNREADABLE -> createProfile.replacingUnreadable(candidate)
                ProfileFormMode.EDIT -> profiles.update { stored ->
                    stored.copy(
                        name = candidate.name,
                        birthDate = candidate.birthDate,
                        sex = candidate.sex,
                        heightCm = candidate.heightCm,
                        activityLevel = candidate.activityLevel,
                        goal = candidate.goal,
                        goalWeightKg = candidate.goalWeightKg,
                        calorieMode = candidate.calorieMode,
                        manualCalorieTarget = candidate.manualCalorieTarget,
                    )
                }
            }
            when (result) {
                is DataResult.Ok -> {
                    completed = true
                    _state.update { it.copy(saving = false, saved = true) }
                }
                is DataResult.Err -> _state.update { s ->
                    val fieldErrors = if (result.error.kind == DataErrorKind.INVALID) mapIssues(result.error.issues.map { it.field to it.toFieldError() }) else emptyMap()
                    s.copy(saving = false, errors = s.errors + fieldErrors, message = result.error.toUserMessage())
                }
            }
        }
    }

    private fun prefill(profile: Profile) {
        original = profile
        _state.update { s ->
            val fi = BodyMeasurements.cmToFeetInches(profile.heightCm, 1)
            s.copy(
                loading = false,
                name = profile.name.orEmpty(),
                birthDate = profile.birthDate,
                sex = profile.sex,
                heightCm = NumberText.input(profile.heightCm, 1),
                heightFeet = fi.feet.toString(),
                heightInches = NumberText.input(fi.inches, 1),
                activity = profile.activityLevel,
                goal = profile.goal,
                goalWeight = profile.goalWeightKg?.let { NumberText.input(BodyMeasurements.fromKg(it, s.weightUnit), 1) }.orEmpty(),
                calorieMode = profile.calorieMode,
                manualTarget = profile.manualCalorieTarget?.let { NumberText.input(it, 0) }.orEmpty(),
            )
        }
    }

    private fun edit(change: (ProfileFormUiState) -> ProfileFormUiState) {
        if (_state.value.saving) return
        _state.update(change)
        revalidate()
    }

    private fun revalidate() = _state.update { s -> validate(s) }

    private fun validate(s: ProfileFormUiState): ProfileFormUiState {
        val errors = mutableMapOf<ProfileField, FieldError>()
        val missing = mutableListOf<ProfileField>()
        if (s.name.trim().length > MAX_NAME) errors[ProfileField.NAME] = FieldError.TOO_LONG
        if (s.birthDate == null) missing += ProfileField.BIRTH_DATE
        if (s.sex == null) missing += ProfileField.SEX

        val heightEmpty = when (s.heightUnit) {
            HeightUnit.CM -> s.heightCm.isBlank()
            HeightUnit.FT_IN -> s.heightFeet.isBlank()
        }
        if (heightEmpty) missing += ProfileField.HEIGHT else if (parseHeightCm(s) == null) errors[ProfileField.HEIGHT] = FieldError.NOT_A_NUMBER

        if (s.showsWeight) {
            if (s.weight.isBlank()) missing += ProfileField.WEIGHT else if (NumberText.parse(s.weight) == null) errors[ProfileField.WEIGHT] = FieldError.NOT_A_NUMBER
        }
        if (s.activity == null) missing += ProfileField.ACTIVITY
        if (s.goal == null) missing += ProfileField.GOAL
        if (s.goalWeight.isNotBlank() && NumberText.parse(s.goalWeight) == null) errors[ProfileField.GOAL_WEIGHT] = FieldError.NOT_A_NUMBER
        if (s.calorieMode == TargetMode.MANUAL) {
            if (s.manualTarget.isBlank()) missing += ProfileField.MANUAL_TARGET
            else if (NumberText.parse(s.manualTarget) == null) errors[ProfileField.MANUAL_TARGET] = FieldError.NOT_A_NUMBER
        }

        val today = LocalDate.now(clock)
        var unavailable = targets.earlyUnavailability(s.sex, s.birthDate, today)
        if (missing.isEmpty() && errors.isEmpty()) {
            buildProfile(s)?.let { candidate ->
                val result = ProfileValidator.validate(candidate, today)
                if (result is CalcResult.Failure) errors += mapIssues(result.issues.map { it.field to it.toFieldError() })
                if (errors.isEmpty() && unavailable == null) unavailable = targets.summarize(candidate.copy(calorieMode = TargetMode.AUTO), null).automaticUnavailable
            }
        }
        val needsManual = unavailable != null && s.calorieMode == TargetMode.AUTO
        return s.copy(
            errors = errors,
            missing = missing,
            autoUnavailable = unavailable,
            canSave = !s.loading && s.loadError == null && missing.isEmpty() && errors.isEmpty() && !needsManual,
        )
    }

    private fun buildProfile(s: ProfileFormUiState): Profile? {
        val birthDate = s.birthDate ?: return null
        val sex = s.sex ?: return null
        val activity = s.activity ?: return null
        val goal = s.goal ?: return null
        val heightCm = parseHeightCm(s) ?: return null
        val weightKg = if (s.showsWeight) {
            NumberText.parse(s.weight)?.let { BodyMeasurements.toKg(it, s.weightUnit) } ?: return null
        } else {
            original?.weightKg ?: return null
        }
        val goalWeightKg = s.goalWeight.takeIf { it.isNotBlank() }?.let { text ->
            NumberText.parse(text)?.let { BodyMeasurements.toKg(it, s.weightUnit) } ?: return null
        }
        val manual = s.manualTarget.takeIf { it.isNotBlank() }?.let { NumberText.parse(it) ?: return null }
        val now = clock.instant()
        val base = original
        return Profile(
            id = base?.id ?: ids.newId(),
            name = s.name.trim().takeIf { it.isNotEmpty() },
            birthDate = birthDate,
            sex = sex,
            heightCm = heightCm,
            weightKg = weightKg,
            activityLevel = activity,
            goal = goal,
            goalWeightKg = goalWeightKg,
            calorieMode = s.calorieMode,
            // Keep a stored manual target when the user switches to automatic, so switching back restores it.
            manualCalorieTarget = manual ?: base?.manualCalorieTarget,
            goalAdjustmentKcal = base?.goalAdjustmentKcal,
            macroOverrides = base?.macroOverrides ?: com.fittrack.app.domain.model.profile.MacroOverrides(),
            manualTargetExcludesExercise = base?.manualTargetExcludesExercise ?: false,
            remainingIncludesExercise = base?.remainingIncludesExercise ?: false,
            workoutCalorieMode = base?.workoutCalorieMode ?: com.fittrack.app.domain.model.workout.CalorieMode.NET,
            createdAt = base?.createdAt ?: now,
            updatedAt = now,
        )
    }

    private fun parseHeightCm(s: ProfileFormUiState): Double? = when (s.heightUnit) {
        HeightUnit.CM -> NumberText.parse(s.heightCm)
        HeightUnit.FT_IN -> {
            val feet = NumberText.parse(s.heightFeet)
            val inches = if (s.heightInches.isBlank()) 0.0 else NumberText.parse(s.heightInches)
            if (feet == null || inches == null || inches >= 12.0) null else BodyMeasurements.feetInchesToCm(feet, inches)
        }
    }

    private fun mapIssues(issues: List<Pair<String?, FieldError>>): Map<ProfileField, FieldError> =
        issues.mapNotNull { (field, error) -> fieldFor(field)?.let { it to error } }.toMap()

    private fun fieldFor(domainField: String?): ProfileField? = when (domainField) {
        "birthDate" -> ProfileField.BIRTH_DATE
        "heightCm" -> ProfileField.HEIGHT
        "weightKg" -> ProfileField.WEIGHT
        "goalWeightKg" -> ProfileField.GOAL_WEIGHT
        "manualCalorieTarget" -> ProfileField.MANUAL_TARGET
        "name" -> ProfileField.NAME
        else -> null
    }

    companion object {
        const val MAX_NAME = 60
    }
}

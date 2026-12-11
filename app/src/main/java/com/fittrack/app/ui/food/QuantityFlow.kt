package com.fittrack.app.ui.food

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.model.food.FoodState
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.log.FoodLogFactory
import com.fittrack.app.domain.model.log.FoodLogRequest
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.FoodLibraryRepository
import com.fittrack.app.domain.units.ConversionMethod
import com.fittrack.app.domain.units.MeasurementUnit
import com.fittrack.app.domain.units.ServingUnit
import com.fittrack.app.domain.units.UnitOption
import com.fittrack.app.domain.units.UnitOptions
import com.fittrack.app.ui.common.NumberText
import com.fittrack.app.ui.common.UserMessage
import com.fittrack.app.ui.common.toUserMessage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The information the user still has to give before an entry can be created. */
enum class MissingInput { QUANTITY, UNIT, PREPARATION, DENSITY, SERVING_WEIGHT, UNIT_LABEL }

/**
 * What the user typed in the quantity sheet. Nothing is prefilled: [quantity] and [unit] start empty
 * and are required. The only exception is editing an existing entry, which starts from that entry's values.
 */
data class QuantityDraft(
    val date: LocalDate,
    val meal: Meal,
    val quantity: String = "",
    val unit: MeasurementUnit? = null,
    val unitLabel: String = "",
    val preparation: Preparation? = null,
    val otherLabel: String = "",
    /** Only asked when a volume unit is chosen and the food has no density. */
    val density: String = "",
    /** Only asked when a serving unit is chosen and the food has no verified weight for it. */
    val servingGrams: String = "",
    val notes: String = "",
    /** Save the density or serving weight typed here to the food (optional; unchecked by default). */
    val remember: Boolean = false,
)

/** Everything needed to create or replace one entry, independent of storage. */
data class LogTarget(
    val entryId: String,
    val loggedAt: Instant,
    val foodId: String?,
    val foodName: String,
    val states: List<FoodState>,
    val editing: Boolean,
)

sealed interface DraftCheck {
    data class Ready(val entry: FoodLogEntry) : DraftCheck

    /** [missing] is null when the input is incomplete for a reason the sheet already shows. */
    data class Blocked(val missing: MissingInput?) : DraftCheck
}

/** Pure checking of a draft. Uses the same [FoodLogFactory] that saves, so the preview is the saved value. */
object QuantityDrafts {

    fun resolveState(target: LogTarget, draft: QuantityDraft): FoodState? {
        if (target.states.size == 1) return target.states.single()
        val preparation = draft.preparation ?: return null
        val label = draft.otherLabel.trim().takeIf { it.isNotEmpty() }
        return target.states.firstOrNull {
            it.preparation == preparation && (preparation != Preparation.OTHER || it.otherLabel?.trim() == label)
        }
    }

    fun check(target: LogTarget, draft: QuantityDraft, zone: ZoneId): DraftCheck {
        val quantity = NumberText.parse(draft.quantity)
        if (quantity == null || quantity <= 0.0) return DraftCheck.Blocked(MissingInput.QUANTITY)
        val unit = draft.unit ?: return DraftCheck.Blocked(MissingInput.UNIT)
        val base = resolveState(target, draft) ?: return DraftCheck.Blocked(MissingInput.PREPARATION)
        val label = if (unit == MeasurementUnit.CUSTOM) draft.unitLabel.trim().takeIf { it.isNotEmpty() } else null
        if (unit == MeasurementUnit.CUSTOM && label == null) return DraftCheck.Blocked(MissingInput.UNIT_LABEL)

        val density = NumberText.parse(draft.density)?.takeIf { it > 0.0 } ?: base.densityGPerMl
        val typedServing = NumberText.parse(draft.servingGrams)?.takeIf { it > 0.0 && unit.isServingBased }
        val serving = typedServing?.let { ServingUnit(unit, label, it, verified = true) }
        val servings = base.servingUnits.filterNot { it.unit == unit && (unit != MeasurementUnit.CUSTOM || it.label == label) }
        val state = base.copy(densityGPerMl = density, servingUnits = servings + listOfNotNull(serving))

        val request = FoodLogRequest(
            id = target.entryId,
            date = draft.date,
            loggedAt = target.loggedAt,
            zoneId = zone,
            meal = draft.meal,
            foodId = target.foodId,
            foodName = target.foodName,
            state = state,
            quantity = quantity,
            unit = unit,
            unitLabel = label,
            notes = draft.notes.takeIf { it.isNotBlank() },
        )
        return when (val result = FoodLogFactory.create(request)) {
            is CalcResult.Success -> DraftCheck.Ready(result.value)
            is CalcResult.Failure -> DraftCheck.Blocked(missingFor(result.issues))
        }
    }

    private fun missingFor(issues: List<DomainIssue>): MissingInput? = when (issues.firstOrNull()?.field) {
        "densityGPerMl" -> MissingInput.DENSITY
        "servingUnit" -> MissingInput.SERVING_WEIGHT
        "unitLabel" -> MissingInput.UNIT_LABEL
        "preparation" -> MissingInput.PREPARATION
        "quantity" -> MissingInput.QUANTITY
        else -> null
    }
}

/** Snapshot-based target for editing: the entry's own per-100 g values and conversions, never the current library. */
fun editTargetFor(entry: FoodLogEntry): LogTarget {
    val conversion = entry.conversion
    val serving = if (conversion.method == ConversionMethod.VERIFIED_SERVING) {
        listOf(ServingUnit(entry.unit, conversion.servingLabel, conversion.gramsPerEnteredUnit, verified = true))
    } else {
        emptyList()
    }
    val state = FoodState(
        preparation = entry.preparation,
        otherLabel = entry.preparationLabel,
        per100g = entry.per100g,
        densityGPerMl = conversion.densityGPerMl,
        servingUnits = serving,
    )
    return LogTarget(entry.id, entry.loggedAt, entry.foodId, entry.foodName, listOf(state), editing = true)
}

/** Draft that reproduces an existing entry's inputs for editing. */
fun editDraftFor(entry: FoodLogEntry): QuantityDraft = QuantityDraft(
    date = entry.date,
    meal = entry.meal,
    quantity = NumberText.input(entry.quantity, maxDecimals = 6),
    unit = entry.unit,
    unitLabel = entry.unitLabel.orEmpty(),
    preparation = entry.preparation,
    otherLabel = entry.preparationLabel.orEmpty(),
    notes = entry.notes.orEmpty(),
)

data class QuantitySheet(
    val target: LogTarget,
    val draft: QuantityDraft,
    val options: List<UnitOption>,
    val check: DraftCheck,
    val saving: Boolean = false,
    val message: UserMessage? = null,
)

/**
 * Shared state of the quantity sheet used by the picker and the day log. ViewModels own it; the
 * composable only renders [sheet] and forwards edits.
 */
class QuantityFlow(private val scope: CoroutineScope, private val zone: ZoneId) {

    private val _sheet = MutableStateFlow<QuantitySheet?>(null)
    val sheet: StateFlow<QuantitySheet?> = _sheet.asStateFlow()

    fun open(target: LogTarget, draft: QuantityDraft) {
        _sheet.value = build(target, draft, saving = false, message = null)
    }

    fun update(transform: (QuantityDraft) -> QuantityDraft) {
        val current = _sheet.value ?: return
        if (current.saving) return
        _sheet.value = build(current.target, transform(current.draft), saving = false, message = null)
    }

    fun dismiss() {
        if (_sheet.value?.saving != true) _sheet.value = null
    }

    /**
     * Confirms the entry. With [QuantityDraft.remember] set, the typed conversion is saved to the food
     * first: if that fails, nothing is written and the sheet stays open. Entries always keep their own snapshots.
     * [save] runs once per confirmation; repeated taps while saving are ignored.
     */
    fun confirm(
        save: suspend (FoodLogEntry, Boolean) -> DataResult<FoodLogEntry>,
        remember: suspend (FoodLogEntry, QuantityDraft) -> DataResult<Unit>,
        onSaved: () -> Unit,
    ) {
        val current = _sheet.value ?: return
        val ready = current.check as? DraftCheck.Ready ?: return
        if (current.saving) return
        _sheet.value = current.copy(saving = true, message = null)
        scope.launch {
            if (current.draft.remember) {
                val remembered = remember(ready.entry, current.draft)
                if (remembered is DataResult.Err) {
                    _sheet.value = _sheet.value?.copy(saving = false, message = remembered.error.toUserMessage())
                    return@launch
                }
            }
            when (val result = save(ready.entry, current.target.editing)) {
                is DataResult.Ok -> {
                    _sheet.value = null
                    onSaved()
                }
                is DataResult.Err -> _sheet.value = _sheet.value?.copy(saving = false, message = result.error.toUserMessage())
            }
        }
    }

    private fun build(target: LogTarget, draft: QuantityDraft, saving: Boolean, message: UserMessage?): QuantitySheet {
        val resolved = QuantityDrafts.resolveState(target, draft) ?: target.states.first()
        return QuantitySheet(
            target = target,
            draft = draft,
            options = UnitOptions.available(resolved),
            check = QuantityDrafts.check(target, draft, zone),
            saving = saving,
            message = message,
        )
    }
}

/**
 * Saves a density or serving weight the user typed for a missing conversion onto the matching food
 * preparation state. Only the food's conversions change; log entries keep the snapshots they were saved with.
 */
suspend fun rememberConversion(library: FoodLibraryRepository, entry: FoodLogEntry, draft: QuantityDraft): DataResult<Unit> {
    val foodId = entry.foodId ?: return DataResult.Ok(Unit)
    val density = if (entry.conversion.method == ConversionMethod.FIXED_VOLUME_WITH_DENSITY) {
        NumberText.parse(draft.density)?.takeIf { it > 0.0 }
    } else {
        null
    }
    val serving = if (entry.conversion.method == ConversionMethod.VERIFIED_SERVING) {
        NumberText.parse(draft.servingGrams)?.takeIf { it > 0.0 }
    } else {
        null
    }
    if (density == null && serving == null) return DataResult.Ok(Unit)
    val lib = library.observe().first { it != DocumentState.Loading } as? DocumentState.Available
    val food = lib?.value?.foods?.firstOrNull { it.id == foodId } ?: return DataResult.Ok(Unit)
    val states = food.states.map { state ->
        val samePreparation = state.preparation == entry.preparation &&
            (entry.preparation != Preparation.OTHER || state.otherLabel?.trim() == entry.preparationLabel?.trim())
        if (!samePreparation) {
            state
        } else {
            state.copy(
                densityGPerMl = density ?: state.densityGPerMl,
                servingUnits = if (serving == null) {
                    state.servingUnits
                } else {
                    state.servingUnits.filterNot {
                        it.unit == entry.unit && (entry.unit != MeasurementUnit.CUSTOM || it.label == entry.unitLabel)
                    } + ServingUnit(entry.unit, entry.unitLabel.takeIf { entry.unit == MeasurementUnit.CUSTOM }, serving, verified = true)
                },
            )
        }
    }
    return when (val saved = library.save(food.copy(states = states))) {
        is DataResult.Ok -> DataResult.Ok(Unit)
        is DataResult.Err -> saved
    }
}

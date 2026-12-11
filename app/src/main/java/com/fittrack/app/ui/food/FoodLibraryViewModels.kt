package com.fittrack.app.ui.food

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fittrack.app.domain.calc.FoodSearch
import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.food.FoodCategory
import com.fittrack.app.domain.model.food.FoodSource
import com.fittrack.app.domain.model.food.FoodState
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientProfile
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.FavouritesRepository
import com.fittrack.app.domain.repository.FoodLibraryRepository
import com.fittrack.app.domain.units.MeasurementUnit
import com.fittrack.app.domain.units.ServingUnit
import com.fittrack.app.domain.units.UnitOptions
import com.fittrack.app.domain.usecase.IdGenerator
import com.fittrack.app.ui.common.NumberText
import com.fittrack.app.ui.common.UserMessage
import com.fittrack.app.ui.common.toUserMessage
import java.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Library

data class FoodLibraryUiState(
    val loading: Boolean = true,
    val loadError: UserMessage? = null,
    val query: String = "",
    val foods: List<Food> = emptyList(),
    val totalCount: Int = 0,
    val favouriteIds: Set<String> = emptySet(),
    val pendingDelete: Food? = null,
    val message: UserMessage? = null,
)

/** Food library list with search, favourites and deletion. Deleting a food never touches past log entries. */
class FoodLibraryViewModel(
    private val library: FoodLibraryRepository,
    private val favourites: FavouritesRepository,
) : ViewModel() {

    private data class Local(val query: String = "", val pendingDelete: Food? = null, val message: UserMessage? = null)

    private val local = MutableStateFlow(Local())

    val state: StateFlow<FoodLibraryUiState> = combine(library.observe(), favourites.observe(), local) { lib, fav, l ->
        val favIds = (fav as? DocumentState.Available)?.value?.favourites?.map { it.foodId }?.toSet().orEmpty()
        when (lib) {
            DocumentState.Loading -> FoodLibraryUiState(loading = true)
            DocumentState.Missing -> FoodLibraryUiState(loading = false)
            is DocumentState.Failed -> FoodLibraryUiState(loading = false, loadError = lib.error.toUserMessage())
            is DocumentState.Available -> FoodLibraryUiState(
                loading = false,
                query = l.query,
                foods = FoodSearch.search(lib.value.foods, l.query),
                totalCount = lib.value.foods.size,
                favouriteIds = favIds,
                pendingDelete = l.pendingDelete,
                message = l.message,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoodLibraryUiState())

    fun setQuery(text: String) = local.update { it.copy(query = text) }

    fun toggleFavourite(food: Food) {
        val isFavourite = food.id in state.value.favouriteIds
        viewModelScope.launch {
            if (favourites.set(food.id, !isFavourite) is DataResult.Err) {
                local.update { it.copy(message = UserMessage.SAVE_FAILED) }
            }
        }
    }

    fun requestDelete(food: Food) = local.update { it.copy(pendingDelete = food) }

    fun cancelDelete() = local.update { it.copy(pendingDelete = null) }

    fun confirmDelete() {
        val food = local.value.pendingDelete ?: return
        viewModelScope.launch {
            val message = when (val result = library.delete(food.id)) {
                is DataResult.Ok -> UserMessage.DELETED
                is DataResult.Err -> result.error.toUserMessage()
            }
            local.update { it.copy(pendingDelete = null, message = message) }
        }
    }

    fun messageShown() = local.update { it.copy(message = null) }

    private fun MutableStateFlow<Local>.update(transform: (Local) -> Local) {
        value = transform(value)
    }
}

// ---------------------------------------------------------------- Editor

/** One nutrient-value text field per entry; blank means unknown (never zero). */
data class ServingDraft(val key: String, val unit: MeasurementUnit, val label: String = "", val grams: String = "")

data class StateDraft(
    val key: String,
    val preparation: Preparation = Preparation.RAW,
    val otherLabel: String = "",
    val values: Map<NutrientId, String> = emptyMap(),
    val density: String = "",
    val servings: List<ServingDraft> = emptyList(),
)

data class FoodEditorUiState(
    val loading: Boolean = true,
    val loadError: UserMessage? = null,
    val isNew: Boolean = true,
    val name: String = "",
    val alternatives: String = "",
    val category: FoodCategory = FoodCategory.OTHER,
    val states: List<StateDraft> = emptyList(),
    /** Field keys that failed validation: "name", "value:<state>:<nutrient>", "density:<state>", "grams:<serving>". */
    val invalid: Set<String> = emptySet(),
    val saving: Boolean = false,
    val saved: Boolean = false,
    val message: UserMessage? = null,
)

/**
 * Create or edit a food. Values are typed as text and parsed only on save, so partial input is
 * never stored. Blank values stay unknown; nothing is estimated or defaulted.
 */
class FoodEditorViewModel(
    private val foodId: String?,
    private val library: FoodLibraryRepository,
    private val clock: Clock,
    private val ids: IdGenerator,
) : ViewModel() {

    private val _state = MutableStateFlow(FoodEditorUiState(isNew = foodId == null))
    val state: StateFlow<FoodEditorUiState> = _state


    init {
        if (foodId == null) {
            _state.value = FoodEditorUiState(loading = false, isNew = true, states = listOf(newStateDraft()))
        } else {
            viewModelScope.launch {
                when (val lib = library.observe().first { it != DocumentState.Loading }) {
                    is DocumentState.Available -> {
                        val food = lib.value.foods.firstOrNull { it.id == foodId }
                        _state.value = if (food == null) {
                            FoodEditorUiState(loading = false, isNew = false, loadError = UserMessage.NOT_FOUND)
                        } else {
                            FoodEditorUiState(
                                loading = false,
                                isNew = false,
                                name = food.name,
                                alternatives = food.alternativeNames.joinToString(", "),
                                category = food.category,
                                states = food.states.map { it.toDraft() },
                            )
                        }
                    }
                    DocumentState.Missing -> _state.value = FoodEditorUiState(loading = false, isNew = false, loadError = UserMessage.NOT_FOUND)
                    is DocumentState.Failed -> _state.value = FoodEditorUiState(loading = false, isNew = false, loadError = lib.error.toUserMessage())
                    DocumentState.Loading -> Unit
                }
            }
        }
    }

    fun setName(text: String) = edit { it.copy(name = text) }

    fun setAlternatives(text: String) = edit { it.copy(alternatives = text) }

    fun addState() = edit { it.copy(states = it.states + newStateDraft()) }

    fun removeState(key: String) = edit { it.copy(states = it.states.filterNot { s -> s.key == key }) }

    fun setPreparation(key: String, preparation: Preparation) = updateState(key) { it.copy(preparation = preparation) }

    fun setOtherLabel(key: String, text: String) = updateState(key) { it.copy(otherLabel = text) }

    fun setValue(key: String, nutrient: NutrientId, text: String) = updateState(key) { it.copy(values = it.values + (nutrient to text)) }

    fun setDensity(key: String, text: String) = updateState(key) { it.copy(density = text) }

    fun addServing(key: String) = updateState(key) {
        it.copy(servings = it.servings + ServingDraft(newKey(), UnitOptions.SERVING_KINDS.first()))
    }

    fun removeServing(key: String, servingKey: String) = updateState(key) { s -> s.copy(servings = s.servings.filterNot { it.key == servingKey }) }

    /** Cycles through the serving kinds; a user-chosen kind, never a preset weight. */
    fun nextServingUnit(key: String, servingKey: String) = updateState(key) { s ->
        s.copy(servings = s.servings.map { sv ->
            if (sv.key != servingKey) sv else {
                val kinds = UnitOptions.SERVING_KINDS
                sv.copy(unit = kinds[(kinds.indexOf(sv.unit) + 1) % kinds.size])
            }
        })
    }

    fun setServingLabel(key: String, servingKey: String, text: String) = updateServing(key, servingKey) { it.copy(label = text) }

    fun setServingGrams(key: String, servingKey: String, text: String) = updateServing(key, servingKey) { it.copy(grams = text) }

    fun save() {
        val current = _state.value
        if (current.saving) return
        val invalid = mutableSetOf<String>()
        val name = current.name.trim()
        if (name.isEmpty()) invalid += "name"

        val states = current.states.map { st ->
            val values = mutableMapOf<NutrientId, Double>()
            for ((nutrient, text) in st.values) {
                if (text.isBlank()) continue
                val parsed = NumberText.parse(text)
                if (parsed == null) invalid += "value:${st.key}:${nutrient.name}" else values[nutrient] = parsed
            }
            val density = if (st.density.isBlank()) null else NumberText.parse(st.density).also {
                if (it == null) invalid += "density:${st.key}"
            }
            val servings = st.servings.mapNotNull { sv ->
                val grams = NumberText.parse(sv.grams)
                if (grams == null) {
                    invalid += "grams:${sv.key}"
                    null
                } else {
                    ServingUnit(
                        unit = sv.unit,
                        label = sv.label.trim().takeIf { sv.unit == MeasurementUnit.CUSTOM && it.isNotEmpty() },
                        gramsPerUnit = grams,
                        verified = true, // typed by the user for this food; still shown as the user's own value
                    )
                }
            }
            FoodState(
                preparation = st.preparation,
                otherLabel = st.otherLabel.trim().takeIf { st.preparation == Preparation.OTHER && it.isNotEmpty() },
                per100g = NutrientProfile(values),
                densityGPerMl = density,
                servingUnits = servings,
            )
        }
        if (invalid.isNotEmpty()) {
            _state.value = current.copy(invalid = invalid)
            return
        }

        val now = clock.instant()
        val food = Food(
            id = foodId ?: ids.newId(),
            name = name,
            alternativeNames = current.alternatives.split(',').map { it.trim() }.filter { it.isNotEmpty() },
            category = current.category,
            source = FoodSource.MANUAL,
            states = states,
            createdAt = now,
            updatedAt = now,
        )
        _state.value = current.copy(saving = true, invalid = emptySet(), message = null)
        viewModelScope.launch {
            when (val result = library.save(food)) {
                is DataResult.Ok -> _state.value = _state.value.copy(saving = false, saved = true)
                is DataResult.Err -> _state.value = _state.value.copy(saving = false, message = result.error.toUserMessage())
            }
        }
    }

    fun setCategory(category: FoodCategory) = edit { it.copy(category = category) }

    fun messageShown() = edit { it.copy(message = null) }

    private fun newKey() = ids.newId()

    private fun newStateDraft() = StateDraft(key = newKey())

    private fun edit(transform: (FoodEditorUiState) -> FoodEditorUiState) {
        if (_state.value.saving) return
        _state.value = transform(_state.value)
    }

    private fun updateState(key: String, transform: (StateDraft) -> StateDraft) = edit { s ->
        s.copy(states = s.states.map { if (it.key == key) transform(it) else it })
    }

    private fun updateServing(key: String, servingKey: String, transform: (ServingDraft) -> ServingDraft) = updateState(key) { s ->
        s.copy(servings = s.servings.map { if (it.key == servingKey) transform(it) else it })
    }

    private fun FoodState.toDraft() = StateDraft(
        key = newKey(),
        preparation = preparation,
        otherLabel = otherLabel.orEmpty(),
        values = NutrientId.entries.mapNotNull { id ->
            per100g.knownAmount(id)?.let { id to NumberText.input(it, maxDecimals = 3) }
        }.toMap(),
        density = densityGPerMl?.let { NumberText.input(it, maxDecimals = 3) }.orEmpty(),
        servings = servingUnits.map {
            ServingDraft(newKey(), it.unit, it.label.orEmpty(), NumberText.input(it.gramsPerUnit, maxDecimals = 3))
        },
    )
}

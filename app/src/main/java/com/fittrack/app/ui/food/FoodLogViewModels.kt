package com.fittrack.app.ui.food

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fittrack.app.domain.calc.FoodSearch
import com.fittrack.app.domain.calc.FoodUsage
import com.fittrack.app.domain.calc.FrequentFoodsRanker
import com.fittrack.app.domain.calc.RankingPolicy
import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DayLogState
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.FavouritesRepository
import com.fittrack.app.domain.repository.FoodLibraryRepository
import com.fittrack.app.domain.repository.FoodLogRepository
import com.fittrack.app.domain.usecase.IdGenerator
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Food picker

data class FoodPickerUiState(
    val loading: Boolean = true,
    val loadError: UserMessage? = null,
    val query: String = "",
    val favourites: List<Food> = emptyList(),
    val frequent: List<Food> = emptyList(),
    val results: List<Food> = emptyList(),
    val favouriteIds: Set<String> = emptySet(),
    val libraryEmpty: Boolean = false,
    val message: UserMessage? = null,
)

/**
 * Choose a food for one meal and date. Frequent foods come from logged consumption; favourites are
 * the explicit list. Selecting a food opens the quantity sheet with no quantity filled in.
 */
class FoodPickerViewModel(
    private val date: LocalDate,
    private val meal: Meal,
    private val library: FoodLibraryRepository,
    private val favourites: FavouritesRepository,
    private val log: FoodLogRepository,
    private val clock: Clock,
    private val ids: IdGenerator,
    zone: ZoneId,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val frequent = MutableStateFlow<List<Food>>(emptyList())
    private val message = MutableStateFlow<UserMessage?>(null)

    val flow = QuantityFlow(viewModelScope, zone)

    val state: StateFlow<FoodPickerUiState> = combine(library.observe(), favourites.observe(), query, frequent, message) { lib, fav, q, freq, msg ->
        val favIds = (fav as? DocumentState.Available)?.value?.favourites?.map { it.foodId }.orEmpty()
        when (lib) {
            DocumentState.Loading -> FoodPickerUiState(loading = true)
            DocumentState.Missing -> FoodPickerUiState(loading = false, libraryEmpty = true, message = msg)
            is DocumentState.Failed -> FoodPickerUiState(loading = false, loadError = lib.error.toUserMessage())
            is DocumentState.Available -> {
                val foods = lib.value.foods
                val byId = foods.associateBy { it.id }
                FoodPickerUiState(
                    loading = false,
                    query = q,
                    favourites = favIds.mapNotNull { byId[it] },
                    frequent = freq,
                    results = FoodSearch.search(foods, q),
                    favouriteIds = favIds.toSet(),
                    libraryEmpty = foods.isEmpty(),
                    message = msg,
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoodPickerUiState())

    init {
        refreshFrequent()
    }

    fun setQuery(text: String) {
        query.value = text
    }

    fun toggleFavourite(food: Food) {
        val isFavourite = food.id in state.value.favouriteIds
        viewModelScope.launch {
            if (favourites.set(food.id, !isFavourite) is DataResult.Err) message.value = UserMessage.SAVE_FAILED
        }
    }

    fun select(food: Food) {
        flow.open(
            LogTarget(ids.newId(), clock.instant(), food.id, food.name, food.states, editing = false),
            QuantityDraft(date = date, meal = meal),
        )
    }

    fun onDraft(draft: QuantityDraft) = flow.update { draft }

    fun dismissSheet() = flow.dismiss()

    fun confirmSheet(onSaved: () -> Unit) = flow.confirm({ entry, _ -> log.add(entry) }, { entry, draft -> rememberConversion(library, entry, draft) }, onSaved)

    fun messageShown() {
        message.value = null
    }

    private fun refreshFrequent() {
        viewModelScope.launch {
            val foods = (library.observe().first { it != DocumentState.Loading } as? DocumentState.Available)?.value?.foods.orEmpty()
            val byId = foods.associateBy { it.id }
            val usages = log.allEntries().map { FoodUsage(it.foodId, it.date) }
            val ranked = FrequentFoodsRanker(clock).rank(usages, byId.keys, RankingPolicy(limit = FREQUENT_LIMIT))
            frequent.value = ranked.items.mapNotNull { byId[it.foodId] }
        }
    }

    private companion object {
        const val FREQUENT_LIMIT = 10
    }
}


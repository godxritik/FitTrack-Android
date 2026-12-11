package com.fittrack.app.domain.calc

import com.fittrack.app.domain.DomainFixtures
import java.time.LocalDate
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrequentFoodsRankerTest {

    private val ranker = FrequentFoodsRanker(DomainFixtures.clock)
    private val today = DomainFixtures.today
    private val available = setOf("rice", "dal", "egg", "milk")

    private fun use(food: String?, daysAgo: Long) = FoodUsage(food, today.minusDays(daysAgo))

    @Test
    fun frequencyOrdersResultsWhenRecencyIsEqual() {
        val usages = listOf(use("dal", 1), use("dal", 1), use("dal", 1), use("rice", 1), use("rice", 1))
        val result = ranker.rank(usages, available)
        assertEquals(listOf("dal", "rice"), result.items.map { it.foodId })
        assertEquals(3, result.items.first().useCount)
    }

    @Test
    fun recentUseBeatsOlderUseOfTheSameCount() {
        val usages = listOf(use("egg", 40), use("milk", 2))
        assertEquals(listOf("milk", "egg"), ranker.rank(usages, available).items.map { it.foodId })
    }

    @Test
    fun tiesAreBrokenByLastUsedThenFoodId() {
        val sameDay = listOf(use("milk", 3), use("egg", 3))
        assertEquals(listOf("egg", "milk"), ranker.rank(sameDay, available).items.map { it.foodId })
    }

    @Test
    fun historyWindowExcludesOldAndFutureUsages() {
        val usages = listOf(use("rice", 200), use("dal", 0), FoodUsage("egg", today.plusDays(1)))
        val result = ranker.rank(usages, available, RankingPolicy(windowDays = 90))
        assertEquals(listOf("dal"), result.items.map { it.foodId })
        assertEquals(2, result.ignoredOutsideWindow)
    }

    @Test
    fun resultLimitIsApplied() {
        val usages = available.mapIndexed { i, id -> use(id, i.toLong()) }
        assertEquals(2, ranker.rank(usages, available, RankingPolicy(limit = 2)).items.size)
        assertEquals(0, ranker.rank(usages, available, RankingPolicy(limit = 0)).items.size)
    }

    @Test
    fun deletedFoodReferencesAreIgnoredAndCounted() {
        val usages = listOf(use("deleted-food", 1), use("rice", 1))
        val result = ranker.rank(usages, available)
        assertEquals(listOf("rice"), result.items.map { it.foodId })
        assertEquals(1, result.ignoredUnavailable)
    }

    @Test
    fun manualOrUnsavedEntriesWithoutReferenceAreIgnored() {
        val result = ranker.rank(listOf(use(null, 1)), available)
        assertTrue(result.items.isEmpty())
        assertEquals(1, result.ignoredWithoutReference)
    }

    @Test
    fun emptyHistoryGivesEmptyResult() {
        val result = ranker.rank(emptyList(), available)
        assertTrue(result.items.isEmpty())
        assertEquals(0, result.ignoredWithoutReference + result.ignoredUnavailable + result.ignoredOutsideWindow)
    }

    @Test
    fun resultIsIndependentOfInputOrder() {
        val usages = listOf(use("dal", 1), use("rice", 5), use("egg", 2), use("milk", 2), use("dal", 9), use("rice", 1))
        val expected = ranker.rank(usages, available).items
        val random = Random(42)
        repeat(20) {
            assertEquals(expected, ranker.rank(usages.shuffled(random), available).items)
        }
    }

    @Test
    fun scoreDecaysWithAgeAsDocumented() {
        val result = ranker.rank(listOf(use("egg", 30)), available, RankingPolicy(halfLifeDays = 30.0))
        assertEquals(0.5, result.items.single().score, 1e-9)
    }

    @Test
    fun rankingProducesIdsOnlyNeverQuantities() {
        val item = ranker.rank(listOf(use("rice", 1)), available).items.single()
        assertEquals("rice", item.foodId)
        assertEquals(today.minusDays(1), item.lastUsed)
    }
}

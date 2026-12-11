package com.fittrack.app.domain.calc

import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.pow

/** One logged consumption of a food, reduced to what ranking needs. */
data class FoodUsage(val foodId: String?, val date: LocalDate)

/**
 * Ranking settings.
 * - [windowDays]: only usages in the last N days, including today, count.
 * - [halfLifeDays]: each usage's weight halves every this many days (recency decay).
 * - [limit]: maximum number of results.
 */
data class RankingPolicy(
    val windowDays: Int = 90,
    val halfLifeDays: Double = 30.0,
    val limit: Int = 20,
)

data class FrequentFood(val foodId: String, val score: Double, val useCount: Int, val lastUsed: LocalDate)

data class RankingResult(
    val items: List<FrequentFood>,
    /** Usages with no food reference (manual or AI entries not saved to the library). */
    val ignoredWithoutReference: Int,
    /** Usages whose food is no longer in the library (deleted or archived). */
    val ignoredUnavailable: Int,
    /** Usages outside the window, or dated after today. */
    val ignoredOutsideWindow: Int,
)

/**
 * Ranks foods by actual logged consumption. Ordering, highest first:
 * 1. decayed score = Σ 0.5^(ageDays / halfLifeDays) over usages in the window;
 * 2. most recent use date;
 * 3. food id (ascending), so results are fully deterministic.
 *
 * Only ids come out. A quantity is never inferred or pre-filled. Favourites are not consulted:
 * frequent foods and favourites stay separate concepts.
 */
class FrequentFoodsRanker(private val clock: Clock) {

    fun rank(
        usages: List<FoodUsage>,
        availableFoodIds: Set<String>,
        policy: RankingPolicy = RankingPolicy(),
    ): RankingResult {
        require(policy.windowDays > 0) { "windowDays must be positive" }
        require(policy.halfLifeDays > 0.0 && policy.halfLifeDays.isFinite()) { "halfLifeDays must be positive and finite" }
        require(policy.limit >= 0) { "limit must not be negative" }

        val today = LocalDate.now(clock)
        val windowStart = today.minusDays(policy.windowDays - 1L)
        var withoutReference = 0
        var unavailable = 0
        var outsideWindow = 0
        val accepted = mutableListOf<Pair<String, LocalDate>>()

        // Sorting first makes the floating-point sum independent of the input order.
        for (usage in usages.sortedWith(compareBy({ it.date }, { it.foodId ?: "" }))) {
            val foodId = usage.foodId
            when {
                foodId == null -> withoutReference++
                foodId !in availableFoodIds -> unavailable++
                usage.date.isBefore(windowStart) || usage.date.isAfter(today) -> outsideWindow++
                else -> accepted += foodId to usage.date
            }
        }

        val items = accepted.groupBy({ it.first }, { it.second }).map { (foodId, dates) ->
            val score = dates.sumOf { date ->
                0.5.pow(ChronoUnit.DAYS.between(date, today).toDouble() / policy.halfLifeDays)
            }
            val lastUsed = dates.reduce { a, b -> if (a.isAfter(b)) a else b }
            FrequentFood(foodId, score, dates.size, lastUsed)
        }.sortedWith(
            compareByDescending<FrequentFood> { it.score }
                .thenByDescending { it.lastUsed }
                .thenBy { it.foodId },
        ).take(policy.limit)

        return RankingResult(items, withoutReference, unavailable, outsideWindow)
    }
}

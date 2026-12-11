package com.fittrack.app.domain.calc

import com.fittrack.app.domain.model.food.Food

/** Case-insensitive, whitespace-tolerant search over names and alternative names. */
object FoodSearch {

    fun normalise(text: String): String = text.trim().lowercase().split(Regex("""\s+""")).filter { it.isNotEmpty() }.joinToString(" ")

    fun matches(food: Food, query: String): Boolean {
        val q = normalise(query)
        if (q.isEmpty()) return true
        return (listOf(food.name) + food.alternativeNames).any { normalise(it).contains(q) }
    }

    fun search(foods: List<Food>, query: String): List<Food> =
        foods.filter { matches(it, query) }.sortedBy { normalise(it.name) }
}

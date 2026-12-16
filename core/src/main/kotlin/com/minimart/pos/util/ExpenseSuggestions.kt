package com.minimart.pos.util

/** A past expense, reduced to what a quick-fill needs. [category] is the category's name. */
data class ExpenseLite(val title: String, val category: String, val supplier: String, val amount: Double, val at: Long)

data class ExpenseSuggestion(val title: String, val category: String, val supplier: String, val amount: Double)

/**
 * The costs a shop pays again and again (transport, airtime, the same supplier) are offered as one-tap quick-fills in the
 * add-expense dialog. Most repeated first, then most recent; each suggestion carries the latest category and amount.
 */
object ExpenseSuggestions {
    fun from(history: List<ExpenseLite>, max: Int = 6): List<ExpenseSuggestion> =
        history.filter { it.title.isNotBlank() && it.amount > 0 }
            .groupBy { it.title.trim().lowercase() }
            .values
            .map { l -> l.maxByOrNull { it.at }!! to l.size }
            .sortedWith(compareByDescending<Pair<ExpenseLite, Int>> { it.second }.thenByDescending { it.first.at })
            .take(max)
            .map { (e, _) -> ExpenseSuggestion(e.title.trim(), e.category, e.supplier, e.amount) }
}

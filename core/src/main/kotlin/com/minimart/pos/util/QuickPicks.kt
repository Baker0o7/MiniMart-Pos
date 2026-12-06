package com.minimart.pos.util

/** One-tap "usual items" for the sale screen: what this shop sells most, that can actually be sold right now. */
object QuickPicks {
    /**
     * [rankedIds] is best seller first. Keeps that order, drops ids that are not [sellable] (inactive or out of stock)
     * and repeats, and stops at [limit].
     */
    fun select(rankedIds: List<Long>, sellable: Set<Long>, limit: Int = 8): List<Long> =
        rankedIds.distinct().filter { it in sellable }.take(limit.coerceAtLeast(0))
}

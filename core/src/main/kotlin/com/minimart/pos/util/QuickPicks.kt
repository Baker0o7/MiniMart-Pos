package com.minimart.pos.util

/** One-tap "usual items" for the sale screen: what the owner pinned, then what this shop sells most. */
object QuickPicks {
    /**
     * [pinnedIds] come first in the owner's order, then [rankedIds] (best seller first). Only ids in [sellable]
     * (active, in stock) are kept, repeats are dropped, and the list stops at [limit].
     */
    fun select(pinnedIds: List<Long>, rankedIds: List<Long>, sellable: Set<Long>, limit: Int = 10): List<Long> =
        (pinnedIds + rankedIds).distinct().filter { it in sellable }.take(limit.coerceAtLeast(0))
}

/** The short list of Home tiles a cashier sees when "Simple home for cashiers" is on. */
object HomeTiles {
    private val CASHIER_SIMPLE = setOf("history", "lowstock", "mpesa", "customers")

    /** Owners and managers always see their own tiles. A cashier on the simple home sees only the few needed at the till. */
    fun visible(isCashier: Boolean, simple: Boolean, id: String): Boolean = !(isCashier && simple) || id in CASHIER_SIMPLE
}

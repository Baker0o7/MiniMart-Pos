package com.minimart.pos.util

/** Minimum (low-stock alert) and maximum (shelf or cash limit) stock per product. A maximum of 0 means "no limit". */
object StockLimits {
    /** True when the pair makes sense: no maximum, or a maximum above the low-stock level. */
    fun valid(min: Int, max: Int): Boolean = min >= 0 && (max == 0 || max > min)

    /** How many units are above the maximum; 0 when within it or when there is no maximum. */
    fun overBy(stock: Double, max: Int): Double = if (max > 0) (stock - max).coerceAtLeast(0.0) else 0.0

    /** Caps a suggested order so stock would not go above the maximum. May return 0 when already full. */
    fun cappedOrder(suggested: Double, stock: Double, max: Int): Double =
        if (max <= 0) suggested else suggested.coerceAtMost((max - stock).coerceAtLeast(0.0))
}

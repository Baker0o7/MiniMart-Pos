package com.minimart.pos.util

/** One purchase: what a supplier charged for one product on one delivery. */
data class PricePoint(
    val supplierId: Long, val supplierName: String, val productId: Long, val productName: String,
    val unitCost: Double, val quantity: Double, val at: Long
)

/** A supplier's prices for one product, summed up. */
data class SupplierQuote(
    val supplierId: Long, val supplierName: String, val latest: Double, val latestAt: Long,
    val average: Double, val lowest: Double, val highest: Double, val purchases: Int
)

/** The price of a product from a supplier moved between the last two deliveries. */
data class PriceChange(
    val productId: Long, val productName: String, val supplierName: String,
    val from: Double, val to: Double, val percent: Double, val at: Long
) { val rose: Boolean get() = to > from }

/**
 * Supplier price history from what was actually received: compares suppliers for the same product and spots
 * price rises. Pure so the comparisons are tested without a database.
 */
object SupplierPrices {
    /** Each supplier's quote for one product, the cheapest latest price first. */
    fun quotes(points: List<PricePoint>): List<SupplierQuote> =
        points.groupBy { it.supplierId }.map { (id, list) ->
            val sorted = list.sortedBy { it.at }
            val last = sorted.last()
            val totalQty = sorted.sumOf { it.quantity }
            val avg = if (totalQty > 0) sorted.sumOf { it.unitCost * it.quantity } / totalQty else sorted.map { it.unitCost }.average()
            SupplierQuote(id, last.supplierName, last.unitCost, last.at, round4(avg), sorted.minOf { it.unitCost }, sorted.maxOf { it.unitCost }, sorted.size)
        }.sortedWith(compareBy<SupplierQuote> { it.latest }.thenBy { it.supplierName.lowercase() })

    fun cheapest(points: List<PricePoint>): SupplierQuote? = quotes(points).firstOrNull()

    /**
     * What the shop would have saved on its latest delivery had it paid the cheapest supplier's latest price instead:
     * (latest paid − cheapest latest) × quantity of the most recent delivery. Zero when the latest delivery was already cheapest.
     */
    fun possibleSaving(points: List<PricePoint>): Money {
        if (points.isEmpty()) return Money.ZERO
        val best = cheapest(points) ?: return Money.ZERO
        val last = points.maxByOrNull { it.at } ?: return Money.ZERO
        val diff = last.unitCost - best.latest
        return if (diff <= 0.0) Money.ZERO else Money.fromDouble(diff * last.quantity)
    }

    /** Price moves of at least [minPercent] between each supplier's last two deliveries of a product, biggest first. */
    fun changes(points: List<PricePoint>, minPercent: Double = 5.0): List<PriceChange> =
        points.groupBy { it.productId to it.supplierId }.mapNotNull { (_, list) ->
            val sorted = list.sortedBy { it.at }
            if (sorted.size < 2) return@mapNotNull null
            val a = sorted[sorted.size - 2]; val b = sorted.last()
            if (a.unitCost <= 0.0) return@mapNotNull null
            val pct = (b.unitCost - a.unitCost) * 100.0 / a.unitCost
            if (Math.abs(pct) < minPercent) null else PriceChange(b.productId, b.productName, b.supplierName, a.unitCost, b.unitCost, pct, b.at)
        }.sortedByDescending { Math.abs(it.percent) }

    /** Price over time for the history list, oldest first, one line per delivery. */
    fun trend(points: List<PricePoint>): List<PricePoint> = points.sortedBy { it.at }

    private fun round4(x: Double) = Math.round(x * 10000.0) / 10000.0
}

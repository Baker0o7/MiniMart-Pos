package com.minimart.pos.util

/** One line of a product's stock history. */
data class MoveLine(val at: Long, val delta: Double, val reason: String, val stockAfter: Double)

/** What reconciliation needs to know about one product. [soldFromSales] is the quantity on sale lines since the history began. */
data class TrailInput(
    val productId: Long, val name: String, val weighed: Boolean, val unitCost: Double,
    val current: Double, val moves: List<MoveLine>, val soldFromSales: Double
)

enum class ReconStatus { OK, UNEXPLAINED, SALES_MISMATCH }

data class ProductRecon(
    val productId: Long, val name: String, val opening: Double, val current: Double,
    /** Net change by reason (SALE, RECEIVE, COUNT, ...). */
    val byReason: Map<String, Double>,
    /** Stock that moved without a known reason: edits, and changes the history never saw. */
    val unexplained: Double,
    val unexplainedValue: Money,
    /** Times the history skipped a change (a gap between one line and the next, or after the last). */
    val gaps: Int,
    /** Quantity on sales minus the quantity the history says left stock for sales. Above zero: sold but stock did not fall. */
    val salesGap: Double,
    val status: ReconStatus
)

data class ReconSummary(val products: Int, val ok: Int, val unexplained: Int, val salesMismatch: Int, val unexplainedValue: Money)

/**
 * Finds stock that does not add up. Every stock change leaves a history line saying why. A change with no reason
 * (OTHER) or one the history missed is "unexplained"; sales are cross-checked against what the history says
 * left stock for sales. Works on the history only, so it can say what changed but never who moved the stock.
 */
object StockReconciliation {
    /** A difference smaller than this is rounding, not a discrepancy. */
    fun tolerance(weighed: Boolean) = if (weighed) 0.005 else 0.5
    private val EXPLAINED_AS_UNEXPLAINED = setOf("OTHER")

    fun reconcile(input: TrailInput): ProductRecon {
        val moves = input.moves.sortedBy { it.at }
        val tol = tolerance(input.weighed)
        val opening = moves.firstOrNull()?.let { it.stockAfter - it.delta } ?: input.current
        var gapAmount = 0.0
        var gaps = 0
        moves.zipWithNext().forEach { (a, b) ->
            val skipped = (b.stockAfter - b.delta) - a.stockAfter
            if (Math.abs(skipped) > 1e-6) { gapAmount += skipped; gaps++ }
        }
        moves.lastOrNull()?.let {
            val tail = input.current - it.stockAfter
            if (Math.abs(tail) > 1e-6) { gapAmount += tail; gaps++ }
        }
        val byReason = moves.groupBy { it.reason }.mapValues { (_, l) -> l.sumOf { it.delta } }
        val other = byReason.filterKeys { it in EXPLAINED_AS_UNEXPLAINED }.values.sum()
        val unexplained = other + gapAmount
        val saleMovement = -(byReason["SALE"] ?: 0.0)
        val salesGap = if (input.soldFromSales == 0.0 && moves.isEmpty()) 0.0 else input.soldFromSales - saleMovement
        val status = when {
            Math.abs(unexplained) > tol -> ReconStatus.UNEXPLAINED
            Math.abs(salesGap) > tol -> ReconStatus.SALES_MISMATCH
            else -> ReconStatus.OK
        }
        return ProductRecon(
            input.productId, input.name, opening, input.current, byReason, unexplained,
            Money.fromDouble(unexplained * input.unitCost), gaps, salesGap, status
        )
    }

    /** Worst first: the biggest unexplained value, then the biggest sales gap. */
    fun reconcileAll(inputs: List<TrailInput>): List<ProductRecon> =
        inputs.map { reconcile(it) }.sortedWith(
            compareBy<ProductRecon> { it.status == ReconStatus.OK }
                .thenByDescending { Math.abs(it.unexplainedValue.cents) }
                .thenByDescending { Math.abs(it.salesGap) }
                .thenBy { it.name.lowercase() }
        )

    fun summarize(list: List<ProductRecon>) = ReconSummary(
        list.size, list.count { it.status == ReconStatus.OK },
        list.count { it.status == ReconStatus.UNEXPLAINED }, list.count { it.status == ReconStatus.SALES_MISMATCH },
        list.map { Money.fromCents(Math.abs(it.unexplainedValue.cents)) }.sum()
    )
}

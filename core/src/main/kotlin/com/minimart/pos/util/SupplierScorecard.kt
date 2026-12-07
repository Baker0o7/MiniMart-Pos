package com.minimart.pos.util

/** One purchase order as the scorecard sees it. [orderedAt] and [receivedAt] are 0 when it has not happened. */
data class SupplierOrderFact(val orderedAt: Long, val receivedAt: Long, val orderedQty: Double, val receivedQty: Double, val receivedValue: Money)

/** How one supplier has performed, from orders actually sent to them. Null means "not enough history to say". */
data class SupplierScore(
    val ordersSent: Int, val ordersReceived: Int,
    val avgLeadDays: Double?, val fillPercent: Double?, val spent: Money, val priceRises: Int
)

object SupplierScorecard {
    private const val DAY = 24L * 60 * 60 * 1000

    fun score(orders: List<SupplierOrderFact>, priceRises: Int = 0): SupplierScore {
        val sent = orders.filter { it.orderedAt > 0 }
        val leads = sent.filter { it.receivedAt >= it.orderedAt && it.receivedAt > 0 }.map { (it.receivedAt - it.orderedAt).toDouble() / DAY }
        val ordered = sent.sumOf { it.orderedQty }
        // An over-delivery does not hide a short one on another line: each order counts at most what was asked for.
        val got = sent.sumOf { minOf(it.receivedQty, it.orderedQty) }
        return SupplierScore(
            ordersSent = sent.size, ordersReceived = sent.count { it.receivedQty > 0 },
            avgLeadDays = leads.takeIf { it.isNotEmpty() }?.average(),
            fillPercent = if (ordered > 0) got / ordered * 100.0 else null,
            spent = Money.fromCents(sent.sumOf { it.receivedValue.cents }), priceRises = priceRises
        )
    }
}

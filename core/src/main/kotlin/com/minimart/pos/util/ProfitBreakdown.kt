package com.minimart.pos.util

import java.time.Instant
import java.time.ZoneId

/**
 * One sale as the profit breakdown sees it. [reversedAt] is when it was refunded or voided (0 if it never was; old
 * reversals with no recorded time are treated as reversed when they were sold).
 */
data class ProfitSale(
    val at: Long, val cashierId: Long, val total: Money, val discount: Money, val tax: Money, val cost: Money,
    val reversedAt: Long = 0L
)

/** A cashier's shift, so sales can be grouped under it. [to] is Long.MAX_VALUE while the shift is still open. */
data class ShiftSpan(val id: Long, val cashierId: Long, val label: String, val from: Long, val to: Long)

/**
 * Profit for one day or one shift. Money flows down the page: sales at list price, less discounts given, less
 * returns (sales refunded or voided that day), gives takings; less VAT gives revenue; less cost of goods gives gross
 * profit. A return takes back the sale's VAT and its cost too, because the goods go back on the shelf.
 */
data class ProfitBucket(
    val key: String, val label: String,
    val sales: Int, val listPrice: Money, val discounts: Money,
    val returnsCount: Int, val returns: Money,
    val takings: Money, val vat: Money, val revenue: Money, val cost: Money, val grossProfit: Money,
    val expenses: Money, val costKnown: Boolean,
    /** Cost of stock written off (expired, damaged, stolen): money lost even though no cash left the till that day. */
    val losses: Money = Money.ZERO
) {
    val netProfit: Money get() = grossProfit - expenses - losses
    /** Gross profit as a percentage of revenue; null when there was no revenue. */
    val marginPercent: Double? get() = if (revenue.cents <= 0) null else grossProfit.cents * 100.0 / revenue.cents
}

/** Pure grouping of sales into days and shifts, kept in :core so every figure is tested without a phone. */
object ProfitBreakdown {
    /** Label used for sales or returns that happened when no shift was open for that cashier. */
    const val NO_SHIFT = "No shift"

    private class Acc(val key: String, val label: String) {
        var sales = 0; var list = Money.ZERO; var disc = Money.ZERO
        var retCount = 0; var ret = Money.ZERO; var retTax = Money.ZERO; var retCost = Money.ZERO
        var total = Money.ZERO; var tax = Money.ZERO; var cost = Money.ZERO
        var expenses = Money.ZERO; var losses = Money.ZERO; var anyCost = false
        fun sale(s: ProfitSale) {
            sales++; total += s.total; tax += s.tax; cost += s.cost
            list += s.total + s.discount; disc += s.discount
            if (s.cost.cents > 0) anyCost = true
        }
        fun reversal(s: ProfitSale) { retCount++; ret += s.total; retTax += s.tax; retCost += s.cost }
        fun build(): ProfitBucket {
            val takings = total - ret; val vat = tax - retTax; val revenue = takings - vat; val c = cost - retCost
            return ProfitBucket(key, label, sales, list, disc, retCount, ret, takings, vat, revenue, c, revenue - c, expenses, anyCost, losses)
        }
    }

    /** The moment a reversal counts from: its recorded time, or the sale time for old rows with none. */
    private fun reversalTime(s: ProfitSale) = if (s.reversedAt > 0) s.reversedAt else s.at
    private fun isReversed(s: ProfitSale) = s.reversedAt > 0

    private fun group(
        sales: List<ProfitSale>, start: Long, end: Long,
        keyOf: (cashierId: Long, time: Long) -> Pair<String, String>
    ): MutableMap<String, Acc> {
        val map = linkedMapOf<String, Acc>()
        fun acc(k: Pair<String, String>) = map.getOrPut(k.first) { Acc(k.first, k.second) }
        for (s in sales) {
            if (s.at in start..end) acc(keyOf(s.cashierId, s.at)).sale(s)
            if (isReversed(s)) { val t = reversalTime(s); if (t in start..end) acc(keyOf(s.cashierId, t)).reversal(s) }
        }
        return map
    }

    /** One bucket per calendar day that had a sale, a return or an expense, newest day first. Expenses are (time, amount). */
    fun byDay(sales: List<ProfitSale>, expenses: List<Pair<Long, Money>>, start: Long, end: Long, zone: ZoneId, losses: List<Pair<Long, Money>> = emptyList()): List<ProfitBucket> {
        fun day(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toString()
        val map = group(sales, start, end) { _, t -> day(t).let { it to it } }
        for ((t, m) in expenses) if (t in start..end && m.cents > 0) {
            val d = day(t); map.getOrPut(d) { Acc(d, d) }.expenses += m
        }
        for ((t, m) in losses) if (t in start..end && m.cents > 0) {
            val d = day(t); map.getOrPut(d) { Acc(d, d) }.losses += m
        }
        return map.values.map { it.build() }.sortedByDescending { it.key }
    }

    /**
     * One bucket per shift, newest first, plus a [NO_SHIFT] bucket if anything fell outside every shift. A sale belongs to
     * the shift of the same cashier that was open at that moment. Expenses are not recorded against a shift, so they are 0 here.
     */
    fun byShift(sales: List<ProfitSale>, shifts: List<ShiftSpan>, start: Long, end: Long): List<ProfitBucket> {
        fun shiftFor(cashier: Long, t: Long): Pair<String, String> =
            shifts.filter { it.cashierId == cashier && t >= it.from && t <= it.to }.maxByOrNull { it.from }
                ?.let { it.id.toString() to it.label } ?: ("none" to NO_SHIFT)
        val map = group(sales, start, end, ::shiftFor)
        val order = shifts.associate { it.id.toString() to it.from }
        return map.values.map { it.build() }.sortedWith(compareByDescending<ProfitBucket> { order[it.key] ?: Long.MIN_VALUE })
    }

    /** All buckets added up, so the table's last line matches the period's profit and loss. */
    fun totals(buckets: List<ProfitBucket>): ProfitBucket = ProfitBucket(
        "total", "Total", buckets.sumOf { it.sales }, buckets.map { it.listPrice }.sum(), buckets.map { it.discounts }.sum(),
        buckets.sumOf { it.returnsCount }, buckets.map { it.returns }.sum(), buckets.map { it.takings }.sum(),
        buckets.map { it.vat }.sum(), buckets.map { it.revenue }.sum(), buckets.map { it.cost }.sum(),
        buckets.map { it.grossProfit }.sum(), buckets.map { it.expenses }.sum(), buckets.any { it.costKnown }, buckets.map { it.losses }.sum()
    )

    /** The table as CSV for an accountant, with the same formula-safe cells as the other exports. */
    fun csv(buckets: List<ProfitBucket>, title: String, storeName: String, period: String, currency: String): String = buildString {
        // Text cells are defused against spreadsheet formulas; numbers are written as they are, because a leading minus is a real sign.
        fun row(vararg c: String) = append(c.joinToString(",") { AccountingExport.cell(it) }).append("\r\n")
        fun a(m: Money) = AccountingExport.amount(m)
        row(storeName); row(title, period); row("All amounts in $currency"); row("")
        row("Period", "Sales", "Sales at list price", "Discounts", "Returns", "Takings", "VAT", "Revenue", "Cost of goods", "Gross profit", "Margin %", "Expenses", "Stock losses", "Net profit", "Note")
        for (b in buckets + totals(buckets)) {
            val note = if (!b.costKnown && b.sales > 0) "No cost recorded" else ""
            val numbers = listOf(
                b.sales.toString(), a(b.listPrice), a(-b.discounts), a(-b.returns), a(b.takings), a(-b.vat), a(b.revenue),
                a(-b.cost), a(b.grossProfit), ProfitReport.percentText(b.marginPercent), a(-b.expenses), a(-b.losses), a(b.netProfit)
            ).joinToString(",")
            append(AccountingExport.cell(b.label)).append(',').append(numbers).append(',').append(AccountingExport.cell(note)).append("\r\n")
        }
    }
}

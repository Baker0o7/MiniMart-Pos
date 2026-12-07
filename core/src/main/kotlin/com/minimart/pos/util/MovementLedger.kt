package com.minimart.pos.util

import java.util.Locale

/** One line of the shop-wide stock movement ledger: what changed, why, and the stock left afterwards. */
data class MovementRow(val at: Long, val productName: String, val delta: Double, val reason: String, val stockAfter: Double, val weighed: Boolean = false)

object MovementLedger {
    /** Newest first. [reason] null keeps every reason; [query] matches part of the product name, ignoring case. */
    fun filter(rows: List<MovementRow>, reason: String? = null, query: String = ""): List<MovementRow> {
        val q = query.trim().lowercase()
        return rows.filter { (reason == null || it.reason == reason) && (q.isEmpty() || it.productName.lowercase().contains(q)) }
            .sortedByDescending { it.at }
    }

    /** Units that came in and went out over [rows], so an accountant can see the total movement at a glance. */
    fun totals(rows: List<MovementRow>): Pair<Double, Double> =
        rows.filter { it.delta > 0 }.sumOf { it.delta } to -rows.filter { it.delta < 0 }.sumOf { it.delta }

    private fun qty(v: Double, weighed: Boolean) = if (weighed) String.format(Locale.ROOT, "%.3f", v) else String.format(Locale.ROOT, "%.0f", v)

    /** Text cells go through the formula guard; quantities are numbers and are written as they are, so a minus stays a minus. */
    fun csv(store: String, label: String, rows: List<MovementRow>, dateText: (Long) -> String): String = buildString {
        fun text(vararg c: String) = append(c.joinToString(",") { AccountingExport.cell(it) }).append("\r\n")
        text("Stock movement ledger", store)
        text("Period", label)
        append("\r\n")
        text("Date", "Product", "Reason", "Change", "Stock after")
        for (r in rows) {
            append(AccountingExport.cell(dateText(r.at))).append(",").append(AccountingExport.cell(r.productName)).append(",")
                .append(AccountingExport.cell(r.reason)).append(",").append(qty(r.delta, r.weighed)).append(",")
                .append(qty(r.stockAfter, r.weighed)).append("\r\n")
        }
    }
}

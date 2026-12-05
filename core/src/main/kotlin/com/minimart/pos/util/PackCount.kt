package com.minimart.pos.util

import java.util.Locale

/** What was typed for one pack size while counting: "3" cartons of [factor] units each. */
data class PackEntry(val code: String, val factor: Int, val text: String)

/**
 * Turns "3 cartons + 2 dozen + 5 loose" into one number of base units, so a shelf can be counted the way stock is
 * delivered. Whole numbers only: a half carton is typed as its loose units.
 */
object PackCount {
    private const val MAX_BASE = 10_000_000L

    /** Base units, or null when nothing was typed, something is not a whole number, or the total is absurdly large. */
    fun toBase(entries: List<PackEntry>, loose: String): Int? {
        var total = 0L
        var typed = false
        fun add(text: String, factor: Int): Boolean {
            val t = text.trim()
            if (t.isEmpty()) return true
            val n = t.toLongOrNull() ?: return false
            if (n < 0) return false
            typed = true
            total += n * factor
            return total <= MAX_BASE
        }
        for (e in entries) {
            if (!UnitMath.validFactor(e.factor)) return null
            if (!add(e.text, e.factor)) return null
        }
        if (!add(loose, 1)) return null
        return if (typed) total.toInt() else null
    }
}

/** The count sheet an owner or accountant can open in a spreadsheet: counted, books (when allowed to show), variance. */
object StockTakeCsv {
    private fun qty(v: Double, weighed: Boolean) = if (weighed) String.format(Locale.ROOT, "%.3f", v) else String.format(Locale.ROOT, "%.0f", v)

    /** [showBooks] is false for an open blind count, so the sheet cannot leak what the books say. */
    fun build(store: String, countName: String, status: String, lines: List<CountLine>, showBooks: Boolean, currency: String): String = buildString {
        fun text(vararg c: String) = append(c.joinToString(",") { AccountingExport.cell(it) }).append("\r\n")
        text("Stock count", store)
        text("Count", countName)
        text("Status", status)
        text("Currency", currency)
        append("\r\n")
        if (showBooks) text("Product", "Counted", "Books", "Difference", "Unit cost", "Value of difference")
        else text("Product", "Counted")
        for (l in lines) {
            val name = AccountingExport.cell(l.productName)
            if (showBooks) append(listOf(name, qty(l.counted, l.weighed), qty(l.expected, l.weighed), qty(l.difference, l.weighed),
                AccountingExport.amount(Money.fromDouble(l.unitCost)), AccountingExport.amount(l.value)).joinToString(",")).append("\r\n")
            else append(name).append(",").append(qty(l.counted, l.weighed)).append("\r\n")
        }
        if (showBooks) {
            val s = StockTakeRules.summarize(lines)
            append("\r\n")
            // Amounts are numbers, not text: a leading minus must stay a minus, so they skip the formula guard.
            append("Short value,").append(AccountingExport.amount(s.shortValue)).append("\r\n")
            append("Over value,").append(AccountingExport.amount(s.overValue)).append("\r\n")
            append("Net value,").append(AccountingExport.amount(s.net)).append("\r\n")
        }
    }
}

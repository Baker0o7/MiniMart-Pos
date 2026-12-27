package com.minimart.pos.data.repository

import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.util.Money
import com.minimart.pos.util.ShopFacts
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * Works out, from the books, the figures the shop assistant may quote. Every number comes from the same repositories
 * the reports use, so the assistant can never disagree with the Reports screen.
 */
class AssistantFactsRepository @Inject constructor(
    private val db: AppDatabase,
    private val profit: ProfitBreakdownRepository,
    private val money: MoneyReportsRepository,
    private val branches: BranchRepository
) {
    suspend fun gather(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), question: String = ""): ShopFacts {
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun startOf(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val lines = mutableListOf<String>()
        // One read of the last 30 days, sliced per period: the shorter periods are inside it.
        val month = profit.byDay(startOf(today.minusDays(29)), now, zone)
        for ((label, from) in listOf("today" to today, "yesterday" to today.minusDays(1), "the last 7 days" to today.minusDays(6), "the last 30 days" to today.minusDays(29))) {
            val start = startOf(from)
            val end = if (label == "yesterday") startOf(today) - 1 else now
            val buckets = month.filter { it.key >= from.toString() && it.key <= (if (label == "yesterday") today.minusDays(1) else today).toString() }
            val takings = buckets.sumOf { it.takings.cents }
            val gross = buckets.sumOf { it.grossProfit.cents }
            val spent = buckets.sumOf { it.expenses.cents }
            val sales = buckets.sumOf { it.sales }

            val at = if (label == "today" || label == "yesterday") label else "in $label"
            lines += "Sales $at: $sales sales, takings ${Money.fromCents(takings).format()}"
            if (buckets.all { it.costKnown }) lines += "Gross profit $at: ${Money.fromCents(gross).format()}"
            lines += "Expenses $at: ${Money.fromCents(spent).format()}"
            val top = db.saleDao().getTopSellingProducts(start, end, 5).first()
            if (top.isNotEmpty()) lines += "Best sellers $at: " + top.joinToString("; ") { "${it.productName} (${it.totalQty} sold)" }
        }
        val low = db.productDao().getLowStockProducts().first().take(10)
        if (low.isNotEmpty()) lines += "Running low on stock: " + low.joinToString("; ") { "${it.name} (${it.stock} left)" }
        // What is losing money: written-off stock and products priced too close to (or under) their cost.
        runCatching {
            val lost = profit.stockLosses(startOf(today.minusDays(29)), now)
            if (lost.cents > 0) lines += "Stock written off (expired, damaged) in the last 30 days: ${lost.format()}"
            val thin = profit.marginAlerts(now, 5)
            if (thin.isNotEmpty()) lines += "Margin warnings: " + thin.joinToString("; ") { it.title.substringAfter(": ") + " (" + (if (it.title.startsWith("Selling")) "sells below cost" else "thin margin") + ")" }
        }
        // What is owed, where the money went, what is coming and how the other branches are doing.
        runCatching {
            val cf = money.cashFlow(startOf(today.minusDays(29)), now)
            lines += "Customers owe you: ${cf.owedByCustomers.format()}"
            lines += "You owe suppliers: ${cf.owedToSuppliers.format()}"
            if (cf.expensesByCategory.isNotEmpty()) lines += "Biggest expenses in the last 30 days: " + cf.expensesByCategory.take(4).joinToString("; ") { "${it.first} ${it.second.format()}" }
        }
        runCatching {
            profit.cashForecast(now, zone)?.let { f ->
                lines += "Expected takings over the next 14 days: ${Money.fromCents(f.expectedTakingsCents).format()}"
                lines += "Expected money left over after expenses over the next 14 days: ${Money.fromCents(f.expectedNetCents).format()}, usual range ${Money.fromCents(f.lowNetCents).format()} to ${Money.fromCents(f.highNetCents).format()}"
            }
        }
        runCatching {
            val all = branches.report(7, now, zone)
            if (all.size > 1) all.forEach { b -> lines += "Branch ${b.name} in the last 7 days: takings ${Money.fromCents(b.takingsCents).format()}, profit after expenses ${Money.fromCents(b.netProfitCents).format()}" }
        }
        // Product questions ("how much milk is left?"): look up exactly the products the question names.
        if (question.isNotBlank()) runCatching {
            val products = db.productDao().getAllProducts().first()
            val named = com.minimart.pos.util.ProductMatch.find(question, products.map { it.name })
            if (named.isNotEmpty()) {
                val sold30 = db.saleDao().getTopSellingProducts(startOf(today.minusDays(29)), now, 1000).first().associate { it.productId to it.totalQty }
                val sold7 = db.saleDao().getTopSellingProducts(startOf(today.minusDays(6)), now, 1000).first().associate { it.productId to it.totalQty }
                named.mapNotNull { n -> products.firstOrNull { it.name.equals(n, ignoreCase = true) } }.forEach { p ->
                    lines += if (p.isWeighed) "Product ${p.name}: ${p.stockLabel} in stock, price ${Money.fromDouble(p.pricePerKg).format()} per kg"
                    else "Product ${p.name}: ${p.stock} in stock, ${sold30[p.id] ?: 0} sold in the last 30 days (${sold7[p.id] ?: 0} in the last 7 days), price ${Money.fromDouble(p.price).format()}"
                }
            }
        }
        return ShopFacts(lines)
    }
}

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
    private val profit: ProfitBreakdownRepository
) {
    suspend fun gather(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): ShopFacts {
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun startOf(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val lines = mutableListOf<String>()
        for ((label, from) in listOf("today" to today, "yesterday" to today.minusDays(1), "the last 7 days" to today.minusDays(6), "the last 30 days" to today.minusDays(29))) {
            val start = startOf(from)
            val end = if (label == "yesterday") startOf(today) - 1 else now
            val buckets = profit.byDay(start, end, zone)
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
        return ShopFacts(lines)
    }
}

package com.minimart.pos.data.repository

import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.dao.ProfitSaleRow
import com.minimart.pos.util.Money
import com.minimart.pos.util.ProfitBreakdown
import com.minimart.pos.util.ProfitBucket
import com.minimart.pos.util.ProfitSale
import com.minimart.pos.util.ShiftSpan
import kotlinx.coroutines.flow.first
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/** Reads sales, shifts and expenses and hands them to [ProfitBreakdown] to group by day or by shift. */
class ProfitBreakdownRepository @Inject constructor(private val db: AppDatabase) {

    private fun toSale(r: ProfitSaleRow) = ProfitSale(
        at = r.createdAt, cashierId = r.cashierId,
        total = Money.fromCents(r.totalCents), discount = Money.fromCents(r.discountCents),
        tax = Money.fromCents(r.taxCents), cost = Money.fromCents(r.costCents),
        // Refunded or voided before v18 have no change time; count them from the sale time rather than dropping them.
        reversedAt = if (r.status == "COMPLETED") 0L else if (r.statusChangedAt > 0) r.statusChangedAt else r.createdAt
    )

    /** The 14-day look ahead used by the Cash flow report and the assistant; null with under two weeks of history. */
    suspend fun cashForecast(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): com.minimart.pos.util.CashForecast? {
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val start = today.minusDays(com.minimart.pos.util.CashForecasts.HISTORY_DAYS.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        val buckets = byDay(start, now, zone).filter { it.key < today.toString() }
        val first = buckets.minOfOrNull { it.key }?.let { java.time.LocalDate.parse(it) }
        return com.minimart.pos.util.CashForecasts.project(
            buckets.associate { it.key to it.takings.cents }, buckets.associate { it.key to it.expenses.cents }, first, today)
    }

    /** Products sold at a loss or a very thin margin, from the same rules Store Health uses. */
    suspend fun marginAlerts(now: Long = System.currentTimeMillis(), maxAlerts: Int = 6): List<com.minimart.pos.util.MarginAlert> {
        val sold = db.saleDao().soldQtySince(now - 30 * 86_400_000L).filter { it.qty > 0 }.map { it.productId }.toSet()
        val facts = db.productDao().getAllProducts().first().filter { it.isActive && !it.isWeighed }.map { p ->
            val net = p.price / (1.0 + p.taxRate / 100.0)
            com.minimart.pos.util.MarginFact(p.name, Money.fromDouble(net).cents, Money.fromDouble(p.costPrice).cents, p.id in sold)
        }
        return com.minimart.pos.util.MarginWatch.detect(facts, maxAlerts)
    }

    /** Cost of stock written off between [start] and [end]. */
    suspend fun stockLosses(start: Long, end: Long): Money =
        db.stockControlDao().lossesSince(start).first().filter { it.at <= end }.fold(Money.ZERO) { a, l -> a + Money.fromDouble(l.costValue) }

    suspend fun byDay(start: Long, end: Long, zone: ZoneId = ZoneId.systemDefault()): List<ProfitBucket> {
        val sales = db.saleDao().profitRows(start, end).map(::toSale)
        val expenses = db.expenseDao().getExpensesByDateRange(start, end).first().map { it.createdAt to Money.fromDouble(it.amount) }
        val losses = db.stockControlDao().lossesSince(start).first().filter { it.at <= end }.map { it.at to Money.fromDouble(it.costValue) }
        return ProfitBreakdown.byDay(sales, expenses, start, end, zone, losses)
    }

    suspend fun byShift(start: Long, end: Long, zone: ZoneId = ZoneId.systemDefault()): List<ProfitBucket> {
        val sales = db.saleDao().profitRows(start, end).map(::toSale)
        val fmt = DateTimeFormatter.ofPattern("dd MMM HH:mm", Locale.getDefault()).withZone(zone)
        val shifts = db.shiftDao().shiftsOverlapping(start, end).map {
            ShiftSpan(it.id, it.cashierId, "${it.cashierName} · ${fmt.format(java.time.Instant.ofEpochMilli(it.clockIn))}", it.clockIn, it.clockOut ?: Long.MAX_VALUE)
        }
        return ProfitBreakdown.byShift(sales, shifts, start, end)
    }
}

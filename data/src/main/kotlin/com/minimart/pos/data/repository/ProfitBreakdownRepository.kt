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

    suspend fun byDay(start: Long, end: Long, zone: ZoneId = ZoneId.systemDefault()): List<ProfitBucket> {
        val sales = db.saleDao().profitRows(start, end).map(::toSale)
        val expenses = db.expenseDao().getExpensesByDateRange(start, end).first().map { it.createdAt to Money.fromDouble(it.amount) }
        return ProfitBreakdown.byDay(sales, expenses, start, end, zone)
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

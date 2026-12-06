package com.minimart.pos.data.dao

import androidx.paging.PagingSource
import androidx.room.*
import com.minimart.pos.data.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface SaleDao {

    @Transaction
    @Query("SELECT * FROM sales WHERE id = :saleId LIMIT 1")
    suspend fun getSaleWithItems(saleId: Long): SaleWithItems?

    @Query("""
        SELECT * FROM sales 
        WHERE createdAt >= :startMs AND createdAt <= :endMs 
        ORDER BY createdAt DESC
    """)
    fun getSalesByDateRange(startMs: Long, endMs: Long): Flow<List<Sale>>

    /** Bug fix: getSalesByDateRange returns ALL statuses, so callers had to filter
     * COMPLETED in Kotlin — loading every voided/refunded sale into memory first.
     * This query filters in SQL so only revenue-counted sales are loaded. */
    @Query("""
        SELECT * FROM sales 
        WHERE createdAt >= :startMs AND createdAt <= :endMs AND status = 'COMPLETED'
        ORDER BY createdAt DESC
    """)
    fun getCompletedSalesByDateRange(startMs: Long, endMs: Long): Flow<List<Sale>>

    /** What the goods in each completed sale cost, for the accountant's export (sales with no recorded cost sum to 0). */
    @Query("""
        SELECT s.id AS saleId, COALESCE(SUM(i.costTotal), 0.0) AS cost
        FROM sales s JOIN sale_items i ON i.saleId = s.id
        WHERE s.createdAt >= :startMs AND s.createdAt <= :endMs AND s.status = 'COMPLETED'
        GROUP BY s.id
    """)
    suspend fun costsBetween(startMs: Long, endMs: Long): List<SaleCostRow>

    /**
     * Cash sales made BEFORE [startMs] that were refunded or voided during [startMs]..[endMs]: the money went back
     * out of this drawer, but the sale is not in this shift's sales, so the cash-up must subtract it separately.
     */
    @Query("""
        SELECT * FROM sales
        WHERE status IN ('REFUNDED', 'VOIDED') AND statusChangedAt >= :startMs AND statusChangedAt <= :endMs
          AND createdAt < :startMs AND cashierId = :cashierId AND paymentMethod IN ('CASH', 'MIXED')
    """)
    suspend fun cashReversedFromEarlier(startMs: Long, endMs: Long, cashierId: Long): List<Sale>

    @Query("SELECT * FROM sales WHERE createdAt >= :startMs ORDER BY createdAt DESC")
    fun getSalesToday(startMs: Long): Flow<List<Sale>>

    @Query("SELECT SUM(totalCents) / 100.0 FROM sales WHERE createdAt >= :startMs AND status = 'COMPLETED'")
    fun getTotalRevenueToday(startMs: Long): Flow<Double?>

    @Query("SELECT SUM(totalCents) / 100.0 FROM sales WHERE createdAt >= :startMs AND createdAt < :endMs AND status = 'COMPLETED'")
    fun getTotalRevenueBetween(startMs: Long, endMs: Long): Flow<Double?>

    @Query("SELECT COUNT(*) FROM sales WHERE createdAt >= :startMs AND status = 'COMPLETED'")
    fun getSaleCountToday(startMs: Long): Flow<Int>

    @Query("""
        SELECT si.productId, si.productName, SUM(si.quantity) as totalQty, ROUND(SUM(si.lineTotal), 2) as totalRevenue
        FROM sale_items si 
        INNER JOIN sales s ON si.saleId = s.id
        WHERE s.createdAt >= :startMs AND s.createdAt <= :endMs AND s.status = 'COMPLETED'
        GROUP BY si.productId
        ORDER BY totalQty DESC
        LIMIT :limit
    """)
    fun getTopSellingProducts(startMs: Long, endMs: Long = Long.MAX_VALUE, limit: Int = 10): Flow<List<TopSellerResult>>

    /** Per-product sales over a range (completed sales only) — units/kg, revenue, cost of goods and the
     *  revenue that has a known cost price, for analytics and stock insights. Weighed lines count kg. */
    @Query("""
        SELECT si.productId AS productId,
               si.productName AS productName,
               COALESCE(p.category, 'General') AS category,
               COALESCE(SUM(CASE WHEN si.weightKg > 0 THEN si.weightKg ELSE si.quantity END), 0.0) AS qty,
               ROUND(COALESCE(SUM(si.lineTotal), 0.0), 2) AS revenue,
               ROUND(COALESCE(SUM(CASE WHEN si.costTotal > 0 THEN si.costTotal
                                 ELSE (CASE WHEN si.weightKg > 0 THEN si.weightKg ELSE si.quantity END) * COALESCE(p.costPrice, 0.0) END), 0.0), 2) AS cost,
               ROUND(COALESCE(SUM(CASE WHEN si.costTotal > 0 OR COALESCE(p.costPrice, 0.0) > 0 THEN si.lineTotal ELSE 0.0 END), 0.0), 2) AS costedRevenue
        FROM sale_items si
        INNER JOIN sales s ON si.saleId = s.id
        LEFT JOIN products p ON p.id = si.productId
        WHERE s.createdAt >= :startMs AND s.createdAt <= :endMs AND s.status = 'COMPLETED'
        GROUP BY si.productId
    """)
    fun getProductSalesStats(startMs: Long, endMs: Long = Long.MAX_VALUE): Flow<List<ProductSalesStat>>

    /** How many completed sales, how many lines they held, and how many held two or more different products. */
    @Query("""
        SELECT COUNT(*) AS baskets, COALESCE(SUM(n), 0) AS lines, COALESCE(SUM(CASE WHEN n >= 2 THEN 1 ELSE 0 END), 0) AS multiLineBaskets
        FROM (SELECT s.id AS id, COUNT(si.id) AS n FROM sales s JOIN sale_items si ON si.saleId = s.id
              WHERE s.status = 'COMPLETED' AND s.createdAt >= :startMs AND s.createdAt < :endMs GROUP BY s.id)
    """)
    fun basketTotals(startMs: Long, endMs: Long = Long.MAX_VALUE): Flow<BasketRow>

    /** Pairs of products bought in the same completed sale, commonest first. */
    @Query("""
        SELECT a.productName AS nameA, b.productName AS nameB, COUNT(*) AS times
        FROM sale_items a JOIN sale_items b ON a.saleId = b.saleId AND a.productId < b.productId
        JOIN sales s ON s.id = a.saleId
        WHERE s.status = 'COMPLETED' AND s.createdAt >= :startMs AND s.createdAt < :endMs
        GROUP BY a.productId, b.productId HAVING COUNT(*) >= 2 ORDER BY times DESC LIMIT 20
    """)
    fun productPairs(startMs: Long, endMs: Long = Long.MAX_VALUE): Flow<List<PairRow>>

    /** Per cashier: completed sales and revenue, and refunds and voids with their value. */
    @Query("""
        SELECT s.cashierId AS cashierId, COALESCE(u.displayName, 'Unknown') AS name,
               SUM(CASE WHEN s.status = 'COMPLETED' THEN 1 ELSE 0 END) AS sales,
               SUM(CASE WHEN s.status = 'COMPLETED' THEN s.totalCents ELSE 0 END) / 100.0 AS revenue,
               SUM(CASE WHEN s.status = 'VOIDED' THEN 1 ELSE 0 END) AS voids,
               SUM(CASE WHEN s.status = 'REFUNDED' THEN 1 ELSE 0 END) AS refunds,
               SUM(CASE WHEN s.status <> 'COMPLETED' THEN s.totalCents ELSE 0 END) / 100.0 AS reversedValue
        FROM sales s LEFT JOIN users u ON u.id = s.cashierId
        WHERE s.createdAt >= :startMs AND s.createdAt < :endMs
        GROUP BY s.cashierId
    """)
    fun staffActivity(startMs: Long, endMs: Long = Long.MAX_VALUE): Flow<List<StaffActivityRow>>

    /** Units sold per product per local day (completed sales), for demand forecasting. [offsetMs] is the phone's UTC offset. */
    @Query("""
        SELECT si.productId AS productId, ((s.createdAt + :offsetMs) / 86400000) AS day,
               SUM(CASE WHEN si.weightKg > 0 THEN si.weightKg ELSE si.quantity END) AS qty
        FROM sale_items si INNER JOIN sales s ON si.saleId = s.id
        WHERE s.createdAt >= :startMs AND s.status = 'COMPLETED'
        GROUP BY si.productId, day
    """)
    fun getDailyProductUnits(startMs: Long, offsetMs: Long): Flow<List<DailyProductUnits>>

    /** When each product last sold (completed sales), for spotting dead stock. */
    @Query("""
        SELECT si.productId AS productId, MAX(s.createdAt) AS lastSoldAt
        FROM sale_items si
        INNER JOIN sales s ON si.saleId = s.id
        WHERE s.status = 'COMPLETED'
        GROUP BY si.productId
    """)
    fun getLastSoldTimes(): Flow<List<LastSold>>

    /**
     * Every sale made in the window, plus earlier sales refunded or voided inside it, with cost and discount in whole cents.
     * Feeds the profit by day and by shift tables, which count the return on the day it happened.
     */
    @Query("""
        SELECT s.id AS saleId, s.createdAt AS createdAt, s.cashierId AS cashierId, s.status AS status, s.statusChangedAt AS statusChangedAt,
               s.totalCents AS totalCents,
               CAST(ROUND(s.discountAmount * 100) AS INTEGER) AS discountCents,
               CAST(ROUND(s.taxAmount * 100) AS INTEGER) AS taxCents,
               CAST(ROUND(COALESCE((SELECT SUM(i.costTotal) FROM sale_items i WHERE i.saleId = s.id), 0.0) * 100) AS INTEGER) AS costCents
        FROM sales s
        WHERE (s.createdAt >= :start AND s.createdAt <= :end)
           OR (s.status IN ('REFUNDED', 'VOIDED') AND s.statusChangedAt >= :start AND s.statusChangedAt <= :end)
    """)
    suspend fun profitRows(start: Long, end: Long): List<ProfitSaleRow>

    /** Per-cashier counts and totals for the cashier report; discounts count only on completed sales. */
    @Query("""
        SELECT cashierId,
          SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END) AS sales,
          SUM(CASE WHEN status = 'COMPLETED' THEN CAST(ROUND(totalAmount * 100) AS INTEGER) ELSE 0 END) AS salesCents,
          SUM(CASE WHEN status = 'COMPLETED' THEN CAST(ROUND(discountAmount * 100) AS INTEGER) ELSE 0 END) AS discountCents,
          SUM(CASE WHEN status = 'REFUNDED' THEN 1 ELSE 0 END) AS refunds,
          SUM(CASE WHEN status = 'REFUNDED' THEN CAST(ROUND(totalAmount * 100) AS INTEGER) ELSE 0 END) AS refundCents,
          SUM(CASE WHEN status = 'VOIDED' THEN 1 ELSE 0 END) AS voids,
          SUM(CASE WHEN status = 'VOIDED' THEN CAST(ROUND(totalAmount * 100) AS INTEGER) ELSE 0 END) AS voidCents
        FROM sales WHERE createdAt >= :start AND createdAt < :end
        GROUP BY cashierId
    """)
    suspend fun cashierSales(start: Long, end: Long): List<CashierSalesRow>

    /** Takings by payment method from the sales ledger: what was sold and what was reversed later, in whole cents. */
    @Query("""
        SELECT method,
               SUM(CASE WHEN kind = 'SALE' THEN cents ELSE 0 END) AS soldCents,
               SUM(CASE WHEN kind = 'REVERSAL' THEN -cents ELSE 0 END) AS reversedCents
        FROM ledger_entries WHERE at >= :start AND at < :end GROUP BY method
    """)
    suspend fun ledgerByMethod(start: Long, end: Long): List<MethodLedgerRow>

    /** Quantity sold per product in a window, completed sales only. */
    @Query("""
        SELECT si.productId AS productId,
               SUM(CASE WHEN si.weightKg > 0 THEN si.weightKg ELSE si.quantity END) AS qty
        FROM sale_items si INNER JOIN sales s ON si.saleId = s.id
        WHERE s.createdAt >= :start AND s.createdAt <= :end AND s.status = 'COMPLETED'
        GROUP BY si.productId
    """)
    suspend fun soldBetween(start: Long, end: Long): List<SoldQty>

    @Query("SELECT si.productId AS productId, MAX(s.createdAt) AS lastSoldAt FROM sale_items si INNER JOIN sales s ON si.saleId = s.id WHERE s.status = 'COMPLETED' GROUP BY si.productId")
    suspend fun lastSoldNow(): List<LastSold>

    /** Quantity on every sale line since [since], whatever happened to the sale later: each sale took stock when it was made. */
    @Query("""
        SELECT si.productId AS productId,
               SUM(CASE WHEN si.weightKg > 0 THEN si.weightKg ELSE si.quantity END) AS qty
        FROM sale_items si INNER JOIN sales s ON si.saleId = s.id
        WHERE s.createdAt >= :since
        GROUP BY si.productId
    """)
    suspend fun soldQtySince(since: Long): List<SoldQty>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSale(sale: Sale): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSaleItems(items: List<SaleItem>)


    @Transaction
    @Query("""
        SELECT * FROM sales 
        WHERE receiptNumber LIKE '%' || :query || '%'
           OR notes LIKE '%' || :query || '%'
           OR mpesaRef LIKE '%' || :query || '%'
        ORDER BY createdAt DESC
        LIMIT 100
    """)
    fun searchSales(query: String): Flow<List<SaleWithItems>>

    /** Paged Sales History: COMPLETED sales only; a blank [query] matches everything. */
    @Transaction
    @Query("""
        SELECT * FROM sales
        WHERE status = 'COMPLETED' AND (:query = ''
           OR receiptNumber LIKE '%' || :query || '%'
           OR notes LIKE '%' || :query || '%'
           OR mpesaRef LIKE '%' || :query || '%')
        ORDER BY createdAt DESC
    """)
    fun pagedCompletedSales(query: String): PagingSource<Int, SaleWithItems>

    /** Record count and revenue for the same filter as [pagedCompletedSales] (computed in SQL,
     *  so the totals stay correct even though only one page is loaded at a time). */
    @Query("""
        SELECT COUNT(*) AS count, COALESCE(SUM(totalCents), 0) / 100.0 AS total FROM sales
        WHERE status = 'COMPLETED' AND (:query = ''
           OR receiptNumber LIKE '%' || :query || '%'
           OR notes LIKE '%' || :query || '%'
           OR mpesaRef LIKE '%' || :query || '%')
    """)
    fun completedSalesStats(query: String): Flow<SaleStats>

    /** Only a COMPLETED sale can be refunded; returns rows changed (0 = already refunded/voided).
     *  Existing sale notes are kept and the reason is appended. */
    @Query("UPDATE sales SET status = 'REFUNDED', statusChangedAt = CAST(strftime('%s','now') AS INTEGER) * 1000, notes = CASE WHEN notes = '' THEN :reason ELSE notes || ' | ' || :reason END WHERE id = :saleId AND status = 'COMPLETED'")
    suspend fun markRefunded(saleId: Long, reason: String): Int

    @Query("UPDATE sales SET status = 'VOIDED', statusChangedAt = CAST(strftime('%s','now') AS INTEGER) * 1000, notes = CASE WHEN notes = '' THEN :reason ELSE notes || ' | ' || :reason END WHERE id = :saleId AND status = 'COMPLETED'")
    suspend fun markVoided(saleId: Long, reason: String): Int

    @Insert suspend fun insertLedgerEntry(entry: LedgerEntry)

    @Query("SELECT * FROM sales WHERE id = :saleId")
    suspend fun saleRow(saleId: Long): Sale?

    @Query("SELECT * FROM ledger_entries WHERE saleId = :saleId ORDER BY id ASC")
    suspend fun ledgerFor(saleId: Long): List<LedgerEntry>

    /** Refunds a completed sale and writes its reversal line in the same transaction; returns rows changed (0 = nothing to refund). */
    @Transaction
    suspend fun refundSale(saleId: Long, reason: String): Int {
        val changed = markRefunded(saleId, reason)
        if (changed > 0) saleRow(saleId)?.let { insertLedgerEntry(reversalOf(it)) }
        return changed
    }

    /** Voids a completed sale and writes its reversal line in the same transaction; returns rows changed. */
    @Transaction
    suspend fun voidSale(saleId: Long, reason: String): Int {
        val changed = markVoided(saleId, reason)
        if (changed > 0) saleRow(saleId)?.let { insertLedgerEntry(reversalOf(it)) }
        return changed
    }

    /** Completed sales that carry an M-Pesa code, for matching against the messages this phone received. */
    @Query("""
        SELECT * FROM sales WHERE status = 'COMPLETED' AND mpesaRef IS NOT NULL AND mpesaRef != ''
        AND createdAt >= :startMs AND createdAt < :endMs ORDER BY createdAt DESC
    """)
    suspend fun mpesaSalesBetween(startMs: Long, endMs: Long): List<Sale>

    /** Refunded or voided sales that carry an M-Pesa code, newest change first. */
    @Query("""
        SELECT * FROM sales WHERE status IN ('REFUNDED', 'VOIDED') AND mpesaRef IS NOT NULL AND mpesaRef != ''
        ORDER BY statusChangedAt DESC LIMIT 200
    """)
    suspend fun refundedMpesaSales(): List<Sale>

    @Query("SELECT COUNT(*) FROM sales")
    suspend fun saleCount(): Int

    /** Profit on lines whose cost is known (sales made before batch costing have none). */
    @Query("""
        SELECT ROUND(COALESCE(SUM(si.lineTotal - si.costTotal), 0.0), 2) FROM sale_items si
        JOIN sales s ON s.id = si.saleId
        WHERE s.status = 'COMPLETED' AND s.createdAt >= :startMs AND s.createdAt < :endMs AND si.costTotal > 0
    """)
    suspend fun profitBetween(startMs: Long, endMs: Long): Double

    /**
     * M-Pesa references that are spoken for. A completed sale holds its code, and so does a refunded one:
     * the customer got that money back, so the same payment must not buy goods a second time. A voided
     * sale (a ringing mistake) releases its code so the sale can be rung again.
     */
    @Query("SELECT UPPER(mpesaRef) FROM sales WHERE mpesaRef IS NOT NULL AND mpesaRef != '' AND status IN ('COMPLETED', 'REFUNDED')")
    fun claimedMpesaRefs(): kotlinx.coroutines.flow.Flow<List<String>>

    /** How many completed or refunded sales already carry this M-Pesa reference (see [claimedMpesaRefs]). */
    @Query("SELECT COUNT(*) FROM sales WHERE mpesaRef = :ref COLLATE NOCASE AND status IN ('COMPLETED', 'REFUNDED')")
    suspend fun countClaimingMpesaRef(ref: String): Int

    /** Finds a sale by receipt number and creation time (how a synced sale is matched on the main device). */
    @Query("SELECT * FROM sales WHERE receiptNumber = :receipt AND createdAt = :createdAt LIMIT 1")
    suspend fun findByReceiptAndTime(receipt: String, createdAt: Long): Sale?

    /** Ids of a sale's lines in the order they were inserted. */
    @Query("SELECT id FROM sale_items WHERE saleId = :saleId ORDER BY id ASC")
    suspend fun getItemIds(saleId: Long): List<Long>

    @Transaction
    suspend fun insertSaleWithItems(sale: Sale, items: List<SaleItem>): Long {
        val saleId = insertSale(sale.copy(
            totalCents = com.minimart.pos.util.Money.fromDouble(sale.totalAmount).cents,
            cashPortionCents = com.minimart.pos.util.Money.fromDouble(sale.cashPortion).cents
        ))
        val itemsWithSaleId = items.map { it.copy(saleId = saleId) }
        insertSaleItems(itemsWithSaleId)
        insertLedgerEntry(saleLineOf(sale, saleId))
        // A sale that arrives already refunded or voided (a synced one) is recorded as sold and then taken back.
        if (sale.status != SaleStatus.COMPLETED) insertLedgerEntry(reversalOf(sale.copy(id = saleId)))
        return saleId
    }
}

data class BasketRow(val baskets: Int, val lines: Int, val multiLineBaskets: Int)
data class PairRow(val nameA: String, val nameB: String, val times: Int)
data class StaffActivityRow(val cashierId: Long, val name: String, val sales: Int, val revenue: Double, val voids: Int, val refunds: Int, val reversedValue: Double)

data class DailyProductUnits(val productId: Long, val day: Long, val qty: Double)

data class ProductSalesStat(
    val productId: Long,
    val productName: String,
    val category: String,
    val qty: Double,
    val revenue: Double,
    val cost: Double,
    val costedRevenue: Double
)

/** One cashier's sales over a period, in whole cents so nothing is added as a Double. */
data class CashierSalesRow(
    val cashierId: Long, val sales: Int, val salesCents: Long, val discountCents: Long,
    val refunds: Int, val refundCents: Long, val voids: Int, val voidCents: Long
)

data class ProfitSaleRow(
    val saleId: Long, val createdAt: Long, val cashierId: Long, val status: String, val statusChangedAt: Long,
    val totalCents: Long, val discountCents: Long, val taxCents: Long, val costCents: Long
)

data class MethodLedgerRow(val method: String, val soldCents: Long, val reversedCents: Long)

data class SoldQty(val productId: Long, val qty: Double)

data class LastSold(val productId: Long, val lastSoldAt: Long)

data class SaleStats(val count: Int, val total: Double)

data class TopSellerResult(
    val productId: Long,
    val productName: String,
    val totalQty: Int,
    val totalRevenue: Double
)

// Search extension added at end — actually must go inside interface
// Will patch inline instead

data class SaleCostRow(val saleId: Long, val cost: Double)

private fun saleLineOf(sale: Sale, id: Long) = LedgerEntry(
    kind = LedgerEntry.SALE, saleId = id, receipt = sale.receiptNumber,
    cents = centsOf(sale.totalAmount), cashCents = centsOf(sale.cashPortion), method = sale.paymentMethod.name)

private fun reversalOf(sale: Sale) = LedgerEntry(
    kind = LedgerEntry.REVERSAL, saleId = sale.id, receipt = sale.receiptNumber,
    cents = -centsOf(sale.totalAmount), cashCents = -centsOf(sale.cashPortion), method = sale.paymentMethod.name)

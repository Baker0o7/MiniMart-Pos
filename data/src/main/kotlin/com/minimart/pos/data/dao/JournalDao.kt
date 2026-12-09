package com.minimart.pos.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.minimart.pos.data.entity.JournalEntry
import com.minimart.pos.data.entity.JournalLineRow

@Dao
interface JournalDao {
    @Insert suspend fun insertEntry(e: JournalEntry): Long
    @Insert suspend fun insertLines(lines: List<JournalLineRow>)

    @Query("SELECT id FROM journal_entries WHERE sourceType = :type AND sourceId = :sourceId LIMIT 1")
    suspend fun entryId(type: String, sourceId: Long): Long?

    @Query("SELECT sourceId FROM journal_entries WHERE sourceType = :type")
    suspend fun postedIds(type: String): List<Long>

    /** Debit and credit per account between two times (inclusive start, exclusive end). */
    @Query("""
        SELECT l.account AS account, COALESCE(SUM(l.debit), 0) AS debit, COALESCE(SUM(l.credit), 0) AS credit
        FROM journal_lines l JOIN journal_entries e ON e.id = l.entryId
        WHERE e.at >= :start AND e.at < :end GROUP BY l.account
    """)
    suspend fun totals(start: Long, end: Long): List<AccountTotalRow>

    @Query("SELECT * FROM journal_entries WHERE at >= :start AND at < :end ORDER BY at DESC, id DESC LIMIT :limit")
    suspend fun entries(start: Long, end: Long, limit: Int): List<JournalEntry>

    @Query("SELECT * FROM journal_lines WHERE entryId IN (:ids) ORDER BY entryId, id")
    suspend fun linesFor(ids: List<Long>): List<JournalLineRow>

    @Query("SELECT COUNT(*) FROM journal_entries")
    suspend fun count(): Int

    @Query("SELECT COALESCE(MIN(at), 0) FROM journal_entries")
    suspend fun firstEntryAt(): Long

    @Query("SELECT * FROM journal_entries WHERE id = :id")
    suspend fun entryById(id: Long): JournalEntry?

    /** How many entries undo [id]. More than zero means it has been reversed. */
    @Query("SELECT COUNT(*) FROM journal_entries WHERE reversesId = :id")
    suspend fun reversalsOf(id: Long): Int

    /** The ids among [ids] that some other entry reverses. */
    @Query("SELECT reversesId FROM journal_entries WHERE reversesId IN (:ids)")
    suspend fun reversedAmong(ids: List<Long>): List<Long>

    // ── What still needs posting: source records with no journal entry yet ────────────────────────────────────
    @Query("""
        SELECT s.id AS id, s.receiptNumber AS receipt, s.createdAt AS at, s.statusChangedAt AS changedAt, s.status AS status,
               s.totalCents AS totalCents,
               CAST(ROUND(s.taxAmount * 100) AS INTEGER) AS taxCents,
               CAST(ROUND(s.discountAmount * 100) AS INTEGER) AS discountCents,
               s.cashPortionCents AS cashCents, s.paymentMethod AS method,
               CAST(ROUND(COALESCE((SELECT SUM(i.costTotal) FROM sale_items i WHERE i.saleId = s.id), 0.0) * 100) AS INTEGER) AS costCents
        FROM sales s
        WHERE s.id NOT IN (SELECT sourceId FROM journal_entries WHERE sourceType = 'SALE')
        ORDER BY s.id
    """)
    suspend fun unpostedSales(): List<SaleSourceRow>

    /** Refunded or voided sales whose original entry exists but whose reversal does not. */
    @Query("""
        SELECT s.id AS id, s.receiptNumber AS receipt, s.createdAt AS at, s.statusChangedAt AS changedAt, s.status AS status,
               s.totalCents AS totalCents,
               CAST(ROUND(s.taxAmount * 100) AS INTEGER) AS taxCents,
               CAST(ROUND(s.discountAmount * 100) AS INTEGER) AS discountCents,
               s.cashPortionCents AS cashCents, s.paymentMethod AS method,
               CAST(ROUND(COALESCE((SELECT SUM(i.costTotal) FROM sale_items i WHERE i.saleId = s.id), 0.0) * 100) AS INTEGER) AS costCents
        FROM sales s
        WHERE s.status != 'COMPLETED'
          AND s.id IN (SELECT sourceId FROM journal_entries WHERE sourceType = 'SALE')
          AND s.id NOT IN (SELECT sourceId FROM journal_entries WHERE sourceType = 'SALE_REVERSAL')
        ORDER BY s.id
    """)
    suspend fun unpostedReversals(): List<SaleSourceRow>

    @Query("""
        SELECT id, createdAt AS at, category, title, CAST(ROUND(amount * 100) AS INTEGER) AS cents, paidFromDrawer AS fromDrawer
        FROM expenses WHERE id NOT IN (SELECT sourceId FROM journal_entries WHERE sourceType = 'EXPENSE') ORDER BY id
    """)
    suspend fun unpostedExpenses(): List<ExpenseSourceRow>

    @Query("""
        SELECT b.id AS id, b.receivedAt AS at, b.source AS source, COALESCE(p.name, '') AS product,
               CAST(ROUND(b.quantity * b.unitCost * 100) AS INTEGER) AS cents
        FROM stock_batches b LEFT JOIN products p ON p.id = b.productId
        WHERE b.id NOT IN (SELECT sourceId FROM journal_entries WHERE sourceType = 'STOCK_IN') ORDER BY b.id
    """)
    suspend fun unpostedBatches(): List<BatchSourceRow>

    @Query("""
        SELECT id, at, cents, poId, note FROM supplier_payments
        WHERE id NOT IN (SELECT sourceId FROM journal_entries WHERE sourceType = 'SUPPLIER_PAYMENT') ORDER BY id
    """)
    suspend fun unpostedSupplierPayments(): List<SupplierPaymentSourceRow>

    @Query("""
        SELECT id, at, grossCents, feeCents, note FROM mpesa_settlements
        WHERE id NOT IN (SELECT sourceId FROM journal_entries WHERE sourceType = 'MPESA_SETTLEMENT') ORDER BY id
    """)
    suspend fun unpostedSettlements(): List<SettlementSourceRow>

    @Query("""
        SELECT id, at, productName, reason, CAST(ROUND(costValue * 100) AS INTEGER) AS cents FROM stock_losses
        WHERE id NOT IN (SELECT sourceId FROM journal_entries WHERE sourceType = 'STOCK_LOSS') ORDER BY id
    """)
    suspend fun unpostedLosses(): List<LossSourceRow>

    /** Customer payments (money paid in, not tied to a sale) and account corrections, as signed whole cents. */
    @Query("""
        SELECT id, createdAt AS at, type, notes, CAST(ROUND(amount * 100) AS INTEGER) AS cents FROM credit_transactions
        WHERE ((type = 'CREDIT_ADDED' AND saleId IS NULL) OR type = 'ADJUSTMENT')
          AND id NOT IN (SELECT sourceId FROM journal_entries WHERE sourceType IN ('CUSTOMER_PAYMENT', 'ACCOUNT_ADJUSTMENT')) ORDER BY id
    """)
    suspend fun unpostedCreditTx(): List<CreditSourceRow>
}

data class AccountTotalRow(val account: String, val debit: Long, val credit: Long)
data class SaleSourceRow(
    val id: Long, val receipt: String, val at: Long, val changedAt: Long, val status: String, val totalCents: Long,
    val taxCents: Long, val discountCents: Long, val cashCents: Long, val method: String, val costCents: Long
)
data class ExpenseSourceRow(val id: Long, val at: Long, val category: String, val title: String, val cents: Long, val fromDrawer: Boolean)
data class BatchSourceRow(val id: Long, val at: Long, val source: String, val product: String, val cents: Long)
data class SettlementSourceRow(val id: Long, val at: Long, val grossCents: Long, val feeCents: Long, val note: String)
data class SupplierPaymentSourceRow(val id: Long, val at: Long, val cents: Long, val poId: Long, val note: String)
data class LossSourceRow(val id: Long, val at: Long, val productName: String, val reason: String, val cents: Long)
data class CreditSourceRow(val id: Long, val at: Long, val type: String, val notes: String, val cents: Long)

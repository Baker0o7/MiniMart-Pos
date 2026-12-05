package com.minimart.pos.data.repository

import androidx.room.withTransaction
import com.minimart.pos.data.dao.SaleSourceRow
import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.entity.JournalEntry
import com.minimart.pos.data.entity.JournalLineRow
import com.minimart.pos.util.*
import javax.inject.Inject

/** One posted entry with its lines, for the journal screen and export. */
data class JournalView(val entry: JournalEntry, val lines: List<PostingLine>)

/**
 * Posts the shop's records into the double-entry ledger and reads it back.
 *
 * Posting is a scan, not a hook: [post] finds every sale, expense, stock delivery, payment and loss that has no entry
 * yet and posts it, once (a unique source key makes a repeat a no-op). That is why it covers old history on the first run
 * and needs no change to the many places that create transactions. Refunds and voids are posted as reversing entries,
 * never by editing the sale's entry; the journal itself is append-only (see LedgerTriggers).
 */
class LedgerRepository @Inject constructor(private val db: AppDatabase) {
    private val dao get() = db.journalDao()

    private fun facts(r: SaleSourceRow) = SaleFacts(r.id, r.receipt, r.at, r.totalCents, r.taxCents, r.discountCents, r.cashCents, r.method, r.costCents)

    private suspend fun save(d: JournalDraft, reverses: Long = 0L) {
        check(d.isBalanced) { "Entry ${d.sourceType}#${d.sourceId} does not balance" }
        val id = dao.insertEntry(JournalEntry(at = d.at, sourceType = d.sourceType, sourceId = d.sourceId, memo = d.memo, reversesId = reverses))
        dao.insertLines(d.lines.map { JournalLineRow(entryId = id, account = it.account, debit = it.debit, credit = it.credit) })
    }

    /** Posts everything not yet posted. Returns how many entries were added. */
    suspend fun post(): Int = db.withTransaction {
        var n = 0
        suspend fun add(d: JournalDraft?, reverses: Long = 0L) { if (d != null) { save(d, reverses); n++ } }

        for (r in dao.unpostedBatches()) add(JournalBuilder.stockIn(r.id, r.at, "Stock in: ${r.product}${if (r.source.isBlank()) "" else " (${r.source})"}", r.cents, r.source.startsWith("PO #")))
        for (r in dao.unpostedSales()) add(JournalBuilder.sale(facts(r)))
        for (r in dao.unpostedReversals()) {
            val original = JournalBuilder.sale(facts(r)) ?: continue
            val originalId = dao.entryId(JournalBuilder.SALE, r.id) ?: continue
            add(JournalBuilder.saleReversal(original, if (r.changedAt > 0) r.changedAt else r.at, r.status), originalId)
        }
        for (r in dao.unpostedExpenses()) add(JournalBuilder.expense(r.id, r.at, r.category, r.title, r.cents, r.fromDrawer))
        for (r in dao.unpostedSupplierPayments()) add(JournalBuilder.supplierPayment(r.id, r.at, "Paid supplier (order #${r.poId})${if (r.note.isBlank()) "" else ": ${r.note}"}", r.cents))
        for (r in dao.unpostedSettlements()) add(JournalBuilder.mpesaSettlement(r.id, r.at, "M-Pesa payout${if (r.note.isBlank()) "" else ": ${r.note}"}", r.grossCents, r.feeCents))
        for (r in dao.unpostedLosses()) add(JournalBuilder.stockLoss(r.id, r.at, "Stock loss: ${r.productName} (${r.reason.lowercase()})", r.cents))
        for (r in dao.unpostedCreditTx()) add(
            if (r.type == "ADJUSTMENT") JournalBuilder.accountAdjustment(r.id, r.at, "Customer account adjustment${if (r.notes.isBlank()) "" else ": ${r.notes}"}", r.cents)
            else JournalBuilder.customerPayment(r.id, r.at, "Customer paid on account", r.cents)
        )
        n
    }

    suspend fun trialBalance(start: Long = 0L, end: Long = Long.MAX_VALUE): List<AccountBalance> =
        TrialBalance.build(dao.totals(start, end).flatMap { listOf(PostingLine(it.account, debit = it.debit), PostingLine(it.account, credit = it.credit)).filter { l -> l.debit + l.credit > 0 } })

    suspend fun journal(start: Long, end: Long, limit: Int = 200): List<JournalView> {
        val entries = dao.entries(start, end, limit)
        if (entries.isEmpty()) return emptyList()
        val lines = dao.linesFor(entries.map { it.id }).groupBy { it.entryId }
        return entries.map { e -> JournalView(e, (lines[e.id] ?: emptyList()).map { PostingLine(it.account, it.debit, it.credit) }) }
    }

    /** The ledger compared with the stock batches, customer accounts and supplier balances. */
    suspend fun checks(): List<LedgerCheck> {
        val tb = trialBalance()
        fun bal(code: String) = tb.firstOrNull { it.account.code == code }?.balance ?: 0L
        val batchValue = Money.fromDouble(db.batchDao().batchStockValueNow()).cents
        val owedByCustomers = db.customerDao().owedByCustomersCents()
        val owedToSuppliers = MoneyReportsRepository(db).balances().sumOf { it.owed.cents }
        return listOf(
            LedgerChecks.inventory(bal(Accounts.INVENTORY), batchValue),
            LedgerChecks.customers(bal(Accounts.RECEIVABLE), owedByCustomers),
            LedgerChecks.suppliers(bal(Accounts.PAYABLE), owedToSuppliers)
        )
    }
}

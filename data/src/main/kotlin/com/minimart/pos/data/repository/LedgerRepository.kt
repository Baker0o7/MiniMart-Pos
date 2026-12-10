package com.minimart.pos.data.repository

import androidx.room.withTransaction
import com.minimart.pos.data.dao.SaleSourceRow
import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.entity.ClosedPeriod
import com.minimart.pos.data.entity.JournalEntry
import com.minimart.pos.data.entity.JournalLineRow
import com.minimart.pos.util.*
import java.time.ZoneId
import javax.inject.Inject

/** One posted entry with its lines, for the journal screen and export. */
data class JournalView(val entry: JournalEntry, val lines: List<PostingLine>, val reversed: Boolean = false)

/** What happened when the owner asked to close a month or reverse an entry. [message] is shown as written. */
sealed class LedgerAction {
    data class Done(val message: String) : LedgerAction()
    data class Refused(val message: String) : LedgerAction()
}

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

    /** The first moment still open for posting: nothing is ever booked into a closed month. */
    private suspend fun openFrom(zone: ZoneId): Long = PeriodClose.openFrom(db.closedPeriodDao().months(), zone)

    private suspend fun save(d0: JournalDraft, reverses: Long = 0L, openFrom: Long = 0L, zone: ZoneId = ZoneId.systemDefault()) {
        check(d0.isBalanced) { "Entry ${d0.sourceType}#${d0.sourceId} does not balance" }
        // A record dated inside a closed month is booked on the first open day, with its real date in the memo.
        val d = if (d0.at < openFrom) d0.copy(at = PeriodClose.bookedAt(d0.at, openFrom), memo = PeriodClose.lateMemo(d0.memo, d0.at, zone)) else d0
        val id = dao.insertEntry(JournalEntry(at = d.at, sourceType = d.sourceType, sourceId = d.sourceId, memo = d.memo, reversesId = reverses))
        dao.insertLines(d.lines.map { JournalLineRow(entryId = id, account = it.account, debit = it.debit, credit = it.credit) })
    }

    /** Posts everything not yet posted. Returns how many entries were added. */
    suspend fun post(): Int = db.withTransaction {
        var n = 0
        val zone = ZoneId.systemDefault()
        val open = openFrom(zone)
        suspend fun add(d: JournalDraft?, reverses: Long = 0L) { if (d != null) { save(d, reverses, open, zone); n++ } }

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
        val reversed = dao.reversedAmong(entries.map { it.id }).toSet()
        return entries.map { e -> JournalView(e, (lines[e.id] ?: emptyList()).map { PostingLine(it.account, it.debit, it.credit) }, e.id in reversed) }
    }

    suspend fun closedMonths(): List<ClosedPeriod> = db.closedPeriodDao().all()

    /** The month that may be closed next, or null when there is nothing to close yet. */
    suspend fun nextToClose(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String? {
        post() // the first entry date is only known once records have been posted
        return PeriodClose.nextToClose(db.closedPeriodDao().months(), dao.firstEntryAt(), now, zone)
    }

    /**
     * Closes the next month: posts everything first, refuses while the ledger disagrees with the stock, customer or supplier
     * records (a month should not be locked on figures that do not hold together), then records the month as closed for good.
     */
    suspend fun closeNextMonth(by: String, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): LedgerAction {
        post()
        val month = nextToClose(now, zone) ?: return LedgerAction.Refused("There is no finished month left to close.")
        val bad = checks().filter { !it.matches }
        if (bad.isNotEmpty()) return LedgerAction.Refused("The books do not agree with your records yet (${bad.joinToString { it.title }}). Open the Checks tab, fix the difference, then close the month.")
        val start = PeriodClose.startOf(month, zone); val end = PeriodClose.endOf(month, zone)
        val tb = trialBalance(start, end)
        val row = ClosedPeriod(month = month, closedAt = now, closedBy = by, netProfitCents = TrialBalance.profit(tb), debitsCents = tb.sumOf { it.debit })
        return try {
            db.closedPeriodDao().insert(row)
            LedgerAction.Done("$month is closed. Nothing new can be booked into it.")
        } catch (e: android.database.sqlite.SQLiteConstraintException) { LedgerAction.Refused("That month is already closed.") }
    }

    /** Reverses one posted entry, dated now, with the reason in its memo. The original is never touched. */
    suspend fun reverseEntry(entryId: Long, reason: String, now: Long = System.currentTimeMillis()): LedgerAction = db.withTransaction {
        val entry = dao.entryById(entryId) ?: return@withTransaction LedgerAction.Refused("That entry no longer exists.")
        ManualReversal.refusal(entry.sourceType, entry.reversesId, dao.reversalsOf(entryId) > 0, reason)?.let { return@withTransaction LedgerAction.Refused(it) }
        val lines = dao.linesFor(listOf(entryId)).map { PostingLine(it.account, it.debit, it.credit) }
        save(ManualReversal.draft(entryId, entry.memo, lines, now, reason), reverses = entryId, openFrom = openFrom(ZoneId.systemDefault()))
        LedgerAction.Done("Entry #$entryId reversed. Enter the corrected record in the app and it will be posted as a new entry.")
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

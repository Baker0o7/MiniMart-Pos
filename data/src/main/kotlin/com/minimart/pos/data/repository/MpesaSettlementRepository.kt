package com.minimart.pos.data.repository

import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.entity.MpesaSettlement
import com.minimart.pos.util.SettlementRules
import com.minimart.pos.util.SettlementRow
import com.minimart.pos.util.SettlementSummary
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** Records Safaricom payouts. The ledger posts them (Dr funds outside the drawer and M-Pesa charges, Cr M-Pesa) on its next scan. */
class MpesaSettlementRepository @Inject constructor(private val db: AppDatabase, private val ledger: LedgerRepository) {
    fun since(start: Long): Flow<List<MpesaSettlement>> = db.mpesaSettlementDao().since(start)

    /** Returns a plain-language problem, or null when saved. */
    suspend fun record(grossCents: Long, feeCents: Long, note: String, by: String, at: Long = System.currentTimeMillis()): String? {
        SettlementRules.validate(grossCents, feeCents)?.let { return it }
        db.mpesaSettlementDao().insert(MpesaSettlement(at = at, grossCents = grossCents, feeCents = feeCents, note = note.trim().take(80), recordedBy = by))
        ledger.post()
        return null
    }

    /** What is still at Safaricom, from the ledger's M-Pesa account, plus the payouts since [start]. */
    suspend fun summary(rows: List<MpesaSettlement>): SettlementSummary {
        ledger.post()
        val waiting = ledger.trialBalance().firstOrNull { it.account.code == com.minimart.pos.util.Accounts.MPESA }?.balance ?: 0L
        return SettlementRules.summarize(waiting, rows.map { SettlementRow(it.at, it.grossCents, it.feeCents) })
    }
}

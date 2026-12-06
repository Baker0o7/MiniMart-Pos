package com.minimart.pos.data.repository

import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.entity.MpesaRefundSent
import com.minimart.pos.data.entity.PaymentMethod
import com.minimart.pos.util.MpesaRefunds
import com.minimart.pos.util.RefundCandidate
import com.minimart.pos.util.RefundSent
import javax.inject.Inject

/** Which refunded M-Pesa sales still need their money sent back, and recording that it was. */
class MpesaRefundRepository @Inject constructor(private val db: AppDatabase) {
    private fun cents(d: Double) = Math.round(d * 100)

    suspend fun pending(): List<RefundCandidate> {
        val candidates = db.saleDao().refundedMpesaSales().map {
            RefundCandidate(it.id, it.receiptNumber,
                MpesaRefunds.mpesaPart(it.paymentMethod == PaymentMethod.MPESA, cents(it.totalAmount), cents(it.amountPaid), cents(it.cashPortion)),
                it.statusChangedAt, it.status == com.minimart.pos.data.entity.SaleStatus.VOIDED)
        }
        return MpesaRefunds.pending(candidates, db.mpesaRefundDao().all().map { RefundSent(it.saleId, it.cents) })
    }

    /** False when it was already recorded (or the sale is not waiting for a refund). */
    suspend fun markSent(saleId: Long, note: String, by: String, at: Long = System.currentTimeMillis()): Boolean {
        val c = pending().firstOrNull { it.saleId == saleId } ?: return false
        return db.mpesaRefundDao().insert(MpesaRefundSent(saleId = saleId, cents = c.mpesaCents, note = note.trim().take(40), at = at, recordedBy = by)) != -1L
    }
}

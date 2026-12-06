package com.minimart.pos.util

/** A refunded or voided sale that was paid (wholly or partly) by M-Pesa, so money may have to go back to the customer. */
data class RefundCandidate(val saleId: Long, val receipt: String, val mpesaCents: Long, val changedAt: Long, val voided: Boolean)

/** A record that the M-Pesa part of a refund was sent back. */
data class RefundSent(val saleId: Long, val cents: Long)

/**
 * Refunding a sale in the app only reverses the books; the customer's M-Pesa money still has to be sent back by hand.
 * This lists the ones where nobody has said that was done, so a refund is not forgotten (or paid twice).
 */
object MpesaRefunds {
    /** Cents of the sale that came in by M-Pesa: all of it for an M-Pesa sale, the non-cash, non-credit part of a split. */
    fun mpesaPart(methodIsMpesa: Boolean, totalCents: Long, amountPaidCents: Long, cashCents: Long): Long =
        (if (methodIsMpesa) totalCents else amountPaidCents - cashCents).coerceAtLeast(0L)

    fun pending(candidates: List<RefundCandidate>, sent: List<RefundSent>): List<RefundCandidate> {
        val done = sent.map { it.saleId }.toSet()
        return candidates.filter { it.mpesaCents > 0 && it.saleId !in done }.sortedByDescending { it.changedAt }
    }

    fun owedCents(pending: List<RefundCandidate>): Long = pending.sumOf { it.mpesaCents }
}

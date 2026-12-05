package com.minimart.pos.util

import kotlin.math.abs

/**
 * [confirmed] is true only for a payment Safaricom itself reported (the Daraja callback). A payment read from an SMS is
 * not confirmed: sender names can be spoofed, so a text message is a hint and never proof that money arrived.
 */
data class PaymentRecord(val code: String, val amount: Double, val receivedAt: Long, val sender: String = "", val confirmed: Boolean = false)

/** Where a recorded M-Pesa payment came from. Stored as text in `mpesa_payments.source`. */
object PaymentSource {
    const val SMS = "SMS"
    const val SAFARICOM = "SAFARICOM"
    fun isConfirmed(source: String) = source == SAFARICOM
}
data class MpesaSaleRecord(
    val saleId: Long, val receipt: String, val code: String, val saleTotal: Double,
    /** True when the whole sale was paid by M-Pesa, so the payment should equal the total. */
    val mpesaOnly: Boolean, val createdAt: Long
)

data class AmountMismatch(val sale: MpesaSaleRecord, val payment: PaymentRecord) {
    val difference: Double get() = payment.amount - sale.saleTotal
}

data class MpesaReconciliation(
    val matched: List<Pair<MpesaSaleRecord, PaymentRecord>>,
    /** Money arrived but no sale uses the code: a customer paid and was not rung up, or a code was mistyped. */
    val unclaimedPayments: List<PaymentRecord>,
    /** A sale says it was paid by M-Pesa, but no message from MPESA exists for that code. */
    val unverifiedSales: List<MpesaSaleRecord>,
    val mismatches: List<AmountMismatch>,
    /** The same code is on more than one live sale. */
    val reusedCodes: Map<String, List<MpesaSaleRecord>>,
    /** Sales whose payment is backed only by an SMS. Normal without instant M-Pesa, but not proof of payment. */
    val smsOnly: List<Pair<MpesaSaleRecord, PaymentRecord>> = emptyList(),
    /** Different codes with the same sender and amount a couple of minutes apart: possibly one payment entered twice. */
    val possibleDuplicates: List<Pair<PaymentRecord, PaymentRecord>> = emptyList()
) {
    val smsOnlyTotal: Double get() = smsOnly.sumOf { it.first.saleTotal }
    val unclaimedTotal: Double get() = unclaimedPayments.sumOf { it.amount }
    val unverifiedTotal: Double get() = unverifiedSales.sumOf { it.saleTotal }
    val needsAttention: Boolean get() =
        unclaimedPayments.isNotEmpty() || unverifiedSales.isNotEmpty() || mismatches.isNotEmpty() || reusedCodes.isNotEmpty()
    val problemCount: Int get() = unclaimedPayments.size + unverifiedSales.size + mismatches.size + reusedCodes.size
}

/** Lines up M-Pesa messages received on this phone against the sales that say they were paid by M-Pesa. */
object MpesaReconciler {
    private fun norm(code: String) = code.trim().uppercase()

    fun reconcile(payments: List<PaymentRecord>, sales: List<MpesaSaleRecord>, tolerance: Double = 0.5): MpesaReconciliation {
        val byCode = payments.associateBy { norm(it.code) }
        val salesByCode = sales.filter { norm(it.code).isNotEmpty() }.groupBy { norm(it.code) }

        val matched = mutableListOf<Pair<MpesaSaleRecord, PaymentRecord>>()
        val unverified = mutableListOf<MpesaSaleRecord>()
        val mismatches = mutableListOf<AmountMismatch>()

        for ((code, group) in salesByCode) {
            val pay = byCode[code]
            if (pay == null) { unverified += group; continue }
            for (sale in group) {
                matched += sale to pay
                // A split sale only needs the payment not to exceed its total; a pure M-Pesa sale must match it.
                val off = if (sale.mpesaOnly) abs(pay.amount - sale.saleTotal) > tolerance else pay.amount > sale.saleTotal + tolerance
                if (off && group.size == 1) mismatches += AmountMismatch(sale, pay)
            }
        }
        val unclaimed = payments.filter { norm(it.code) !in salesByCode }.sortedByDescending { it.receivedAt }
        val reused = salesByCode.filterValues { it.size > 1 }
        val smsOnly = matched.filter { !it.second.confirmed }
        return MpesaReconciliation(matched, unclaimed, unverified.sortedByDescending { it.createdAt }, mismatches, reused,
            smsOnly, findPossibleDuplicates(payments))
    }

    /** Same sender and amount, different codes, within [windowMs]. Only a hint: two real identical payments also look like this. */
    fun findPossibleDuplicates(payments: List<PaymentRecord>, windowMs: Long = 2 * 60_000L): List<Pair<PaymentRecord, PaymentRecord>> {
        val found = mutableListOf<Pair<PaymentRecord, PaymentRecord>>()
        val groups = payments.filter { it.sender.isNotBlank() }
            .groupBy { it.sender.trim().uppercase() to Math.round(it.amount * 100) }
        for (g in groups.values) {
            val sorted = g.sortedBy { it.receivedAt }
            for (i in 1 until sorted.size) {
                val a = sorted[i - 1]; val b = sorted[i]
                if (norm(a.code) != norm(b.code) && b.receivedAt - a.receivedAt <= windowMs) found += a to b
            }
        }
        return found
    }
}

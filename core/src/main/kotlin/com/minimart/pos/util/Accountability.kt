package com.minimart.pos.util

/** Wrong-PIN lockout state for supervisor approval. Immutable: each attempt returns the next state. */
data class ApprovalThrottle(val failures: Int = 0, val lockedUntil: Long = 0L) {
    fun isLocked(now: Long) = now < lockedUntil
    fun secondsLeft(now: Long) = if (isLocked(now)) ((lockedUntil - now + 999) / 1000).toInt() else 0

    /** A wrong PIN. After [MAX_FAILURES] in a row the keypad locks, for longer each time it happens again. */
    fun failed(now: Long): ApprovalThrottle {
        val n = failures + 1
        if (n < MAX_FAILURES) return copy(failures = n)
        val rounds = n / MAX_FAILURES
        val lock = (BASE_LOCK_MS * (1L shl (rounds - 1).coerceAtMost(6))).coerceAtMost(MAX_LOCK_MS)
        return ApprovalThrottle(n, now + lock)
    }

    companion object {
        const val MAX_FAILURES = 3
        const val BASE_LOCK_MS = 30_000L
        const val MAX_LOCK_MS = 15 * 60_000L
    }
}

/** What needs a supervisor. Owners and managers act freely; cashiers ask one of them to enter their PIN. */
enum class SensitiveAction { DISCOUNT, REFUND, VOID }

/** One cashier's activity over a period, gathered from sales, shifts and drawer events. */
data class CashierDayInput(
    val cashierId: Long, val name: String,
    val sales: Int, val salesTotal: Money, val discountTotal: Money,
    val refunds: Int, val refundTotal: Money, val voids: Int, val voidTotal: Money,
    val noSaleOpens: Int, val shifts: Int,
    /** Closing cash minus expected cash over closed shifts: negative is short. */
    val cashVariance: Money
)

enum class CashierFlag { CASH_SHORT, CASH_OVER, HIGH_DISCOUNTS, MANY_REFUNDS, MANY_NO_SALES }

data class CashierPerformance(
    val input: CashierDayInput,
    val averageBasket: Money,
    /** Discounts as a percentage of sales before discount; null with no sales. */
    val discountPercent: Double?,
    val flags: List<CashierFlag>
)

data class AccountabilitySummary(val cashiers: Int, val sales: Money, val discounts: Money, val refundsAndVoids: Money, val cashVariance: Money, val flagged: Int)

/**
 * Builds the daily cashier report. Flags are prompts to look, not verdicts: a short drawer can be a counting
 * slip, and heavy discounts can be a manager's instruction. The limits are plain constants so a shop owner can be told them.
 */
object Accountability {
    const val CASH_TOLERANCE_CENTS = 5_000L       // 50.00 short or over is worth a look
    const val DISCOUNT_PERCENT_LIMIT = 10.0
    const val REFUND_SHARE_LIMIT = 0.05           // refunds + voids above 5% of the cashier's transactions
    const val MIN_TRANSACTIONS_FOR_RATE = 10
    const val NO_SALE_LIMIT = 3

    fun assess(i: CashierDayInput): CashierPerformance {
        val avg = if (i.sales > 0) Money.fromCents(i.salesTotal.cents / i.sales) else Money.ZERO
        val gross = i.salesTotal.cents + i.discountTotal.cents
        val pct = if (gross > 0) i.discountTotal.cents * 100.0 / gross else null
        val flags = mutableListOf<CashierFlag>()
        if (i.cashVariance.cents <= -CASH_TOLERANCE_CENTS) flags += CashierFlag.CASH_SHORT
        else if (i.cashVariance.cents >= CASH_TOLERANCE_CENTS) flags += CashierFlag.CASH_OVER
        if (pct != null && pct > DISCOUNT_PERCENT_LIMIT) flags += CashierFlag.HIGH_DISCOUNTS
        val all = i.sales + i.refunds + i.voids
        if (all >= MIN_TRANSACTIONS_FOR_RATE && (i.refunds + i.voids).toDouble() / all > REFUND_SHARE_LIMIT) flags += CashierFlag.MANY_REFUNDS
        if (i.noSaleOpens >= NO_SALE_LIMIT) flags += CashierFlag.MANY_NO_SALES
        return CashierPerformance(i, avg, pct, flags)
    }

    /** Cashiers with the most flags first, then by sales; quiet cashiers with nothing to report are not hidden. */
    fun build(inputs: List<CashierDayInput>): List<CashierPerformance> =
        inputs.map { assess(it) }.sortedWith(compareByDescending<CashierPerformance> { it.flags.size }.thenByDescending { it.input.salesTotal.cents }.thenBy { it.input.name.lowercase() })

    fun summarize(list: List<CashierPerformance>) = AccountabilitySummary(
        list.size,
        list.map { it.input.salesTotal }.sum(), list.map { it.input.discountTotal }.sum(),
        list.map { it.input.refundTotal + it.input.voidTotal }.sum(),
        list.map { it.input.cashVariance }.sum(),
        list.count { it.flags.isNotEmpty() }
    )
}

package com.minimart.pos.util

/** Sales taken in one payment method over a period, in cents, with what was later reversed (refunds, voids). */
data class MethodTotal(val method: String, val sold: Money, val reversed: Money) { val net: Money get() = sold - reversed }

data class CashFlowInput(
    val byMethod: List<MethodTotal>,
    /** Money customers paid in against their account. */
    val customerPayments: Money,
    val expensesByCategory: Map<String, Money>,
    val supplierPayments: Money,
    /** Customers' unpaid account balances and what the shop owes suppliers, right now. */
    val owedByCustomers: Money,
    val owedToSuppliers: Money
)

data class CashFlowReport(
    val moneyIn: Money, val salesIn: List<MethodTotal>, val onAccountSales: Money, val customerPayments: Money,
    val moneyOut: Money, val expenses: Money, val supplierPayments: Money,
    val expensesByCategory: List<Pair<String, Money>>,
    val net: Money,
    val owedByCustomers: Money, val owedToSuppliers: Money,
    /** What is coming in minus what is going out of money already promised: customers owe us, we owe suppliers. */
    val netPosition: Money
)

/**
 * Cash in, cash out and what is still owed, for a period. Sales on account (credit) are not money in until the
 * customer pays, so they are shown apart and only customer payments count as cash in.
 */
object CashFlow {
    const val CREDIT = "CREDIT"

    fun build(i: CashFlowInput): CashFlowReport {
        val paid = i.byMethod.filter { it.method != CREDIT }
        val salesIn = paid.map { it.net }.sum()
        val onAccount = i.byMethod.filter { it.method == CREDIT }.map { it.net }.sum()
        val moneyIn = salesIn + i.customerPayments
        val expenses = i.expensesByCategory.values.sum()
        val out = expenses + i.supplierPayments
        return CashFlowReport(
            moneyIn, paid.sortedByDescending { it.net.cents }, onAccount, i.customerPayments,
            out, expenses, i.supplierPayments,
            i.expensesByCategory.entries.sortedByDescending { it.value.cents }.map { it.key to it.value },
            moneyIn - out, i.owedByCustomers, i.owedToSuppliers, i.owedByCustomers - i.owedToSuppliers
        )
    }
}

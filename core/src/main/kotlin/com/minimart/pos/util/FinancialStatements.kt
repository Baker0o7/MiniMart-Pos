package com.minimart.pos.util

/** One named amount on a statement, in cents. */
data class StatementLine(val name: String, val cents: Long)

/** What the shop earned over a period, read off the ledger. Refunds are already reversing entries, so they are inside the figures. */
data class IncomeStatement(
    val revenue: Long, val discounts: Long, val cogs: Long, val stockLoss: Long,
    val expenses: List<StatementLine>
) {
    val netRevenue: Long get() = revenue - discounts
    val grossProfit: Long get() = netRevenue - cogs
    val totalExpenses: Long get() = expenses.sumOf { it.cents }
    val netProfit: Long get() = grossProfit - stockLoss - totalExpenses
}

/** What the shop owns and owes on one day. [difference] must be zero: assets = liabilities + equity (including profit kept). */
data class BalanceSheet(
    val assets: List<StatementLine>, val liabilities: List<StatementLine>, val equity: List<StatementLine>
) {
    val totalAssets: Long get() = assets.sumOf { it.cents }
    val totalLiabilities: Long get() = liabilities.sumOf { it.cents }
    val totalEquity: Long get() = equity.sumOf { it.cents }
    val difference: Long get() = totalAssets - totalLiabilities - totalEquity
    val balanced: Boolean get() = difference == 0L
}

/** Plain financial statements from trial-balance rows. Pure, so the figures are tested without a database. */
object FinancialStatements {
    private val RENAMED = setOf(Accounts.DISCOUNTS, Accounts.COGS, Accounts.STOCK_LOSS)

    /** [period] is the trial balance for the chosen dates. */
    fun income(period: List<AccountBalance>): IncomeStatement {
        fun bal(code: String) = period.firstOrNull { it.account.code == code }?.balance ?: 0L
        val expenses = period.filter { it.account.type == AccountType.EXPENSE && it.account.code !in RENAMED && it.balance != 0L }
            .map { StatementLine(it.account.name.removePrefix("Expense: "), it.balance) }
        return IncomeStatement(bal(Accounts.REVENUE), bal(Accounts.DISCOUNTS), bal(Accounts.COGS), bal(Accounts.STOCK_LOSS), expenses)
    }

    /** [allTime] is the trial balance from the first entry to the day being shown. Profit so far is part of equity. */
    fun balanceSheet(allTime: List<AccountBalance>): BalanceSheet {
        fun lines(type: AccountType) = allTime.filter { it.account.type == type && it.balance != 0L }.map { StatementLine(it.account.name, it.balance) }
        val profit = TrialBalance.profit(allTime)
        val equity = lines(AccountType.EQUITY) + if (profit != 0L) listOf(StatementLine("Profit kept in the business", profit)) else emptyList()
        return BalanceSheet(lines(AccountType.ASSET), lines(AccountType.LIABILITY), equity)
    }
}

package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class FinancialStatementsTest {
    private fun b(code: String, d: Long, c: Long) = AccountBalance(Accounts.find(code)!!, d, c)

    // Stock bought for 600 (owed to supplier), sold for 1,000 + 160 VAT in cash, cost 600, discount 50, rent 100 paid in cash.
    private val books = listOf(
        b(Accounts.CASH, 101_000L, 0), b(Accounts.INVENTORY, 600_00, 600_00), b(Accounts.PAYABLE, 0, 600_00),
        b(Accounts.VAT_PAYABLE, 0, 160_00), b(Accounts.REVENUE, 0, 1_050_00), b(Accounts.DISCOUNTS, 50_00, 0),
        b(Accounts.COGS, 600_00, 0), b(Accounts.expense("RENT"), 100_00, 0), b(Accounts.EQUITY_STOCK, 0, 0)
    )

    @Test fun incomeStatementAddsUp() {
        val i = FinancialStatements.income(books)
        assertEquals(1_050_00L, i.revenue); assertEquals(1_000_00L, i.netRevenue)
        assertEquals(400_00L, i.grossProfit)
        assertEquals(listOf("Rent"), i.expenses.map { it.name }); assertEquals(100_00L, i.totalExpenses)
        assertEquals(300_00L, i.netProfit)
    }

    @Test fun netProfitMatchesTheTrialBalanceProfit() = assertEquals(TrialBalance.profit(books), FinancialStatements.income(books).netProfit)

    @Test fun stockLossAndFeesReduceProfit() {
        val i = FinancialStatements.income(books + b(Accounts.STOCK_LOSS, 20_00, 0) + b(Accounts.MPESA_FEES, 5_00, 0))
        assertEquals(300_00L - 20_00 - 5_00, i.netProfit)
        assertTrue(i.expenses.any { it.name == "M-Pesa charges" })
    }

    @Test fun balanceSheetBalancesWhenTheLedgerBalances() {
        // cash 1,010 + inventory 0 = payable 600 + VAT 160 + profit 300... plus owner's stock: books above are balanced by construction
        val sheet = FinancialStatements.balanceSheet(listOf(
            b(Accounts.CASH, 1_000_00, 0), b(Accounts.PAYABLE, 0, 200_00), b(Accounts.EQUITY_STOCK, 0, 500_00),
            b(Accounts.REVENUE, 0, 400_00), b(Accounts.COGS, 100_00, 0)))
        assertEquals(1_000_00L, sheet.totalAssets); assertEquals(200_00L, sheet.totalLiabilities)
        assertEquals(800_00L, sheet.totalEquity)
        assertEquals("Profit kept in the business", sheet.equity.last().name); assertEquals(300_00L, sheet.equity.last().cents)
        assertTrue(sheet.balanced)
    }

    @Test fun anUnbalancedLedgerShowsADifference() {
        val sheet = FinancialStatements.balanceSheet(listOf(b(Accounts.CASH, 100_00, 0)))
        assertFalse(sheet.balanced); assertEquals(100_00L, sheet.difference)
    }

    @Test fun emptyBooksGiveZeroes() {
        val i = FinancialStatements.income(emptyList()); assertEquals(0L, i.netProfit)
        assertTrue(FinancialStatements.balanceSheet(emptyList()).balanced)
    }
}

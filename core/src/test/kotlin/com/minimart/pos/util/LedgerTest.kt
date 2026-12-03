package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class LedgerTest {
    private fun sale(total: Long = 11600, tax: Long = 1600, disc: Long = 0, cash: Long = 11600, method: String = "CASH", cost: Long = 6000) =
        SaleFacts(1, "R1", 1000, total, tax, disc, cash, method, cost)
    private fun amt(d: JournalDraft, acc: String) = d.lines.filter { it.account == acc }.sumOf { it.debit - it.credit }

    @Test fun cashSaleSeparatesRevenueVatAndCost() {
        val e = JournalBuilder.sale(sale())!!
        assertTrue(e.isBalanced)
        assertEquals(11600L, amt(e, Accounts.CASH)); assertEquals(-10000L, amt(e, Accounts.REVENUE)); assertEquals(-1600L, amt(e, Accounts.VAT_PAYABLE))
        assertEquals(6000L, amt(e, Accounts.COGS)); assertEquals(-6000L, amt(e, Accounts.INVENTORY))
    }

    @Test fun discountIsItsOwnLineAndRevenueIsAtListPrice() {
        val e = JournalBuilder.sale(sale(total = 10440, tax = 1440, disc = 1160, cash = 10440))!!
        assertTrue(e.isBalanced)
        assertEquals(1160L, amt(e, Accounts.DISCOUNTS)); assertEquals(-10160L, amt(e, Accounts.REVENUE))   // 10440 - 1440 + 1160
    }

    @Test fun splitPaymentGoesToCashAndTheOtherMethod() {
        val e = JournalBuilder.sale(sale(cash = 5000, method = "MIXED"))!!
        assertEquals(5000L, amt(e, Accounts.CASH)); assertEquals(6600L, amt(e, Accounts.RECEIVABLE))
        val m = JournalBuilder.sale(sale(cash = 0, method = "MPESA"))!!
        assertEquals(11600L, amt(m, Accounts.MPESA)); assertEquals(0L, amt(m, Accounts.CASH))
    }

    @Test fun creditSaleCreatesAReceivable() {
        assertEquals(11600L, amt(JournalBuilder.sale(sale(cash = 0, method = "CREDIT"))!!, Accounts.RECEIVABLE))
    }

    @Test fun reversalSwapsEverySideAndNetsToZero() {
        val e = JournalBuilder.sale(sale(disc = 0))!!
        val r = JournalBuilder.saleReversal(e, 2000, "REFUNDED")
        assertTrue(r.isBalanced); assertEquals(JournalBuilder.SALE_REVERSAL, r.sourceType); assertEquals(e.sourceId, r.sourceId)
        val net = TrialBalance.build(e.lines + r.lines)
        assertTrue(net.all { it.balance == 0L })
        assertEquals("Refunded: Sale R1", r.memo)
    }

    @Test fun emptyAndZeroEntriesAreNotCreated() {
        assertNull(JournalBuilder.sale(sale(total = 0, tax = 0, cash = 0, cost = 0)))
        assertNull(JournalBuilder.expense(1, 0, "RENT", "x", 0, true)); assertNull(JournalBuilder.supplierPayment(1, 0, "x", 0))
        assertNull(JournalBuilder.accountAdjustment(1, 0, "x", 0))
    }

    @Test fun everyBuilderBalances() {
        val all = listOfNotNull(
            JournalBuilder.expense(1, 0, "ELECTRICITY", "KPLC", 4500, false), JournalBuilder.stockIn(1, 0, "PO #1", 9000, true),
            JournalBuilder.stockIn(2, 0, "Imported", 3000, false), JournalBuilder.supplierPayment(1, 0, "x", 2000),
            JournalBuilder.customerPayment(1, 0, "x", 700), JournalBuilder.stockLoss(1, 0, "expired", 400),
            JournalBuilder.accountAdjustment(1, 0, "w", 300), JournalBuilder.accountAdjustment(2, 0, "w", -300))
        assertEquals(8L, all.size.toLong()); assertTrue(all.all { it.isBalanced })
    }

    @Test fun expenseCategoriesKeepSeparateAccounts() {
        assertNotEquals(Accounts.expense("RENT"), Accounts.expense("ELECTRICITY"))
        assertEquals(Accounts.expense("OTHER"), Accounts.expense("unknown-category"))
        assertEquals("Expense: Rent", Accounts.name(Accounts.expense("RENT")))
    }

    @Test fun trialBalanceBalancesAndProfitMatchesTheSale() {
        val e = JournalBuilder.sale(sale())!!
        val tb = TrialBalance.build(e.lines)
        assertTrue(TrialBalance.isBalanced(tb))
        assertEquals(4000L, TrialBalance.profit(tb))                 // 10000 revenue - 6000 cost
        val withLoss = TrialBalance.build(e.lines + JournalBuilder.stockLoss(2, 0, "x", 500)!!.lines)
        assertEquals(3500L, TrialBalance.profit(withLoss))
    }

    @Test fun profitFollowsDiscountsRefundsAndLosses() {
        val e = JournalBuilder.sale(sale(total = 10440, tax = 1440, disc = 1160, cash = 10440, cost = 6000))!!
        assertEquals(3000L, TrialBalance.profit(TrialBalance.build(e.lines)))    // 9000 net of VAT - 6000
        assertEquals(0L, TrialBalance.profit(TrialBalance.build(e.lines + JournalBuilder.saleReversal(e, 5, "VOIDED").lines)))
    }

    @Test fun lineCannotBeBothSides() {
        assertThrows(IllegalArgumentException::class.java) { PostingLine("1000", 5, 5) }
    }

    @Test fun checksUseATinyTolerance() {
        assertTrue(LedgerChecks.withinTolerance(LedgerChecks.inventory(10003, 10000)))
        assertFalse(LedgerChecks.withinTolerance(LedgerChecks.inventory(10100, 10000)))
        assertTrue(LedgerChecks.customers(500, 500).matches)
    }
}

class LedgerCsvTest {
    @Test fun trialBalanceCsvHasTotalsAndProfit() {
        val e = JournalBuilder.sale(SaleFacts(1, "R1", 0, 11600, 1600, 0, 11600, "CASH", 6000))!!
        val csv = LedgerCsv.trialBalance(TrialBalance.build(e.lines), "Shop", "Dec", "KES")
        assertTrue(csv, csv.contains("1000,Cash in drawer,asset,116.00,0.00,116.00"))
        assertTrue(csv.contains("Profit from the ledger,,,,,40.00"))
    }

    @Test fun journalCsvIsOneRowPerLine() {
        val e = JournalBuilder.expense(7, 0, "RENT", "Shop rent", 5000, true)!!
        val rows = LedgerCsv.journal(listOf(e), "Shop", "Dec", "KES", java.time.ZoneId.of("UTC")).trim().split("\r\n")
        val data = rows.filter { it.startsWith("1970-01-01") }
        assertEquals(2L, data.size.toLong())
        assertTrue(data.any { it.endsWith("Expense: Rent,50.00,") })
        assertTrue(data.any { it.endsWith("Cash in drawer,,50.00") })
    }
}

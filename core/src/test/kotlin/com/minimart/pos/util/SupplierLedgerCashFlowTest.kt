package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class SupplierLedgerTest {
    private val day = 86_400_000L
    private fun m(x: Double) = Money.fromDouble(x)
    private fun bill(id: Long, at: Long, value: Double, paid: Double) = SupplierBill(id, "PO-000$id", at, m(value), m(paid))

    @Test fun outstandingIsValueMinusPaidPerBillNeverNegative() {
        assertEquals(m(300.0), SupplierLedger.outstanding(listOf(bill(1, 0, 500.0, 200.0))))
        // an overpaid bill owes nothing and does not reduce another bill
        assertEquals(m(400.0), SupplierLedger.outstanding(listOf(bill(1, 0, 400.0, 0.0), bill(2, 0, 100.0, 150.0))))
    }
    @Test fun statementRunsABalanceAndShowsUndatedEarlierPayments() {
        val bills = listOf(bill(1, 1000, 500.0, 200.0), bill(2, 3000, 300.0, 0.0))
        val pays = listOf(SupplierPayment(1, 2000, m(50.0), "part"))
        val lines = SupplierLedger.statement(bills, pays)
        // bill 1 (500), earlier payments 150 undated, dated payment 50, bill 2 300
        assertEquals(listOf(LedgerKind.BILL, LedgerKind.PAYMENT, LedgerKind.PAYMENT, LedgerKind.BILL), lines.map { it.kind })
        assertEquals(m(500.0), lines[0].balance); assertEquals(m(350.0), lines[1].balance); assertEquals(m(300.0), lines[2].balance); assertEquals(m(600.0), lines[3].balance)
        assertTrue(lines[2].label.contains("part"))
    }
    @Test fun statementBalanceMatchesOutstandingWhenNothingIsOverpaid() {
        val bills = listOf(bill(1, 1000, 500.0, 200.0), bill(2, 3000, 300.0, 100.0))
        assertEquals(SupplierLedger.outstanding(bills), SupplierLedger.statement(bills, emptyList()).last().balance)
    }
    @Test fun ageingBucketsByBillAge() {
        val now = 200 * day
        val a = SupplierLedger.ageing(listOf(bill(1, now - 5 * day, 100.0, 0.0), bill(2, now - 45 * day, 200.0, 0.0), bill(3, now - 75 * day, 300.0, 0.0), bill(4, now - 120 * day, 400.0, 100.0), bill(5, now - 10 * day, 50.0, 50.0)), now)
        assertEquals(m(100.0), a.current); assertEquals(m(200.0), a.days31to60); assertEquals(m(300.0), a.days61to90); assertEquals(m(300.0), a.over90)
        assertEquals(m(900.0), a.total)
    }
    @Test fun csvIsFormulaSafe() {
        val csv = SupplierLedger.statementCsv("=cmd", listOf(LedgerLine(0, LedgerKind.BILL, "PO-0001", m(10.0), m(10.0))), "KES") { "d" }
        assertFalse(csv.lines().any { it.startsWith("=") })
        assertTrue(csv.contains("PO-0001"))
    }
}

class CashFlowTest {
    private fun m(x: Double) = Money.fromDouble(x)
    @Test fun creditSalesAreNotMoneyInUntilPaid() {
        val r = CashFlow.build(CashFlowInput(
            listOf(MethodTotal("CASH", m(1000.0), m(100.0)), MethodTotal("MPESA", m(500.0), Money.ZERO), MethodTotal("CREDIT", m(300.0), Money.ZERO)),
            customerPayments = m(120.0), expensesByCategory = mapOf("RENT" to m(400.0), "WATER" to m(50.0)),
            supplierPayments = m(200.0), owedByCustomers = m(180.0), owedToSuppliers = m(700.0)))
        assertEquals(m(1400.0), r.salesIn.map { it.net }.sum()); assertEquals(m(1520.0), r.moneyIn); assertEquals(m(300.0), r.onAccountSales)
        assertEquals(m(650.0), r.moneyOut); assertEquals(m(870.0), r.net)
        assertEquals("RENT", r.expensesByCategory.first().first)
        assertEquals(m(-520.0), r.netPosition)
    }
    @Test fun anEmptyPeriodIsAllZero() {
        val r = CashFlow.build(CashFlowInput(emptyList(), Money.ZERO, emptyMap(), Money.ZERO, Money.ZERO, Money.ZERO))
        assertEquals(Money.ZERO, r.net); assertEquals(Money.ZERO, r.moneyIn)
    }
    @Test fun refundsReduceMoneyIn() {
        val r = CashFlow.build(CashFlowInput(listOf(MethodTotal("CASH", m(100.0), m(100.0))), Money.ZERO, emptyMap(), Money.ZERO, Money.ZERO, Money.ZERO))
        assertEquals(Money.ZERO, r.moneyIn)
    }
}

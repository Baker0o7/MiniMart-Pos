package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class ApprovalThrottleTest {
    @Test fun lockedAfterThreeWrongPins() {
        var t = ApprovalThrottle()
        t = t.failed(1000); t = t.failed(1000)
        assertFalse(t.isLocked(1000))
        t = t.failed(1000)
        assertTrue(t.isLocked(1000)); assertEquals(30, t.secondsLeft(1000))
        assertFalse(t.isLocked(1000 + 30_000))
    }
    @Test fun eachFurtherRoundLocksLonger() {
        var t = ApprovalThrottle()
        repeat(3) { t = t.failed(0) }
        val first = t.lockedUntil
        repeat(3) { t = t.failed(0) }
        assertTrue(t.lockedUntil > first)
    }
    @Test fun lockIsCapped() {
        var t = ApprovalThrottle()
        repeat(300) { t = t.failed(0) }
        assertEquals(ApprovalThrottle.MAX_LOCK_MS, t.lockedUntil)
    }
}

class AccountabilityTest {
    private fun m(x: Double) = Money.fromDouble(x)
    private fun input(name: String = "Amina", sales: Int = 20, total: Double = 10_000.0, disc: Double = 0.0, refunds: Int = 0, voids: Int = 0, noSale: Int = 0, variance: Double = 0.0) =
        CashierDayInput(1, name, sales, m(total), m(disc), refunds, m(refunds * 100.0), voids, m(voids * 100.0), noSale, 1, m(variance))

    @Test fun aQuietCashierHasNoFlags() {
        val p = Accountability.assess(input())
        assertTrue(p.flags.isEmpty()); assertEquals(m(500.0), p.averageBasket)
    }
    @Test fun shortAndOverCashAreFlaggedOnlyBeyondTheTolerance() {
        assertTrue(CashierFlag.CASH_SHORT in Accountability.assess(input(variance = -50.0)).flags)
        assertTrue(Accountability.assess(input(variance = -49.99)).flags.isEmpty())
        assertTrue(CashierFlag.CASH_OVER in Accountability.assess(input(variance = 120.0)).flags)
    }
    @Test fun discountsAreMeasuredAgainstSalesBeforeDiscount() {
        val p = Accountability.assess(input(total = 9_000.0, disc = 1_100.0))   // 1100 of 10100 = 10.9%
        assertTrue(CashierFlag.HIGH_DISCOUNTS in p.flags)
        assertEquals(10.89, p.discountPercent!!, 0.01)
        assertFalse(CashierFlag.HIGH_DISCOUNTS in Accountability.assess(input(total = 9_500.0, disc = 500.0)).flags)
    }
    @Test fun refundRateNeedsEnoughTransactions() {
        assertTrue(CashierFlag.MANY_REFUNDS in Accountability.assess(input(sales = 20, refunds = 2, voids = 1)).flags)
        assertTrue(Accountability.assess(input(sales = 3, refunds = 1)).flags.isEmpty())
    }
    @Test fun noSaleOpensFlagAtTheLimit() {
        assertTrue(CashierFlag.MANY_NO_SALES in Accountability.assess(input(noSale = 3)).flags)
        assertTrue(Accountability.assess(input(noSale = 2)).flags.isEmpty())
    }
    @Test fun noSalesAtAllDoesNotDivideByZero() {
        val p = Accountability.assess(input(sales = 0, total = 0.0))
        assertEquals(Money.ZERO, p.averageBasket); assertNull(p.discountPercent)
    }
    @Test fun mostFlaggedComeFirstAndSummaryAdds() {
        val list = Accountability.build(listOf(input("Zed", total = 20_000.0), input("Amina", variance = -100.0, noSale = 4)))
        assertEquals("Amina", list.first().input.name)
        val s = Accountability.summarize(list)
        assertEquals(2, s.cashiers); assertEquals(1, s.flagged); assertEquals(m(30_000.0), s.sales); assertEquals(m(-100.0), s.cashVariance)
    }
}

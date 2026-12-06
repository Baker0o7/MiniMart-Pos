package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class StockLossRulesTest {
    private fun check(q: Double, avail: Double = 10.0, r: LossReason = LossReason.DAMAGED, note: String = "", weighed: Boolean = false) =
        StockLossRules.check(q, avail, r, note, weighed)

    @Test fun aNormalWriteOffIsAccepted() = assertNull(check(3.0))
    @Test fun quantityMustBePositiveAndFinite() {
        assertEquals(StockLossRules.Problem.BAD_QUANTITY, check(0.0))
        assertEquals(StockLossRules.Problem.BAD_QUANTITY, check(-1.0))
        assertEquals(StockLossRules.Problem.BAD_QUANTITY, check(Double.NaN))
    }
    @Test fun countedProductsTakeWholeUnitsOnly() {
        assertEquals(StockLossRules.Problem.NOT_WHOLE, check(1.5))
        assertNull(check(1.5, weighed = true))
    }
    @Test fun cannotWriteOffMoreThanIsInStock() {
        assertEquals(StockLossRules.Problem.MORE_THAN_STOCK, check(11.0))
        assertNull(check(10.0))
    }
    @Test fun theftNeedsANote() {
        assertEquals(StockLossRules.Problem.NOTE_NEEDED, check(1.0, r = LossReason.THEFT))
        assertEquals(StockLossRules.Problem.NOTE_NEEDED, check(1.0, r = LossReason.THEFT, note = " a "))
        assertNull(check(1.0, r = LossReason.THEFT, note = "Seen on camera"))
        assertEquals(StockLossRules.Problem.NOTE_NEEDED, check(1.0, r = LossReason.MISSING))
        assertNull(check(1.0, r = LossReason.MISSING, note = "Not found after shelf check"))
    }
    @Test fun reasonsMapToStockHistoryReasons() {
        assertEquals("LOSS_EXPIRED", LossReason.EXPIRED.movement)
        assertEquals(LossReason.WASTAGE, LossReason.from("WASTAGE"))
        assertNull(LossReason.from("nope"))
    }
    @Test fun summaryAddsUpByReasonAndProduct() {
        fun e(n: String, r: LossReason, c: Long, reviewed: Boolean = false) = LossEntry(n, r, 1.0, Money.fromCents(c), 0L, reviewed)
        val s = StockLossRules.summarize(listOf(e("Milk", LossReason.EXPIRED, 5000), e("Milk", LossReason.DAMAGED, 2000), e("Rice", LossReason.THEFT, 9000, true)))
        assertEquals(16000L, s.total.cents); assertEquals(3, s.count); assertEquals(2, s.unreviewed)
        assertEquals(5000L, s.byReason.getValue(LossReason.EXPIRED).cents)
        assertNull(s.byReason[LossReason.WASTAGE])
        assertEquals(listOf("Rice", "Milk"), s.top.map { it.first })
    }
    @Test fun shrinkageNeedsSales() {
        assertEquals(2.0, StockLossRules.shrinkagePercent(Money.fromCents(200), Money.fromCents(10000))!!, 1e-9)
        assertNull(StockLossRules.shrinkagePercent(Money.fromCents(200), Money.ZERO))
    }
}

class StockTakeRulesTest {
    private fun l(exp: Double, got: Double, cost: Double = 10.0) = CountLine("P", exp, got, cost)

    @Test fun differenceAndValueAtCost() {
        val s = l(10.0, 7.0, 25.0)
        assertEquals(-3.0, s.difference, 0.0); assertEquals(-7500L, s.value.cents); assertFalse(s.matches)
        assertTrue(l(5.0, 5.0).matches)
    }
    @Test fun anApprovedCountChangesStockByTheDifferenceOnly() {
        assertEquals(-3.0, StockTakeRules.adjustment(l(10.0, 7.0)), 0.0)
        assertEquals(4.0, StockTakeRules.adjustment(l(1.0, 5.0)), 0.0)
    }
    @Test fun countsMustBeSensible() {
        assertTrue(StockTakeRules.validCount(0.0, false)); assertTrue(StockTakeRules.validCount(12.0, false))
        assertFalse(StockTakeRules.validCount(1.5, false)); assertTrue(StockTakeRules.validCount(1.5, true))
        assertFalse(StockTakeRules.validCount(-1.0, false)); assertFalse(StockTakeRules.validCount(Double.NaN, true))
        assertFalse(StockTakeRules.validCount(1e9, true))
    }
    @Test fun summaryNetsShortagesAgainstOverages() {
        val s = StockTakeRules.summarize(listOf(l(10.0, 7.0), l(5.0, 5.0), l(2.0, 4.0)))
        assertEquals(3, s.lines); assertEquals(1, s.matched); assertEquals(1, s.short); assertEquals(1, s.over)
        assertEquals(-3000L, s.shortValue.cents); assertEquals(2000L, s.overValue.cents); assertEquals(-1000L, s.net.cents)
    }
    @Test fun bigValueOrHalfTheStockGetsFlagged() {
        assertEquals(CountFlag.LARGE_SHORTAGE, StockTakeRules.flag(l(100.0, 40.0, 100.0)))      // 6,000 at cost
        assertEquals(CountFlag.LARGE_SHORTAGE, StockTakeRules.flag(l(10.0, 4.0, 1.0)))          // 60% of the stock
        assertEquals(CountFlag.LARGE_OVERAGE, StockTakeRules.flag(l(10.0, 20.0, 1.0)))
        assertNull(StockTakeRules.flag(l(10.0, 9.0, 1.0)))
        assertNull(StockTakeRules.flag(l(2.0, 1.0, 1.0)))                                        // one of two is not a pattern
        assertNull(StockTakeRules.flag(l(5.0, 5.0)))
    }
    @Test fun worstShortagesComeFirst() {
        val w = StockTakeRules.worst(listOf(CountLine("a", 10.0, 9.0, 10.0), CountLine("b", 10.0, 5.0, 10.0), CountLine("c", 5.0, 6.0, 10.0)))
        assertEquals(listOf("b", "a"), w.map { it.productName })
    }
}

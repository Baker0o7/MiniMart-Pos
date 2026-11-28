package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class SupplierPricesTest {
    private fun p(sup: Long, name: String, cost: Double, qty: Double, at: Long, prod: Long = 1) = PricePoint(sup, name, prod, "Rice", cost, qty, at)

    @Test fun quotesRankSuppliersByLatestPrice() {
        val q = SupplierPrices.quotes(listOf(p(1, "A", 100.0, 10.0, 1), p(1, "A", 120.0, 10.0, 3), p(2, "B", 110.0, 5.0, 2)))
        assertEquals(listOf("B", "A"), q.map { it.supplierName })
        assertEquals(120.0, q.first { it.supplierId == 1L }.latest, 0.0)
        assertEquals(110.0, q.first { it.supplierId == 1L }.average, 1e-9)
        assertEquals(100.0, q.first { it.supplierId == 1L }.lowest, 0.0)
    }
    @Test fun averageIsWeightedByQuantity() {
        val q = SupplierPrices.quotes(listOf(p(1, "A", 100.0, 30.0, 1), p(1, "A", 200.0, 10.0, 2))).single()
        assertEquals(125.0, q.average, 1e-9)
    }
    @Test fun savingIsWhatTheLatestDeliveryCostOverTheCheapest() {
        val pts = listOf(p(1, "A", 120.0, 10.0, 5), p(2, "B", 100.0, 4.0, 4))
        assertEquals(20000L, SupplierPrices.possibleSaving(pts).cents)
        assertEquals(0L, SupplierPrices.possibleSaving(listOf(p(1, "A", 90.0, 10.0, 5), p(2, "B", 100.0, 4.0, 4))).cents)
        assertEquals(0L, SupplierPrices.possibleSaving(emptyList()).cents)
    }
    @Test fun priceRisesAndDropsAreFoundBetweenTheLastTwoDeliveries() {
        val pts = listOf(p(1, "A", 100.0, 1.0, 1), p(1, "A", 110.0, 1.0, 2), p(2, "B", 100.0, 1.0, 1), p(2, "B", 101.0, 1.0, 2), p(3, "C", 100.0, 1.0, 1), p(3, "C", 80.0, 1.0, 2))
        val c = SupplierPrices.changes(pts)
        assertEquals(listOf("C", "A"), c.map { it.supplierName })     // B moved 1%, below the 5% line
        assertEquals(-20.0, c[0].percent, 1e-9); assertFalse(c[0].rose); assertTrue(c[1].rose)
    }
    @Test fun oneDeliveryIsNotAChange() = assertTrue(SupplierPrices.changes(listOf(p(1, "A", 100.0, 1.0, 1))).isEmpty())
}

class StockReconciliationTest {
    private fun m(at: Long, d: Double, r: String, after: Double) = MoveLine(at, d, r, after)
    private fun input(cur: Double, sold: Double, vararg mv: MoveLine) = TrailInput(1, "Soda", false, 10.0, cur, mv.toList(), sold)

    @Test fun aCleanHistoryIsOk() {
        val r = StockReconciliation.reconcile(input(8.0, 4.0, m(1, 10.0, "OPENING", 10.0), m(2, -4.0, "SALE", 6.0), m(3, 2.0, "RECEIVE", 8.0)))
        assertEquals(ReconStatus.OK, r.status); assertEquals(0.0, r.unexplained, 0.0); assertEquals(0, r.gaps)
        assertEquals(-4.0, r.byReason.getValue("SALE"), 0.0)
    }
    @Test fun anUntaggedChangeIsUnexplainedAndValuedAtCost() {
        val r = StockReconciliation.reconcile(input(7.0, 0.0, m(1, 10.0, "OPENING", 10.0), m(2, -3.0, "OTHER", 7.0)))
        assertEquals(ReconStatus.UNEXPLAINED, r.status); assertEquals(-3.0, r.unexplained, 0.0); assertEquals(-3000L, r.unexplainedValue.cents)
    }
    @Test fun aGapInTheHistoryIsUnexplained() {
        // history says 10 then a sale of 1 that started from 7: three units vanished in between
        val r = StockReconciliation.reconcile(input(6.0, 1.0, m(1, 10.0, "OPENING", 10.0), m(2, -1.0, "SALE", 6.0)))
        assertEquals(1, r.gaps); assertEquals(-3.0, r.unexplained, 1e-9); assertEquals(ReconStatus.UNEXPLAINED, r.status)
    }
    @Test fun aChangeAfterTheLastLineIsCaught() {
        val r = StockReconciliation.reconcile(input(4.0, 0.0, m(1, 10.0, "OPENING", 10.0)))
        assertEquals(1, r.gaps); assertEquals(-6.0, r.unexplained, 1e-9)
    }
    @Test fun salesThatDidNotLowerStockAreASalesMismatch() {
        val r = StockReconciliation.reconcile(input(10.0, 5.0, m(1, 10.0, "OPENING", 10.0)))
        assertEquals(ReconStatus.SALES_MISMATCH, r.status); assertEquals(5.0, r.salesGap, 0.0)
    }
    @Test fun weighedProductsUseAFinerTolerance() {
        assertEquals(ReconStatus.OK, StockReconciliation.reconcile(TrailInput(1, "Rice", true, 5.0, 9.0, listOf(m(1, 10.0, "OPENING", 10.0), m(2, -1.0, "SALE", 9.0)), 1.0)).status)
        assertEquals(ReconStatus.UNEXPLAINED, StockReconciliation.reconcile(TrailInput(1, "Rice", true, 5.0, 9.0, listOf(m(1, 10.0, "OPENING", 10.0), m(2, -1.0, "OTHER", 9.0)), 0.0)).status)
    }
    @Test fun noHistoryAndNoSalesIsFine() = assertEquals(ReconStatus.OK, StockReconciliation.reconcile(input(5.0, 0.0)).status)

    @Test fun worstComeFirstAndSummaryCounts() {
        val ok = input(10.0, 0.0, m(1, 10.0, "OPENING", 10.0))
        val bad = TrailInput(2, "Bad", false, 10.0, 0.0, listOf(m(1, 10.0, "OPENING", 10.0), m(2, -10.0, "OTHER", 0.0)), 0.0)
        val all = StockReconciliation.reconcileAll(listOf(ok, bad))
        assertEquals("Bad", all.first().name)
        val s = StockReconciliation.summarize(all)
        assertEquals(2, s.products); assertEquals(1, s.ok); assertEquals(1, s.unexplained); assertEquals(100000L, s.unexplainedValue.cents)
    }
}

class StockIntelligenceTest {
    private val now = 200L * 24 * 60 * 60 * 1000
    private val day = 24L * 60 * 60 * 1000
    private fun f(stock: Double, sold30: Double = 0.0, sold90: Double = sold30, last: Long = 0L, added: Long = 0L, cost: Double = 10.0, expired: Double = 0.0, soon: Double = 0.0, low: Double = 5.0) =
        StockFacts(1, "Item", "General", stock, cost, cost * 2, sold30, sold90, last, added, low, 1, expired, soon)

    @Test fun aProductThatSellsAndHasCoverIsLowRisk() {
        val i = StockIntelligence.analyse(f(60.0, sold30 = 30.0, last = now - day), now)
        assertEquals(StockRisk.LOW, i.risk); assertEquals(60.0, i.daysCover!!, 1e-9); assertTrue(i.flags.isEmpty())
    }
    @Test fun outOfStockWithDemandIsHighRiskAndCountsLostSales() {
        val i = StockIntelligence.analyse(f(0.0, sold30 = 30.0, last = now - day), now)
        assertTrue(StockFlag.OUT_WITH_DEMAND in i.flags); assertEquals(StockRisk.HIGH, i.risk)
        assertEquals(2000L, i.dailySalesAtRisk.cents)    // 1 a day at price 20
        assertTrue(i.reorderQty > 0)
    }
    @Test fun noSaleForTwoMonthsIsDeadStock() {
        val i = StockIntelligence.analyse(f(10.0, last = now - 70 * day, added = now - 150 * day), now)
        assertTrue(StockFlag.DEAD in i.flags); assertEquals(10000L, i.stockValue.cents)
    }
    @Test fun aNewProductIsNotDeadYet() {
        assertFalse(StockFlag.DEAD in StockIntelligence.analyse(f(10.0, added = now - 5 * day), now).flags)
    }
    @Test fun neverSoldButOldIsDead() {
        assertTrue(StockFlag.DEAD in StockIntelligence.analyse(f(10.0, added = now - 100 * day), now).flags)
    }
    @Test fun slowAndOverstockAreToldApart() {
        assertTrue(StockFlag.SLOW in StockIntelligence.analyse(f(150.0, sold30 = 30.0, last = now - day), now).flags)       // 150 days
        assertTrue(StockFlag.OVERSTOCK in StockIntelligence.analyse(f(300.0, sold30 = 30.0, last = now - day), now).flags)  // 300 days
    }
    @Test fun expiredStockIsHighRiskAndExpiringIsMedium() {
        assertEquals(StockRisk.HIGH, StockIntelligence.analyse(f(10.0, sold30 = 30.0, last = now - day, expired = 2.0), now).risk)
        assertEquals(StockRisk.MEDIUM, StockIntelligence.analyse(f(60.0, sold30 = 30.0, last = now - day, soon = 2.0), now).risk)
    }
    @Test fun summaryAddsUpValuesAndTurnover() {
        val list = StockIntelligence.analyseAll(listOf(
            f(60.0, sold30 = 30.0, sold90 = 90.0, last = now - day),
            StockFacts(2, "Dead", "General", 10.0, 10.0, 20.0, 0.0, 0.0, now - 90 * day, now - 150 * day, 5.0, 1)
        ), now)
        val s = StockIntelligence.summarize(list)
        assertEquals(70000L, s.stockValue.cents); assertEquals(10000L, s.deadValue.cents); assertEquals(1, s.deadCount)
        assertNotNull(s.turnover); assertNotNull(s.daysOfInventory)
        assertEquals(listOf(2L), StockIntelligence.deadStock(list).map { it.facts.productId })
    }
    @Test fun noStockOrNoSalesGivesNoTurnover() {
        val s = StockIntelligence.summarize(StockIntelligence.analyseAll(listOf(f(0.0)), now))
        assertNull(s.turnover); assertNull(s.daysOfInventory)
    }
    @Test fun atRiskListsHighBeforeMedium() {
        val list = StockIntelligence.analyseAll(listOf(
            f(60.0, sold30 = 30.0, last = now - day, soon = 1.0),
            StockFacts(2, "Out", "General", 0.0, 10.0, 20.0, 30.0, 30.0, now - day, 0L, 5.0, 1)
        ), now)
        assertEquals(StockRisk.HIGH, StockIntelligence.atRisk(list).first().risk)
    }
}

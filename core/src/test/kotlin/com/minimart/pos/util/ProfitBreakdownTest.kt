package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ProfitBreakdownTest {
    private val z = ZoneId.of("Africa/Nairobi")
    private fun t(d: Int, h: Int) = ZonedDateTime.of(2026, 12, d, h, 0, 0, 0, z).toInstant().toEpochMilli()
    private fun m(c: Long) = Money.fromCents(c)
    private fun sale(at: Long, total: Long, cost: Long, disc: Long = 0, tax: Long = 0, cashier: Long = 1, rev: Long = 0) =
        ProfitSale(at, cashier, m(total), m(disc), m(tax), m(cost), rev)
    private val all = t(1, 0) to t(30, 0)

    @Test fun dayFlowsFromListPriceToGrossProfit() {
        val b = ProfitBreakdown.byDay(listOf(sale(t(2, 9), 9000, 5000, disc = 1000, tax = 1000)), emptyList(), all.first, all.second, z).single()
        assertEquals(m(10000), b.listPrice); assertEquals(m(1000), b.discounts)
        assertEquals(m(9000), b.takings); assertEquals(m(8000), b.revenue); assertEquals(m(3000), b.grossProfit)
        assertEquals(37.5, b.marginPercent!!, 0.001)
    }

    @Test fun returnIsTakenOffOnTheDayItHappensWithItsVatAndCost() {
        val sold = sale(t(2, 9), 11600, 6000, tax = 1600, rev = t(3, 10))
        val days = ProfitBreakdown.byDay(listOf(sold), emptyList(), all.first, all.second, z)
        val d2 = days.first { it.key == "2026-12-02" }; val d3 = days.first { it.key == "2026-12-03" }
        assertEquals(m(4000), d2.grossProfit)               // 10000 revenue - 6000 cost on the day of sale
        assertEquals(m(11600), d3.returns); assertEquals(1, d3.returnsCount)
        assertEquals(m(-4000), d3.grossProfit)              // reversed on day 3
        assertEquals(Money.ZERO, ProfitBreakdown.totals(days).grossProfit)
    }

    @Test fun oldReversalWithNoTimeCountsOnTheSaleDay() {
        val s = sale(t(2, 9), 1000, 400, rev = 0).copy(reversedAt = 0)
        assertEquals(1, ProfitBreakdown.byDay(listOf(s), emptyList(), all.first, all.second, z).single().sales)
    }

    @Test fun rowsOutsideTheRangeAreIgnoredButEarlierSalesStillReverseInRange() {
        val earlier = sale(t(1, 9), 5000, 2000, rev = t(5, 9))
        val b = ProfitBreakdown.byDay(listOf(earlier), emptyList(), t(4, 0), t(10, 0), z).single()
        assertEquals(0, b.sales); assertEquals(m(5000), b.returns)
    }

    @Test fun expensesLandOnTheirDayAndReduceNetProfit() {
        val days = ProfitBreakdown.byDay(listOf(sale(t(2, 9), 5000, 2000)), listOf(t(2, 15) to m(500), t(6, 8) to m(300)), all.first, all.second, z)
        assertEquals(m(2500), days.first { it.key == "2026-12-02" }.netProfit)
        assertEquals(m(-300), days.first { it.key == "2026-12-06" }.netProfit)
        assertEquals(listOf("2026-12-06", "2026-12-02"), days.map { it.key })
    }

    @Test fun midnightUsesTheShopsTimeZone() {
        val b = ProfitBreakdown.byDay(listOf(sale(t(2, 0) + 60_000, 100, 0)), emptyList(), all.first, all.second, z)
        assertEquals("2026-12-02", b.single().key)
    }

    @Test fun shiftsGroupBySameCashierAndTime() {
        val shifts = listOf(ShiftSpan(1, 1, "Amina", t(2, 8), t(2, 16)), ShiftSpan(2, 2, "Juma", t(2, 8), Long.MAX_VALUE))
        val sales = listOf(sale(t(2, 9), 1000, 400, cashier = 1), sale(t(2, 10), 2000, 900, cashier = 2),
            sale(t(2, 18), 500, 100, cashier = 1))
        val b = ProfitBreakdown.byShift(sales, shifts, all.first, all.second)
        assertEquals(setOf("1", "2", "none"), b.map { it.key }.toSet())
        assertEquals(m(600), b.first { it.key == "1" }.grossProfit); assertEquals(m(1100), b.first { it.key == "2" }.grossProfit)
        assertEquals(ProfitBreakdown.NO_SHIFT, b.first { it.key == "none" }.label)
        assertEquals("none", b.last().key)
    }

    @Test fun missingCostsAreFlaggedNotHidden() {
        val b = ProfitBreakdown.byDay(listOf(sale(t(2, 9), 1000, 0)), emptyList(), all.first, all.second, z).single()
        assertFalse(b.costKnown)
        assertTrue(ProfitBreakdown.csv(listOf(b), "Profit by day", "Shop", "Dec", "KES").contains("No cost recorded"))
    }

    @Test fun csvHasTotalsAndSignsAdjustmentsNegative() {
        val b = ProfitBreakdown.byDay(listOf(sale(t(2, 9), 9000, 5000, disc = 1000, tax = 1000)), emptyList(), all.first, all.second, z)
        val lines = ProfitBreakdown.csv(b, "Profit by day", "Shop", "Dec", "KES").trim().split("\r\n")
        assertTrue(lines.last(), lines.last().startsWith("Total,1,100.00,-10.00,0.00,90.00,-10.00,80.00,-50.00,30.00,"))
    }

    @Test fun stockLossesLowerNetProfitOnTheDayTheyHappen() {
        val days = ProfitBreakdown.byDay(listOf(sale(t(2, 9), 9000, 5000, tax = 1000)), listOf(t(2, 12) to m(1000)), all.first, all.second, z,
            losses = listOf(t(2, 15) to m(1500), t(4, 8) to m(700)))
        val d2 = days.first { it.key == "2026-12-02" }
        assertEquals(m(3000), d2.grossProfit)               // 8000 revenue - 5000 cost
        assertEquals(m(500), d2.netProfit)                  // 3000 - 1000 expenses - 1500 lost
        assertEquals(m(-700), days.first { it.key == "2026-12-04" }.netProfit)   // a loss alone still gets its own day
        assertEquals(m(-200), ProfitBreakdown.totals(days).netProfit)
        assertTrue(ProfitBreakdown.csv(days, "Profit by day", "Shop", "Dec", "KES").contains("Stock losses"))
    }
}

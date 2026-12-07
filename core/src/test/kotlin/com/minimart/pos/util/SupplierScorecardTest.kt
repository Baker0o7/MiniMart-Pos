package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class SupplierScorecardTest {
    private val day = 24L * 60 * 60 * 1000
    private fun o(sent: Long, got: Long, ordered: Double, received: Double, value: Long = 0) =
        SupplierOrderFact(sent, got, ordered, received, Money.fromCents(value))

    @Test fun noOrdersMeansNothingToSay() {
        val s = SupplierScorecard.score(emptyList())
        assertEquals(0, s.ordersSent); assertNull(s.avgLeadDays); assertNull(s.fillPercent)
    }
    @Test fun draftsAreNotCounted() = assertEquals(0, SupplierScorecard.score(listOf(o(0, 0, 10.0, 0.0))).ordersSent)

    @Test fun leadTimeIsAveragedOverReceivedOrders() {
        val s = SupplierScorecard.score(listOf(o(day, 3 * day, 10.0, 10.0), o(day, 5 * day, 10.0, 10.0), o(10 * day, 0, 10.0, 0.0)))
        assertEquals(3.0, s.avgLeadDays!!, 1e-9); assertEquals(3, s.ordersSent); assertEquals(2, s.ordersReceived)
    }
    @Test fun fillRateCapsOverDeliveryAndShowsShortages() {
        val s = SupplierScorecard.score(listOf(o(1, 2, 100.0, 80.0), o(1, 2, 50.0, 60.0)))
        assertEquals(130.0 / 150.0 * 100.0, s.fillPercent!!, 1e-9)
    }
    @Test fun spendAndPriceRisesCarryThrough() {
        val s = SupplierScorecard.score(listOf(o(1, 2, 1.0, 1.0, 500_00), o(1, 2, 1.0, 1.0, 250_00)), priceRises = 3)
        assertEquals(750_00L, s.spent.cents); assertEquals(3, s.priceRises)
    }
}

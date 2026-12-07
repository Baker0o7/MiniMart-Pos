package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class PriceHintsTest {
    private fun p(sup: Long, name: String, cost: Double, at: Long, product: Long = 1) = PricePoint(sup, name, product, "Sugar", cost, 10.0, at)
    private val pts = listOf(p(1, "Alpha", 100.0, 1), p(2, "Beta", 90.0, 2), p(1, "Alpha", 110.0, 3), p(2, "Beta", 95.0, 4))

    @Test fun noHistoryNoHint() = assertTrue(PriceHints.forLine(emptyList(), 1, 1, 100.0).isEmpty)
    @Test fun otherProductsAreIgnored() = assertTrue(PriceHints.forLine(pts, 99, 1, 100.0).isEmpty)

    @Test fun showsLastPriceAndACheaperSupplier() {
        val h = PriceHints.forLine(pts, 1, 1, 110.0)
        assertEquals(110.0, h.lastFromThisSupplier!!, 1e-9)
        assertEquals("Beta", h.cheaperSupplier); assertEquals(95.0, h.cheaperPrice!!, 1e-9)
        assertNull(h.abovePercent)
    }

    @Test fun noCheaperHintWhenThisSupplierIsTheCheapest() {
        val h = PriceHints.forLine(pts, 1, 2, 95.0)
        assertNull(h.cheaperSupplier); assertEquals(95.0, h.lastFromThisSupplier!!, 1e-9)
    }

    @Test fun warnsWhenTypedCostIsAboveLastPrice() {
        val h = PriceHints.forLine(pts, 1, 1, 121.0)
        assertEquals(10.0, h.abovePercent!!, 1e-9)
    }

    @Test fun newSupplierComparesTheTypedCostToOthers() {
        val h = PriceHints.forLine(pts, 1, 3, 120.0)
        assertNull(h.lastFromThisSupplier); assertEquals("Beta", h.cheaperSupplier)
    }
}

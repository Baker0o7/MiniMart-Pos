package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class StockLimitsTest {
    @Test fun noMaximumIsAlwaysValid() { assertTrue(StockLimits.valid(5, 0)); assertTrue(StockLimits.valid(0, 0)) }
    @Test fun maximumMustBeAboveMinimum() {
        assertTrue(StockLimits.valid(5, 6)); assertFalse(StockLimits.valid(5, 5)); assertFalse(StockLimits.valid(5, 3)); assertFalse(StockLimits.valid(-1, 0))
    }
    @Test fun overBy() {
        assertEquals(0.0, StockLimits.overBy(50.0, 0), 1e-9)
        assertEquals(0.0, StockLimits.overBy(10.0, 10), 1e-9)
        assertEquals(4.0, StockLimits.overBy(14.0, 10), 1e-9)
        assertEquals(1.5, StockLimits.overBy(11.5, 10), 1e-9)
    }
    @Test fun orderIsCappedToWhatFits() {
        assertEquals(24.0, StockLimits.cappedOrder(24.0, 0.0, 0), 1e-9)
        assertEquals(24.0, StockLimits.cappedOrder(24.0, 10.0, 100), 1e-9)
        assertEquals(15.0, StockLimits.cappedOrder(24.0, 5.0, 20), 1e-9)
        assertEquals(0.0, StockLimits.cappedOrder(24.0, 30.0, 20), 1e-9)
    }
}

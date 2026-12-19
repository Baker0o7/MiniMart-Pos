package com.minimart.pos.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarginWatchTest {
    private fun f(name: String, price: Long, cost: Long, sold: Boolean = true) = MarginFact(name, price, cost, sold)

    @Test fun lossesComeFirstThenThinestMargins() {
        val out = MarginWatch.detect(listOf(f("Sugar", 10_000, 9_500), f("Milk", 5_000, 5_500), f("Bread", 6_000, 5_000), f("Rice", 20_000, 19_000)))
        assertEquals(listOf("Selling at a loss: Milk", "Thin margin: Sugar", "Thin margin: Rice"), out.map { it.title })
    }

    @Test fun healthyUnsoldAndCostlessProductsAreIgnored() {
        val out = MarginWatch.detect(listOf(f("Soda", 10_000, 6_000), f("Old stock", 100, 500, sold = false), f("No cost", 100, 0)))
        assertTrue(out.isEmpty())
    }

    @Test fun marginMath() {
        assertEquals(5.0, MarginWatch.marginPercent(f("a", 10_000, 9_500)), 0.0001)
        assertEquals(0.0, MarginWatch.marginPercent(f("a", 0, 100)), 0.0)
    }

    @Test fun listIsCapped() {
        assertEquals(3, MarginWatch.detect((1..10).map { f("P$it", 100, 200) }, maxAlerts = 3).size)
    }
}

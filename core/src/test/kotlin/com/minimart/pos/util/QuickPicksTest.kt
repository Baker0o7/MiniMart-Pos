package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class QuickPicksTest {
    @Test fun keepsBestSellerOrderAndDropsUnsellable() =
        assertEquals(listOf(3L, 1L), QuickPicks.select(listOf(3, 2, 1), setOf(1, 3)))
    @Test fun dropsRepeatsAndHonoursTheLimit() =
        assertEquals(listOf(1L, 2L), QuickPicks.select(listOf(1, 1, 2, 3), setOf(1, 2, 3), limit = 2))
    @Test fun emptyWhenNothingSellsOrNothingIsSellable() {
        assertTrue(QuickPicks.select(emptyList(), setOf(1)).isEmpty())
        assertTrue(QuickPicks.select(listOf(1, 2), emptySet()).isEmpty())
        assertTrue(QuickPicks.select(listOf(1), setOf(1), limit = -3).isEmpty())
    }
}

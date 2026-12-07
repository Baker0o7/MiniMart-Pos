package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class QuickPicksTest {
    @Test fun pinnedComeFirstThenBestSellers() =
        assertEquals(listOf(9L, 3L, 1L), QuickPicks.select(listOf(9), listOf(3, 2, 1), setOf(1, 3, 9)))
    @Test fun dropsUnsellableAndRepeats() =
        assertEquals(listOf(1L, 2L), QuickPicks.select(listOf(1, 5), listOf(1, 2, 3), setOf(1, 2, 3)).take(2))
    @Test fun pinnedButSoldOutIsLeftOut() = assertEquals(listOf(2L), QuickPicks.select(listOf(1), listOf(2), setOf(2)))
    @Test fun honoursTheLimit() = assertEquals(listOf(1L, 2L), QuickPicks.select(listOf(1, 2), listOf(3), setOf(1, 2, 3), limit = 2))
    @Test fun emptyAndNegativeLimit() {
        assertTrue(QuickPicks.select(emptyList(), emptyList(), setOf(1)).isEmpty())
        assertTrue(QuickPicks.select(listOf(1), emptyList(), setOf(1), limit = -3).isEmpty())
    }
}

class HomeTilesTest {
    @Test fun ownersAndManagersSeeEverything() { assertTrue(HomeTiles.visible(false, true, "reports")); assertTrue(HomeTiles.visible(false, false, "reports")) }
    @Test fun simpleCashierSeesOnlyTheTillTiles() {
        assertTrue(HomeTiles.visible(true, true, "history")); assertTrue(HomeTiles.visible(true, true, "mpesa"))
        assertFalse(HomeTiles.visible(true, true, "creditoverview")); assertFalse(HomeTiles.visible(true, true, "customerview"))
    }
    @Test fun cashierWithSimpleOffSeesTheirNormalTiles() = assertTrue(HomeTiles.visible(true, false, "creditoverview"))
}

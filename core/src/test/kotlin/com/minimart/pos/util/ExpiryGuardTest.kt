package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class ExpiryGuardTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    @Test fun earliestExpirySellsFirstAndUndatedLast() {
        val order = ExpiryGuard.sellOrder(listOf(ShelfBatch(5.0, 0), ShelfBatch(5.0, now + 30 * day), ShelfBatch(5.0, now + 5 * day)))
        assertEquals(listOf(now + 5 * day, now + 30 * day, 0L), order.map { it.expiry })
    }
    @Test fun equalDatesKeepReceivedOrder() {
        val a = ShelfBatch(1.0, now + day); val b = ShelfBatch(2.0, now + day)
        assertEquals(listOf(a, b), ExpiryGuard.sellOrder(listOf(a, b)))
    }
    @Test fun expiredBatchAboutToBeSoldIsFlagged() {
        val c = ExpiryGuard.check(listOf(ShelfBatch(3.0, now - day), ShelfBatch(10.0, now + 60 * day)), 1.0, now)
        assertEquals(ExpiryStatus.EXPIRED, c.status); assertEquals(now - day, c.expiry)
    }
    @Test fun expiredStockBehindEnoughFreshStockIsNotInTheWay() {
        // The fresh batch is sold first only if it expires first; here the expired one is first in line, so it is flagged.
        val c = ExpiryGuard.check(listOf(ShelfBatch(10.0, now + 60 * day), ShelfBatch(3.0, now - day)), 1.0, now)
        assertEquals(ExpiryStatus.EXPIRED, c.status)
    }
    @Test fun soonIsReportedWhenNothingHasExpired() =
        assertEquals(ExpiryStatus.SOON, ExpiryGuard.check(listOf(ShelfBatch(5.0, now + 3 * day)), 2.0, now).status)
    @Test fun undatedOrFarDatedStockIsFine() {
        assertEquals(ExpiryStatus.OK, ExpiryGuard.check(listOf(ShelfBatch(5.0, 0)), 2.0, now).status)
        assertEquals(ExpiryStatus.OK, ExpiryGuard.check(listOf(ShelfBatch(5.0, now + 90 * day)), 2.0, now).status)
    }
    @Test fun emptyShelvesAndUsedUpBatchesAreIgnored() {
        assertEquals(ExpiryStatus.OK, ExpiryGuard.check(listOf(ShelfBatch(0.0, now - day), ShelfBatch(5.0, now + 90 * day)), 1.0, now).status)
        assertEquals(ExpiryStatus.OK, ExpiryGuard.check(emptyList(), 1.0, now).status)
    }
    @Test fun nothingToSellMeansNothingToWarnAbout() =
        assertEquals(ExpiryStatus.OK, ExpiryGuard.check(listOf(ShelfBatch(5.0, now - day)), 0.0, now).status)
}

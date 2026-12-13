package com.minimart.pos.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LossWatchTest {
    private val day = 86_400_000L
    private val now = 100 * day
    private fun e(name: String, cents: Long, daysAgo: Long, reason: LossReason = LossReason.DAMAGED, reviewed: Boolean = true) =
        LossEntry(name, reason, 1.0, Money.fromCents(cents), now - daysAgo * day, reviewed)

    @Test fun `quiet shop has no alerts`() = assertTrue(LossWatch.detect(listOf(e("Milk", 5_000, 2)), now).isEmpty())

    @Test fun `one write-off far above the usual is flagged`() {
        val base = (10..28L step 3).map { e("Bread", 4_000, it) }
        val a = LossWatch.detect(base + e("Freezer stock", 90_000, 1), now)
        assertTrue(a.any { it.title == "Large write-off: Freezer stock" })
    }

    @Test fun `a normal week is not flagged even when the shop writes off often`() {
        val base = (10..30L step 2).map { e("Bread", 10_000, it) }
        assertTrue(LossWatch.detect(base + e("Bread", 12_000, 1), now).isEmpty())
    }

    @Test fun `a product losing three times its usual week is flagged`() {
        val base = listOf(e("Sugar", 8_000, 10), e("Sugar", 8_000, 17), e("Sugar", 8_000, 24), e("Sugar", 8_000, 31)) // 8,000 a week
        val a = LossWatch.detect(base + e("Sugar", 15_000, 1) + e("Sugar", 15_000, 3), now)
        assertTrue(a.any { it.title == "Unusual losses: Sugar" })
    }

    @Test fun `small amounts never alert however much they grow`() = assertTrue(LossWatch.detect(listOf(e("Gum", 1_500, 1), e("Gum", 1_500, 2)), now).isEmpty())

    @Test fun `unreviewed theft is surfaced`() {
        val a = LossWatch.detect(listOf(e("Airtime", 1_000, 1, LossReason.THEFT, reviewed = false)), now)
        assertEquals(listOf("Not yet followed up"), a.map { it.title })
    }

    @Test fun `old entries do not count as recent`() = assertTrue(LossWatch.detect(listOf(e("TV", 900_000, 20)), now).isEmpty())
}

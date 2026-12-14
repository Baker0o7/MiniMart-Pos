package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CashForecastTest {
    private val today = LocalDate.of(2026, 12, 16) // a Wednesday

    private fun history(days: Int, perDay: (LocalDate) -> Long): Map<String, Long> =
        (1..days).map { today.minusDays(it.toLong()) }.associate { it.toString() to perDay(it) }

    @Test fun `a steady shop is forecast at its steady figure`() {
        val t = history(56) { 10_000 }; val e = history(56) { 3_000 }
        val f = CashForecasts.project(t, e, today.minusDays(100), today)!!
        assertEquals(140_000L, f.expectedTakingsCents)
        assertEquals(42_000L, f.expectedExpensesCents)
        assertEquals(98_000L, f.expectedNetCents)
        assertEquals(f.expectedNetCents, f.lowNetCents)
        assertEquals(2, f.weeks.size)
        assertEquals(49_000L, f.weeks[0].netCents)
    }

    @Test fun `weekdays are forecast separately`() {
        val t = history(56) { if (it.dayOfWeek == java.time.DayOfWeek.SATURDAY) 30_000 else 10_000 }
        val f = CashForecasts.project(t, emptyMap(), today.minusDays(100), today)!!
        // 14 days ahead hold exactly two Saturdays.
        assertEquals(2 * 30_000L + 12 * 10_000L, f.expectedTakingsCents)
    }

    @Test fun `a closed day counts as zero and widens the range`() {
        val t = history(56) { if (it.dayOfWeek == java.time.DayOfWeek.SUNDAY && it.dayOfMonth % 2 == 0) 0 else 10_000 }
        val f = CashForecasts.project(t, emptyMap(), today.minusDays(100), today)!!
        assertTrue(f.lowNetCents < f.expectedNetCents)
        assertTrue(f.highNetCents > f.expectedNetCents)
    }

    @Test fun `a new shop with too little history gets no forecast`() {
        assertNull(CashForecasts.project(history(5) { 10_000 }, emptyMap(), today.minusDays(5), today))
        assertNull(CashForecasts.project(emptyMap(), emptyMap(), null, today))
    }

    @Test fun `history starts when the shop did`() {
        val f = CashForecasts.project(history(20) { 10_000 }, emptyMap(), today.minusDays(20), today)!!
        assertEquals(20, f.basedOnDays)
        assertEquals(140_000L, f.expectedTakingsCents)
    }
}

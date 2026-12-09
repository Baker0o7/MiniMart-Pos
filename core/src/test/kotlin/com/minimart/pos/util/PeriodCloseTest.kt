package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class PeriodCloseTest {
    private val z = ZoneId.of("Africa/Nairobi")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = ZonedDateTime.of(y, m, d, h, 0, 0, 0, z).toInstant().toEpochMilli()

    @Test fun monthKeyFollowsTheShopsClockNotUtc() {
        // 00:30 on 1 Dec in Nairobi is still 30 Nov in UTC.
        assertEquals("2026-12", PeriodClose.monthKey(ZonedDateTime.of(2026, 12, 1, 0, 30, 0, 0, z).toInstant().toEpochMilli(), z))
    }
    @Test fun endOfMonthIsTheStartOfTheNext() = assertEquals(at(2026, 12, 1, 0), PeriodClose.endOf("2026-11", z))
    @Test fun nothingClosedMeansEverythingIsOpen() = assertEquals(0L, PeriodClose.openFrom(emptyList(), z))
    @Test fun openFromIsTheEndOfTheLatestClosedMonth() = assertEquals(at(2026, 11, 1, 0), PeriodClose.openFrom(listOf("2026-09", "2026-10"), z))
    @Test fun lateRecordsAreBookedOnTheFirstOpenDay() {
        val open = PeriodClose.openFrom(listOf("2026-10"), z)
        assertEquals(open, PeriodClose.bookedAt(at(2026, 10, 20), open))
        assertEquals(at(2026, 11, 5), PeriodClose.bookedAt(at(2026, 11, 5), open))
    }
    @Test fun lateMemoKeepsTheRealDate() = assertTrue(PeriodClose.lateMemo("Expense: Rent", at(2026, 10, 20), z).contains("2026-10-20"))

    @Test fun firstCloseIsTheMonthOfTheFirstEntryOnceItHasEnded() {
        assertEquals("2026-09", PeriodClose.nextToClose(emptyList(), at(2026, 9, 14), at(2026, 10, 2), z))
        assertNull(PeriodClose.nextToClose(emptyList(), at(2026, 9, 14), at(2026, 9, 30), z))   // still running
    }
    @Test fun monthsCloseInOrder() {
        assertEquals("2026-11", PeriodClose.nextToClose(listOf("2026-09", "2026-10"), at(2026, 9, 1), at(2026, 12, 3), z))
        assertNull(PeriodClose.nextToClose(listOf("2026-09", "2026-10", "2026-11"), at(2026, 9, 1), at(2026, 12, 3), z))
    }
    @Test fun noEntriesMeansNothingToClose() = assertNull(PeriodClose.nextToClose(emptyList(), 0L, at(2026, 12, 3), z))
    @Test fun yearEndRollsOver() = assertEquals("2027-01", PeriodClose.nextToClose(listOf("2026-12"), at(2026, 1, 1), at(2027, 2, 3), z))
}

package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class BranchSummaryTest {
    private val today = LocalDate.of(2026, 12, 15)
    private fun day(d: String, takings: Long = 10_000, gross: Long = 2_000, known: Boolean = true, exp: Long = 500) =
        BranchDayFigures(d, 5, takings, gross, known, exp, 100)

    @Test fun `a file survives a round trip`() {
        val text = BranchFile.encode("abc-12345678", "Nairobi shop", "KES", listOf(day("2026-12-14"), day("2026-12-13", known = false)))
        val r = BranchFile.decode(text, today) as BranchFile.Decoded.Ok
        assertEquals("abc-12345678", r.branchId)
        assertEquals("Nairobi shop", r.name)
        assertEquals(listOf("2026-12-13", "2026-12-14"), r.days.map { it.day })
        assertFalse(r.days[0].costKnown)
        assertEquals(10_000L, r.days[1].takingsCents)
    }

    @Test fun `a changed or cut off file is refused`() {
        val text = BranchFile.encode("abc-12345678", "Shop", "KES", listOf(day("2026-12-14")))
        assertTrue(BranchFile.decode(text.replace("10000", "90000"), today) is BranchFile.Decoded.Rejected)
        assertTrue(BranchFile.decode(text.substringBeforeLast("check="), today) is BranchFile.Decoded.Rejected)
        assertTrue(BranchFile.decode("hello", today) is BranchFile.Decoded.Rejected)
    }

    @Test fun `a day in the future and a repeated day are refused`() {
        val future = BranchFile.encode("abc-12345678", "Shop", "KES", listOf(day("2027-01-20")))
        assertTrue(BranchFile.decode(future, today) is BranchFile.Decoded.Rejected)
        val twice = BranchFile.encode("abc-12345678", "Shop", "KES", listOf(day("2026-12-14"), day("2026-12-14")))
        assertTrue(BranchFile.decode(twice, today) is BranchFile.Decoded.Rejected)
    }

    @Test fun `a bad branch code or huge amount is refused`() {
        assertTrue(BranchFile.decode(BranchFile.encode("../etc", "Shop", "KES", listOf(day("2026-12-14"))), today) is BranchFile.Decoded.Rejected)
        assertTrue(BranchFile.decode(BranchFile.encode("abc-12345678", "Shop", "KES", listOf(day("2026-12-14", takings = 9_999_999_999_999))), today) is BranchFile.Decoded.Rejected)
    }

    @Test fun `names lose control characters and are capped`() {
        assertEquals("Mombasa", BranchFile.cleanName("Mom\nbasa\u0007 "))
        assertEquals(40, BranchFile.cleanName("x".repeat(100)).length)
    }

    @Test fun `totals add up per branch inside the period`() {
        val rows = listOf(
            BranchRow("a", "A", day("2026-12-10", takings = 1_000, gross = 300, exp = 100)),
            BranchRow("a", "A", day("2026-12-11", takings = 2_000, gross = 600, known = false, exp = 200)),
            BranchRow("a", "A", day("2026-11-01", takings = 9_999)),
            BranchRow("b", "B", day("2026-12-11", takings = 5_000, gross = 1_000, exp = 400)))
        val t = BranchReport.totals(rows, "2026-12-01", "2026-12-31")
        assertEquals(listOf("b", "a"), t.map { it.branchId })
        val a = t.first { it.branchId == "a" }
        assertEquals(3_000L, a.takingsCents); assertEquals(900L, a.grossProfitCents); assertEquals(300L, a.expensesCents)
        assertEquals(600L, a.netProfitCents); assertFalse(a.costKnown); assertEquals("2026-12-11", a.lastDay)
        val all = BranchReport.overall(t)!!
        assertEquals(8_000L, all.takingsCents); assertEquals(1_900L, all.grossProfitCents); assertEquals(700L, all.expensesCents)
    }

    @Test fun `days behind counts from the last report`() {
        assertEquals(3, BranchReport.daysBehind("2026-12-12", today))
        assertNull(BranchReport.daysBehind(null, today))
        assertEquals(0, BranchReport.daysBehind("2026-12-20", today))
    }
}

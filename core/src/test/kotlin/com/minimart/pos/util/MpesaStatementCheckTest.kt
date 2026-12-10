package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MpesaStatementCheckTest {
    private val z = ZoneId.of("Africa/Nairobi")
    private fun at(d: Int, h: Int = 10) = ZonedDateTime.of(2026, 11, d, h, 0, 0, 0, z).toInstant().toEpochMilli()
    private val csv = """
M-PESA Statement,,,
Customer Name,Shop,,
Receipt No.,Completion Time,Details,Transaction Status,Paid In,Withdrawn,Balance
SK11AAAA11,2026-11-03 09:15:00,Funds received from 2547XXXX123 - JANE,Completed,"1,250.00",,5000
SK22BBBB22,2026-11-03 11:00:00,Pay Bill to supplier,Completed,,800.00,4200
SK33CCCC33,2026-11-04 12:30:10,Funds received from 2547XXXX999 - OTIENO,Completed,300.50,,4500.50
SK44DDDD44,2026-11-04 13:00:00,Funds received,Failed,100.00,,4500.50
bad,2026-11-05 10:00:00,Funds received,Completed,50.00,,0
""".trim()

    @Test fun readsOnlyCompletedMoneyIn() {
        val p = StatementCheckFixtures.parse(csv)
        assertEquals(listOf("SK11AAAA11", "SK33CCCC33"), p.rows.map { it.code })
        assertEquals(125_000L, p.rows[0].paidInCents); assertEquals(30_050L, p.rows[1].paidInCents)
        assertEquals(2, p.skipped)                        // the failed one and the malformed code
        assertNull(p.error)
    }
    @Test fun datesAreReadInTheShopsClock() = assertEquals(at(3, 9) + 15 * 60_000, StatementCheckFixtures.parse(csv).rows[0].at)
    @Test fun otherDateFormatsWork() {
        val p = MpesaStatementCheck.parse("Receipt No.,Completion Time,Details,Paid In\nSK55EEEE55,05/11/2026 08:00:00,x,10.00", z)
        assertEquals(at(5, 8), p.rows.single().at)
    }
    @Test fun aFileThatIsNotAStatementGivesAClearError() {
        assertNotNull(StatementCheckFixtures.parse("name,price\nSugar,10").error)
        assertNotNull(StatementCheckFixtures.parse("").error)
    }
    @Test fun quotedCommasStayInOneCell() = assertEquals(listOf("a", "b, c", "d\"e"), MpesaStatementCheck.splitCsv("a,\"b, c\",\"d\"\"e\""))
    @Test fun excelBomIsIgnored() = assertEquals(2, StatementCheckFixtures.parse("﻿" + csv).rows.size)

    @Test fun everythingMatchingIsClean() {
        val rows = StatementCheckFixtures.parse(csv).rows
        val c = MpesaStatementCheck.compare(rows, listOf(RecordedPayment("sk11aaaa11", 125_000, at(3), true), RecordedPayment("SK33CCCC33", 30_050, at(4), false)), z)
        assertTrue(c.clean); assertEquals(2, c.matched); assertEquals(155_050L, c.matchedCents)
    }
    @Test fun moneyOnTheStatementButNotInTheAppIsListed() {
        val rows = StatementCheckFixtures.parse(csv).rows
        val c = MpesaStatementCheck.compare(rows, listOf(RecordedPayment("SK11AAAA11", 125_000, at(3), true)), z)
        assertEquals(listOf("SK33CCCC33"), c.missingFromApp.map { it.code }); assertFalse(c.clean)
    }
    @Test fun aRecordedPaymentSafaricomNeverReportedIsFlagged() {
        val rows = StatementCheckFixtures.parse(csv).rows
        val fake = RecordedPayment("FAKE00000X", 99_900, at(3, 15), false)
        val c = MpesaStatementCheck.compare(rows, listOf(RecordedPayment("SK11AAAA11", 125_000, at(3), true), RecordedPayment("SK33CCCC33", 30_050, at(4), true), fake), z)
        assertEquals(listOf(fake), c.notOnStatement)
    }
    @Test fun paymentsOutsideTheStatementDatesAreNotFlagged() {
        val rows = StatementCheckFixtures.parse(csv).rows
        val older = RecordedPayment("OLD0000001", 1_000, at(1), true)
        val c = MpesaStatementCheck.compare(rows, listOf(older, RecordedPayment("SK11AAAA11", 125_000, at(3), true), RecordedPayment("SK33CCCC33", 30_050, at(4), true)), z)
        assertTrue(c.notOnStatement.isEmpty())
    }
    @Test fun aDifferentAmountIsReported() {
        val rows = StatementCheckFixtures.parse(csv).rows
        val c = MpesaStatementCheck.compare(rows, listOf(RecordedPayment("SK11AAAA11", 120_000, at(3), false), RecordedPayment("SK33CCCC33", 30_050, at(4), true)), z)
        assertEquals(1, c.amountDiffers.size); assertEquals(120_000L, c.amountDiffers[0].second.cents)
    }
    @Test fun withoutDatesNothingIsFlaggedAsMissingFromTheStatement() {
        val rows = listOf(StatementRow("SK11AAAA11", 0, "", 100))
        val c = MpesaStatementCheck.compare(rows, listOf(RecordedPayment("OTHER00001", 5, at(3), false)), z)
        assertFalse(c.coverageKnown); assertTrue(c.notOnStatement.isEmpty())
    }
}

private object StatementCheckFixtures {
    fun parse(text: String) = MpesaStatementCheck.parse(text, ZoneId.of("Africa/Nairobi"))

    @Test fun `only exact matches that are still an sms are offered for confirmation`() {
        val rows = listOf(StatementRow("AAA11111", 0, "x", 1000), StatementRow("BBB22222", 0, "x", 500), StatementRow("CCC33333", 0, "x", 700))
        val rec = listOf(RecordedPayment("AAA11111", 1000, 0, false), RecordedPayment("BBB22222", 500, 0, true), RecordedPayment("CCC33333", 999, 0, false))
        assertEquals(listOf("AAA11111"), MpesaStatementCheck.compare(rows, rec).toConfirm)
    }
}

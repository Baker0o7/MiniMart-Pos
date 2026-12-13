package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class AccountantWorkbookTest {
    private fun b(code: String, d: Long, c: Long) = AccountBalance(Accounts.find(code)!!, d, c)
    private val books = listOf(
        b(Accounts.CASH, 1_000_00, 0), b(Accounts.PAYABLE, 0, 200_00), b(Accounts.EQUITY_STOCK, 0, 500_00),
        b(Accounts.REVENUE, 0, 400_00), b(Accounts.COGS, 100_00, 0)
    )
    private val income = FinancialStatements.income(books)
    private val sheet = FinancialStatements.balanceSheet(books)
    private val journal = listOf(
        WorkbookJournalLine(1, "2026-12-01", "EXPENSE", "=Rent", "Rent", 5_00, 0, "Reversed"),
        WorkbookJournalLine(1, "2026-12-01", "EXPENSE", "=Rent", "Cash", 0, 5_00, "Reversed")
    )
    private val sheets = AccountantWorkbook.sheets("Shop & Co", "Last 30 days", "KES", books, income, sheet, journal, listOf(WorkbookClose("2026-10", "2026-11-02", "owner", 300_00)))

    @Test fun hasTheSixSheetsInReadingOrder() =
        assertEquals(listOf("Summary", "Trial balance", "Income statement", "Balance sheet", "Journal", "Closed months"), sheets.map { it.name })

    @Test fun trialBalanceTotalsMatchTheBooks() {
        val rows = sheets[1].rows
        val total = rows.last()
        assertEquals(books.sumOf { it.debit }, (total[3] as XlsxCell.Cents).value)
        assertEquals(books.sumOf { it.credit }, (total[4] as XlsxCell.Cents).value)
        assertEquals(books.size + 2, rows.size)                       // header + accounts + total
    }
    @Test fun incomeSheetEndsInNetProfit() = assertEquals(300_00L, ((sheets[2].rows.last()[1]) as XlsxCell.Cents).value)
    @Test fun balanceSheetShowsAZeroDifference() = assertEquals(0L, ((sheets[3].rows.last()[1]) as XlsxCell.Cents).value)
    @Test fun journalKeepsOneRowPerLineWithTheReversalNote() {
        assertEquals(3, sheets[4].rows.size)
        assertEquals("Reversed", (sheets[4].rows[1].last() as XlsxCell.Text).value)
    }
    @Test fun summaryStatesWhetherTheSheetBalances() =
        assertTrue(sheets[0].rows.any { r -> (r.firstOrNull() as? XlsxCell.Text)?.value == "Balance sheet balances" && (r[1] as XlsxCell.Text).value == "Yes" })
    @Test fun buildsAReadableFileAndDefusesFormulaText() {
        val bytes = XlsxWriter.build(sheets)
        val names = mutableListOf<String>(); var journalXml = ""
        ZipInputStream(ByteArrayInputStream(bytes)).use { z -> generateSequence { z.nextEntry }.forEach { names += it.name; if (it.name.endsWith("sheet5.xml")) journalXml = z.readBytes().toString(Charsets.UTF_8) } }
        assertTrue(names.contains("xl/worksheets/sheet6.xml"))
        assertTrue(journalXml.contains("=Rent") && !journalXml.contains("<f>"))
    }

    @Test fun `vat is read out of the price and grouped by month`() {
        val z = java.time.ZoneId.of("UTC")
        fun at(y: Int, mo: Int, d: Int) = java.time.LocalDate.of(y, mo, d).atStartOfDay(z).toInstant().toEpochMilli()
        val m = VatSummary.byMonth(listOf(
            VatSale(at(2026, 11, 3), 11_600, 1_600), VatSale(at(2026, 11, 20), 5_800, 800), VatSale(at(2026, 12, 1), 1_160, 160)), z)
        assertEquals(listOf("2026-11", "2026-12"), m.map { it.month })
        assertEquals(2, m[0].sales)
        assertEquals(17_400L, m[0].grossCents)
        assertEquals(2_400L, m[0].vatCents)
        assertEquals(15_000L, m[0].netCents)
    }
}

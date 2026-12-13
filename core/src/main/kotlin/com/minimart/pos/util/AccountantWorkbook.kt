package com.minimart.pos.util

/** One line of one journal entry, as the accountant's journal sheet shows it. [note] says "Reversal" or "Reversed" when it applies. */
data class WorkbookJournalLine(
    val entryId: Long, val date: String, val source: String, val memo: String,
    val account: String, val debit: Long, val credit: Long, val note: String
)

/** A completed sale as the VAT sheet needs it: when, what the customer paid, and the VAT that was inside that price. */
data class VatSale(val at: Long, val grossCents: Long, val vatCents: Long)

data class VatMonth(val month: String, val sales: Int, val grossCents: Long, val vatCents: Long) { val netCents: Long get() = grossCents - vatCents }

object VatSummary {
    /** Output VAT by month. Selling prices include VAT, so the VAT is read out of the price, never added on top. */
    fun byMonth(sales: List<VatSale>, zone: java.time.ZoneId): List<VatMonth> =
        sales.groupBy { java.time.Instant.ofEpochMilli(it.at).atZone(zone).let { z -> String.format(java.util.Locale.ROOT, "%04d-%02d", z.year, z.monthValue) } }
            .map { (m, l) -> VatMonth(m, l.size, l.sumOf { it.grossCents }, l.sumOf { it.vatCents }) }
            .sortedBy { it.month }
}

data class WorkbookClose(val month: String, val closedOn: String, val closedBy: String, val netProfitCents: Long)

/**
 * The sheets of the accountant's Excel workbook: summary, trial balance, income statement, balance sheet, journal and the
 * list of closed months. Money is written as real numbers so the accountant can filter, sum and pivot without retyping.
 */
object AccountantWorkbook {
    private fun t(s: String, bold: Boolean = false) = XlsxCell.Text(s, bold)
    private fun m(c: Long, bold: Boolean = false) = XlsxCell.Cents(c, bold)

    fun sheets(
        store: String, period: String, currency: String,
        accounts: List<AccountBalance>, income: IncomeStatement, sheet: BalanceSheet,
        journal: List<WorkbookJournalLine>, closes: List<WorkbookClose>,
        vat: List<VatMonth> = emptyList()
    ): List<XlsxSheet> {
        val summary = XlsxSheet("Summary", listOf(
            listOf(t(store, true)),
            listOf(t("Period"), t(period)),
            listOf(t("Currency"), t(currency)),
            listOf(t("Net profit for the period"), m(income.netProfit, true)),
            listOf(t("Total owned (balance sheet)"), m(sheet.totalAssets)),
            listOf(t("Total owed"), m(sheet.totalLiabilities)),
            listOf(t("Owner's share"), m(sheet.totalEquity)),
            listOf(t("Balance sheet balances"), t(if (sheet.balanced) "Yes" else "No, difference ${sheet.difference / 100}.${"%02d".format(java.util.Locale.ROOT, Math.abs(sheet.difference % 100))}")),
            listOf(t("Closed months listed"), XlsxCell.Num(closes.size.toDouble())),
            listOf(t("Entries are append-only. A correction is a separate reversing entry, shown on the Journal sheet."))
        ))
        val tb = XlsxSheet("Trial balance", buildList {
            add(listOf(t("Code", true), t("Account", true), t("Type", true), t("Debit", true), t("Credit", true), t("Balance", true)))
            accounts.forEach { add(listOf(t(it.account.code), t(it.account.name), t(it.account.type.name.lowercase().replaceFirstChar { c -> c.uppercase() }), m(it.debit), m(it.credit), m(it.balance))) }
            add(listOf(t("Total", true), t(""), t(""), m(accounts.sumOf { it.debit }, true), m(accounts.sumOf { it.credit }, true), t("")))
        })
        val inc = XlsxSheet("Income statement", buildList {
            add(listOf(t("Line", true), t("Amount", true)))
            add(listOf(t("Sales revenue"), m(income.revenue)))
            add(listOf(t("Discounts given"), m(-income.discounts)))
            add(listOf(t("Cost of goods sold"), m(-income.cogs)))
            add(listOf(t("Gross profit", true), m(income.grossProfit, true)))
            add(listOf(t("Stock losses and wastage"), m(-income.stockLoss)))
            income.expenses.forEach { add(listOf(t(it.name), m(-it.cents))) }
            add(listOf(t("Net profit", true), m(income.netProfit, true)))
        })
        val bs = XlsxSheet("Balance sheet", buildList {
            add(listOf(t("Line", true), t("Amount", true)))
            add(listOf(t("What the shop owns", true)))
            sheet.assets.forEach { add(listOf(t(it.name), m(it.cents))) }
            add(listOf(t("Total owned", true), m(sheet.totalAssets, true)))
            add(listOf(t("What the shop owes", true)))
            sheet.liabilities.forEach { add(listOf(t(it.name), m(it.cents))) }
            add(listOf(t("Total owed", true), m(sheet.totalLiabilities, true)))
            add(listOf(t("Owner's share", true)))
            sheet.equity.forEach { add(listOf(t(it.name), m(it.cents))) }
            add(listOf(t("Total owner's share", true), m(sheet.totalEquity, true)))
            add(listOf(t("Difference (should be 0.00)", true), m(sheet.difference, true)))
        })
        val jr = XlsxSheet("Journal", buildList {
            add(listOf(t("Entry", true), t("Date", true), t("Source", true), t("Memo", true), t("Account", true), t("Debit", true), t("Credit", true), t("Note", true)))
            journal.forEach { add(listOf(XlsxCell.Num(it.entryId.toDouble()), t(it.date), t(it.source), t(it.memo), t(it.account), m(it.debit), m(it.credit), t(it.note))) }
        })
        val cl = XlsxSheet("Closed months", buildList {
            add(listOf(t("Month", true), t("Closed on", true), t("Closed by", true), t("Net profit", true)))
            closes.forEach { add(listOf(t(it.month), t(it.closedOn), t(it.closedBy), m(it.netProfitCents))) }
        })
        if (vat.isEmpty()) return listOf(summary, tb, inc, bs, jr, cl)
        val vs = XlsxSheet("VAT (output)", buildList {
            add(listOf(t("Month", true), t("Sales", true), t("Sales incl. VAT", true), t("VAT included", true), t("Sales excl. VAT", true)))
            vat.forEach { add(listOf(t(it.month), XlsxCell.Num(it.sales.toDouble()), m(it.grossCents), m(it.vatCents), m(it.netCents))) }
            add(listOf(t("Total", true), XlsxCell.Num(vat.sumOf { it.sales }.toDouble(), true), m(vat.sumOf { it.grossCents }, true), m(vat.sumOf { it.vatCents }, true), m(vat.sumOf { it.netCents }, true)))
            add(listOf(t("Output VAT only: VAT collected on completed sales, from the VAT rate set on each product. VAT paid on purchases is not recorded, so the VAT to pay is for your accountant to work out.")))
        })
        return listOf(summary, tb, inc, bs, jr, cl, vs)
    }
}

package com.minimart.pos.util

import com.minimart.pos.data.entity.cashMoney
import com.minimart.pos.data.entity.totalMoney
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.minimart.pos.data.entity.Expense
import com.minimart.pos.data.entity.Sale
import java.io.File
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/**
 * Writes the accountant's CSV files (journal, profit and loss, sales list) into the app's own folder and shares them.
 * The files go in archives/exports, which the share provider already covers, so no new folder is exposed.
 * A byte-order mark is written first so Excel shows names and symbols correctly.
 */
object AccountingFiles {
    private const val KEEP = 12

    fun write(
        context: Context, sales: List<Sale>, costs: Map<Long, Double>, expenses: List<Expense>,
        storeName: String, currency: String, periodLabel: String, now: Long = System.currentTimeMillis(),
        stockLosses: Money = Money.ZERO
    ): List<File> {
        val acctSales = acctSales(sales, costs)
        val acctExpenses = acctExpenses(expenses)
        val journal = AccountingExport.journalCsv(AccountingExport.journal(acctSales, acctExpenses, ZoneId.systemDefault()), currency)
        val pnl = AccountingExport.profitAndLossCsv(AccountingExport.profitAndLoss(acctSales, acctExpenses, stockLosses), storeName, periodLabel, currency)

        val salesCsv = AccountingExport.salesCsv(acctSales, ZoneId.systemDefault(), currency)

        val dir = File(context.filesDir, "archives/exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(now))
        val files = listOf(
            File(dir, "journal_$stamp.csv").also { it.writeBytes(BOM + journal.toByteArray(Charsets.UTF_8)) },
            File(dir, "profit_and_loss_$stamp.csv").also { it.writeBytes(BOM + pnl.toByteArray(Charsets.UTF_8)) },
            File(dir, "sales_$stamp.csv").also { it.writeBytes(BOM + salesCsv.toByteArray(Charsets.UTF_8)) }
        )
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
        return files
    }

    /** One CSV (with the byte-order mark) in the shared exports folder; [name] is made file-safe. */
    fun writeCsv(context: Context, name: String, content: String, now: Long = System.currentTimeMillis()): File {
        val dir = File(context.filesDir, "archives/exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(now))
        val safe = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40).ifEmpty { "file" }
        return File(dir, "${safe}_$stamp.csv").also { it.writeBytes(BOM + content.toByteArray(Charsets.UTF_8)) }
    }

    /** Completed sales as the books see them, each with the cost of its goods when one was recorded. */
    fun acctSales(sales: List<Sale>, costs: Map<Long, Double>): List<AcctSale> = sales.map {
        AcctSale(it.createdAt, it.receiptNumber, it.paymentMethod.name, it.totalMoney(), Money.fromDouble(it.taxAmount),
            it.cashMoney(), Money.fromDouble(costs[it.id] ?: 0.0), it.mpesaRef.orEmpty())
    }

    fun acctExpenses(expenses: List<Expense>): List<AcctExpense> = expenses.map {
        AcctExpense(it.createdAt, it.category.name, it.title, Money.fromDouble(it.amount), it.receiptRef, it.supplierName)
    }

    /** One Excel workbook in the shared exports folder; [name] is made file-safe. */
    fun writeXlsx(context: Context, name: String, bytes: ByteArray, now: Long = System.currentTimeMillis()): File {
        val dir = File(context.filesDir, "archives/exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(now))
        val safe = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40).ifEmpty { "file" }
        return File(dir, "${safe}_$stamp.xlsx").also { it.writeBytes(bytes) }
    }

    fun share(context: Context, files: List<File>, subject: String, mime: String = "text/csv") {
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime; putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, subject); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, Lang.t("Send to your accountant", "إرسال إلى المحاسب")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
}

package com.minimart.pos.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.entity.ClosedPeriod
import com.minimart.pos.data.repository.JournalView
import com.minimart.pos.data.repository.LedgerAction
import com.minimart.pos.data.repository.LedgerRepository
import com.minimart.pos.data.repository.SettingsRepository
import com.minimart.pos.util.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class AccountingState(
    val loading: Boolean = true, val currency: String = "KES", val period: CashierPeriod = CashierPeriod.MONTH,
    val accounts: List<AccountBalance> = emptyList(), val journal: List<JournalView> = emptyList(),
    val checks: List<LedgerCheck> = emptyList(), val posted: Int = 0, val error: String? = null,
    val income: IncomeStatement? = null, val sheet: BalanceSheet? = null,
    val closed: List<ClosedPeriod> = emptyList(), val nextClose: String? = null, val message: String? = null
)

/** Posts anything new into the ledger, then reads the trial balance, journal and checks. Nothing here edits an entry. */
@HiltViewModel
class AccountingViewModel @Inject constructor(
    private val ledger: LedgerRepository,
    private val settings: SettingsRepository,
    private val salesRepo: com.minimart.pos.data.repository.SaleRepository
) : ViewModel() {
    private var actor = ""
    fun setActor(name: String) { actor = name }
    fun clearMessage() { _state.value = _state.value.copy(message = null) }

    private val _state = MutableStateFlow(AccountingState())
    val state: StateFlow<AccountingState> = _state.asStateFlow()

    private fun startOfDay(daysBack: Int): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, -daysBack)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun range(p: CashierPeriod): Pair<Long, Long> = when (p) {
        CashierPeriod.TODAY -> startOfDay(0) to Long.MAX_VALUE
        CashierPeriod.YESTERDAY -> startOfDay(1) to startOfDay(0)
        CashierPeriod.WEEK -> startOfDay(6) to Long.MAX_VALUE
        CashierPeriod.MONTH -> startOfDay(29) to Long.MAX_VALUE
    }

    fun load(period: CashierPeriod) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, period = period, error = null)
            try {
                val added = ledger.post()
                val (s, e) = range(period)
                _state.value = _state.value.copy(
                    loading = false, currency = settings.currency.first(), posted = added,
                    accounts = ledger.trialBalance(s, e), journal = ledger.journal(s, e, 300), checks = ledger.checks()
                )
                // The balance sheet is a position on one day, so it counts everything posted up to the end of the period.
                val periodBooks = _state.value.accounts
                _state.value = _state.value.copy(
                    income = FinancialStatements.income(periodBooks),
                    sheet = FinancialStatements.balanceSheet(ledger.trialBalance(0L, e)),
                    closed = ledger.closedMonths(), nextClose = ledger.nextToClose()
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = ErrorAdvice.explain(e, Lang.t("opening the accounts", "فتح الحسابات")))
            }
        }
    }

    /** Closes the next finished month (owner only: the screen hides the button for others, and the note says who closed it). */
    fun closeMonth() {
        viewModelScope.launch {
            val r = try { ledger.closeNextMonth(actor.ifBlank { "owner" }) } catch (e: Exception) { LedgerAction.Refused(ErrorAdvice.explain(e, Lang.t("closing the month", "إقفال الشهر"))) }
            _state.value = _state.value.copy(message = when (r) { is LedgerAction.Done -> r.message; is LedgerAction.Refused -> r.message })
            load(_state.value.period)
        }
    }

    fun reverse(entryId: Long, reason: String) {
        viewModelScope.launch {
            val r = try { ledger.reverseEntry(entryId, reason) } catch (e: Exception) { LedgerAction.Refused(ErrorAdvice.explain(e, Lang.t("reversing the entry", "عكس القيد"))) }
            _state.value = _state.value.copy(message = when (r) { is LedgerAction.Done -> r.message; is LedgerAction.Refused -> r.message })
            load(_state.value.period)
        }
    }

    /** One Excel workbook for the accountant: summary, trial balance, statements, the whole journal for the period and the closed months. */
    fun exportWorkbook(context: android.content.Context, onReady: (File) -> Unit) {
        viewModelScope.launch {
            try {
                val s = _state.value
                val income = s.income ?: return@launch
                val sheet = s.sheet ?: return@launch
                val (from, to) = range(s.period)
                val day = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                val lines = ledger.journal(from, to, 100_000).flatMap { j ->
                    val note = when { j.entry.reversesId > 0 -> "Reversal"; j.reversed -> "Reversed"; else -> "" }
                    j.lines.map { WorkbookJournalLine(j.entry.id, day.format(Date(j.entry.at)), j.entry.sourceType, j.entry.memo, Accounts.name(it.account), it.debit, it.credit, note) }
                }
                val closes = ledger.closedMonths().sortedBy { it.month }.map { WorkbookClose(it.month, day.format(Date(it.closedAt)), it.closedBy, it.netProfitCents) }
                val vat = com.minimart.pos.util.VatSummary.byMonth(
                    salesRepo.getSalesByDateRange(from, to).first()
                        .filter { it.status == com.minimart.pos.data.entity.SaleStatus.COMPLETED }
                        .map { com.minimart.pos.util.VatSale(it.createdAt, com.minimart.pos.util.Money.fromDouble(it.totalAmount).cents, com.minimart.pos.util.Money.fromDouble(it.taxAmount).cents) },
                    java.time.ZoneId.systemDefault())
                val label = when (s.period) { CashierPeriod.TODAY -> "Today"; CashierPeriod.YESTERDAY -> "Yesterday"; CashierPeriod.WEEK -> "Last 7 days"; CashierPeriod.MONTH -> "Last 30 days" }
                val bytes = XlsxWriter.build(AccountantWorkbook.sheets(settings.storeName.first(), label, s.currency, s.accounts, income, sheet, lines, closes, vat))
                onReady(AccountingFiles.writeXlsx(context, "accountant_workbook", bytes))
            } catch (e: Exception) {
                _state.value = _state.value.copy(message = ErrorAdvice.explain(e, Lang.t("making the Excel file", "إنشاء ملف Excel")))
            }
        }
    }

    /** Trial balance and journal as CSV files in the exports folder, for sharing with an accountant. */
    fun export(context: android.content.Context, onReady: (List<File>) -> Unit) {
        viewModelScope.launch {
            val s = _state.value
            val store = settings.storeName.first()
            val label = when (s.period) { CashierPeriod.TODAY -> "Today"; CashierPeriod.YESTERDAY -> "Yesterday"; CashierPeriod.WEEK -> "Last 7 days"; CashierPeriod.MONTH -> "Last 30 days" }
            val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
            val dir = File(context.filesDir, "archives/exports").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val drafts = s.journal.map { JournalDraft(it.entry.sourceType, it.entry.sourceId, it.entry.at, it.entry.memo, it.lines) }
            val files = listOf(
                File(dir, "trial_balance_$stamp.csv").also { it.writeBytes(bom + LedgerCsv.trialBalance(s.accounts, store, label, s.currency).toByteArray(Charsets.UTF_8)) },
                File(dir, "ledger_journal_$stamp.csv").also { it.writeBytes(bom + LedgerCsv.journal(drafts, store, label, s.currency, ZoneId.systemDefault()).toByteArray(Charsets.UTF_8)) }
            )
            onReady(files)
        }
    }
}

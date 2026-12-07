package com.minimart.pos.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.repository.JournalView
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
    val income: IncomeStatement? = null, val sheet: BalanceSheet? = null
)

/** Posts anything new into the ledger, then reads the trial balance, journal and checks. Nothing here edits an entry. */
@HiltViewModel
class AccountingViewModel @Inject constructor(
    private val ledger: LedgerRepository,
    private val settings: SettingsRepository
) : ViewModel() {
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
                    sheet = FinancialStatements.balanceSheet(ledger.trialBalance(0L, e))
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = ErrorAdvice.explain(e, Lang.t("opening the accounts", "فتح الحسابات")))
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

package com.minimart.pos.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.entity.MpesaPayment
import com.minimart.pos.data.repository.MpesaPaymentRepository
import com.minimart.pos.data.repository.SettingsRepository
import com.minimart.pos.util.monthStartMs
import com.minimart.pos.util.todayStartMs
import com.minimart.pos.util.weekStartMs
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

enum class MpesaPeriod(private val en: String, private val ar: String) {
    TODAY("Today", "اليوم"), WEEK("Week", "الأسبوع"), MONTH("Month", "الشهر"), YEAR("Year", "السنة");
    val label: String get() = com.minimart.pos.util.Lang.t(en, ar)
}

data class MpesaTotals(val amount: Double = 0.0, val count: Int = 0)

/** Result of checking a transaction code against what this phone actually received from MPESA. */
sealed interface MpesaCheck {
    data class Found(val payment: MpesaPayment) : MpesaCheck
    data class NotFound(val code: String) : MpesaCheck
}

/** The outcome of checking a Safaricom statement file against the payments this phone recorded. */
data class StatementCheckUi(val comparison: com.minimart.pos.util.StatementComparison?, val skipped: Int = 0, val error: String? = null)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MpesaPaymentsViewModel @Inject constructor(
    private val repo: MpesaPaymentRepository,
    private val settings: SettingsRepository,
    private val sales: com.minimart.pos.data.repository.SaleRepository,
    private val settlements: com.minimart.pos.data.repository.MpesaSettlementRepository,
    private val refunds: com.minimart.pos.data.repository.MpesaRefundRepository
) : ViewModel() {

    /** Codes already used on a completed sale; anything else received is unclaimed. */
    val claimed: StateFlow<Set<String>> = sales.claimedMpesaRefs().map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), emptySet())
    val strict: StateFlow<Boolean> = settings.mpesaStrict
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), false)
    val safaricomOnly: StateFlow<Boolean> = settings.mpesaSafaricomOnly
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), false)
    fun setSafaricomOnly(on: Boolean) { viewModelScope.launch { settings.setMpesaSafaricomOnly(on) } }
    fun setStrict(on: Boolean) { viewModelScope.launch { settings.setMpesaStrict(on) } }

    private fun yearStartMs(): Long = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun startOf(p: MpesaPeriod) = when (p) {
        MpesaPeriod.TODAY -> todayStartMs()
        MpesaPeriod.WEEK -> weekStartMs()
        MpesaPeriod.MONTH -> monthStartMs()
        MpesaPeriod.YEAR -> yearStartMs()
    }

    val trackingEnabled: StateFlow<Boolean> = settings.mpesaSmsTracking
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), false)
    val currency: StateFlow<String> = settings.currency
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), "KES")

    private val _period = MutableStateFlow(MpesaPeriod.TODAY)
    val period: StateFlow<MpesaPeriod> = _period.asStateFlow()
    fun setPeriod(p: MpesaPeriod) { _period.value = p }

    val payments: StateFlow<List<MpesaPayment>> = _period
        .flatMapLatest { repo.getByRange(startOf(it), Long.MAX_VALUE) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), emptyList())

    /** Messages received vs sales that name an M-Pesa code, for the selected period. */
    val reconciliation: StateFlow<com.minimart.pos.util.MpesaReconciliation?> =
        combine(_period, payments, claimed) { p, _, _ -> p }
            .mapLatest { p -> runCatching { reconcileRange(repo, sales, startOf(p), Long.MAX_VALUE) }.getOrNull() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), null)

    /** Totals for every period at once, so the summary cards never wait on the selected chip. */
    val totals: StateFlow<Map<MpesaPeriod, MpesaTotals>> = combine(
        MpesaPeriod.entries.map { p -> combine(repo.totalSince(startOf(p)), repo.countSince(startOf(p))) { a, c -> p to MpesaTotals(a, c) } }
    ) { it.toMap() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), emptyMap())

    private val _check = MutableStateFlow<MpesaCheck?>(null)
    val check: StateFlow<MpesaCheck?> = _check.asStateFlow()

    fun setTracking(on: Boolean) { viewModelScope.launch { settings.setMpesaSmsTracking(on) } }

    fun verify(code: String) {
        val clean = code.trim().uppercase()
        if (clean.length < 8) return
        viewModelScope.launch {
            _check.value = repo.findByCode(clean)?.let { MpesaCheck.Found(it) } ?: MpesaCheck.NotFound(clean)
        }
    }

    fun clearCheck() { _check.value = null }

    /** Payouts from Safaricom in the selected period, with what is still waiting at Safaricom (from the ledger). */
    val payouts: StateFlow<com.minimart.pos.util.SettlementSummary?> = _period
        .flatMapLatest { settlements.since(startOf(it)) }
        .mapLatest { rows -> runCatching { settlements.summary(rows) }.getOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), null)

    private val _statement = MutableStateFlow<StatementCheckUi?>(null)
    val statement: StateFlow<StatementCheckUi?> = _statement.asStateFlow()
    fun clearStatement() { _statement.value = null }

    /** [text] is the statement file, or null when it could not be read (too big, or not a text file). */
    fun checkStatement(text: String?) {
        lastStatementText = text
        viewModelScope.launch {
            if (text == null) { _statement.value = StatementCheckUi(null, 0, com.minimart.pos.util.Lang.t("That file could not be read. Download the statement from M-Pesa as a CSV and try again.", "تعذر قراءة الملف. نزّل كشف الحساب من إم-بيسا بصيغة CSV وحاول مجددًا.")); return@launch }
            val parsed = com.minimart.pos.util.MpesaStatementCheck.parse(text)
            if (parsed.error != null) { _statement.value = StatementCheckUi(null, parsed.skipped, parsed.error); return@launch }
            val dated = parsed.rows.filter { it.at > 0 }
            val day = 24L * 60 * 60 * 1000
            val from = if (dated.isEmpty()) 0L else dated.minOf { it.at } - 2 * day
            val to = if (dated.isEmpty()) Long.MAX_VALUE else dated.maxOf { it.at } + 2 * day
            val recorded = repo.between(from, to).map {
                com.minimart.pos.util.RecordedPayment(it.code, com.minimart.pos.util.Money.fromDouble(it.amount).cents, it.receivedAt, it.source == "SAFARICOM")
            }
            _statement.value = StatementCheckUi(com.minimart.pos.util.MpesaStatementCheck.compare(parsed.rows, recorded), parsed.skipped)
        }
    }

    /** Marks the payments the statement matched exactly as confirmed, then re-checks so the card shows the new state. */
    fun confirmMatched(text: String?) {
        val codes = _statement.value?.comparison?.toConfirm.orEmpty()
        if (codes.isEmpty()) return
        viewModelScope.launch {
            repo.confirmByStatement(codes)
            checkStatement(lastStatementText ?: text)
        }
    }
    private var lastStatementText: String? = null

    private val _payoutError = MutableStateFlow<String?>(null)
    val payoutError: StateFlow<String?> = _payoutError.asStateFlow()
    fun clearPayoutError() { _payoutError.value = null }

    /** Saves a payout. [onSaved] runs only when it was accepted, so the dialog stays open on a mistake. */
    fun recordPayout(gross: String, fee: String, note: String, by: String, onSaved: () -> Unit) {
        val g = com.minimart.pos.util.Money.parseOrNull(gross)?.cents ?: 0L
        val f = if (fee.isBlank()) 0L else com.minimart.pos.util.Money.parseOrNull(fee)?.cents ?: -1L
        viewModelScope.launch {
            val problem = settlements.record(g, f, note, by)
            _payoutError.value = problem
            if (problem == null) onSaved()
        }
    }

    /** Refunded M-Pesa sales whose money has not been marked as sent back. Reloaded after every change to the sales. */
    val pendingRefunds: StateFlow<List<com.minimart.pos.util.RefundCandidate>> =
        combine(_period, claimed) { _, _ -> Unit }
            .mapLatest { runCatching { refunds.pending() }.getOrDefault(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), emptyList())

    private val _refundsNow = MutableStateFlow<List<com.minimart.pos.util.RefundCandidate>?>(null)
    /** What the screen shows: the fresh list after a "sent" tap, otherwise [pendingRefunds]. */
    val refundList: StateFlow<List<com.minimart.pos.util.RefundCandidate>> =
        combine(pendingRefunds, _refundsNow) { base, fresh -> fresh ?: base }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), emptyList())

    fun markRefundSent(saleId: Long, note: String, by: String) {
        viewModelScope.launch {
            runCatching { refunds.markSent(saleId, note, by) }
            _refundsNow.value = runCatching { refunds.pending() }.getOrDefault(emptyList())
        }
    }
}

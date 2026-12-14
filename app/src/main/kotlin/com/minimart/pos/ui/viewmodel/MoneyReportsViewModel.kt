package com.minimart.pos.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.repository.MoneyReportsRepository
import com.minimart.pos.data.repository.SettingsRepository
import com.minimart.pos.data.repository.SupplierAccount
import com.minimart.pos.data.repository.SupplierBalance
import com.minimart.pos.util.CashFlowReport
import com.minimart.pos.util.ErrorAdvice
import com.minimart.pos.util.Lang
import com.minimart.pos.util.SupplierLedger
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class MoneyReportsState(
    val loading: Boolean = true, val currency: String = "KES", val period: CashierPeriod = CashierPeriod.MONTH,
    val cashFlow: CashFlowReport? = null,
    /** Null when the shop has under two weeks of history. [forecastChecked] tells "not enough yet" apart from "still loading". */
    val forecast: com.minimart.pos.util.CashForecast? = null, val forecastChecked: Boolean = false,
    val balances: List<SupplierBalance> = emptyList(), val account: SupplierAccount? = null, val error: String? = null
)

/** The cash-flow report and the supplier ledger. Reads only. */
@HiltViewModel
class MoneyReportsViewModel @Inject constructor(
    private val repo: MoneyReportsRepository,
    private val settings: SettingsRepository,
    private val profit: com.minimart.pos.data.repository.ProfitBreakdownRepository
) : ViewModel() {
    private val _state = MutableStateFlow(MoneyReportsState())
    val state: StateFlow<MoneyReportsState> = _state.asStateFlow()

    private fun startOfDay(daysBack: Int): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, -daysBack)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun fail(doing: String, e: Throwable) { _state.value = _state.value.copy(loading = false, error = ErrorAdvice.explain(e, doing)) }

    fun loadCashFlow(period: CashierPeriod) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, period = period, error = null)
            try {
                val (s, e) = when (period) {
                    CashierPeriod.TODAY -> startOfDay(0) to Long.MAX_VALUE
                    CashierPeriod.YESTERDAY -> startOfDay(1) to startOfDay(0)
                    CashierPeriod.WEEK -> startOfDay(6) to Long.MAX_VALUE
                    CashierPeriod.MONTH -> startOfDay(29) to Long.MAX_VALUE
                }
                _state.value = _state.value.copy(loading = false, currency = settings.currency.first(), cashFlow = repo.cashFlow(s, e), forecast = forecast(), forecastChecked = true)
            } catch (e: Exception) { fail(Lang.t("loading the cash-flow report", "تحميل تقرير التدفق النقدي"), e) }
        }
    }

    /** Looks ahead from the last 8 weeks of the shop's own sales and expenses; see [com.minimart.pos.util.CashForecasts]. */
    private suspend fun forecast(): com.minimart.pos.util.CashForecast? {
        val zone = java.time.ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        val start = today.minusDays(com.minimart.pos.util.CashForecasts.HISTORY_DAYS.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        val buckets = profit.byDay(start, System.currentTimeMillis(), zone).filter { it.key < today.toString() }
        val first = buckets.minOfOrNull { it.key }?.let { java.time.LocalDate.parse(it) }
        return com.minimart.pos.util.CashForecasts.project(
            buckets.associate { it.key to it.takings.cents }, buckets.associate { it.key to it.expenses.cents }, first, today)
    }

    fun loadBalances() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, account = null, error = null)
            try { _state.value = _state.value.copy(loading = false, currency = settings.currency.first(), balances = repo.balances()) }
            catch (e: Exception) { fail(Lang.t("loading supplier balances", "تحميل أرصدة الموردين"), e) }
        }
    }

    fun openAccount(supplierId: Long) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            try { _state.value = _state.value.copy(loading = false, account = repo.account(supplierId)) }
            catch (e: Exception) { fail(Lang.t("loading the supplier statement", "تحميل كشف المورد"), e) }
        }
    }

    fun closeAccount() { _state.value = _state.value.copy(account = null) }

    /** The open statement as CSV text, ready to share. */
    fun statementCsv(): String? {
        val a = _state.value.account ?: return null
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return SupplierLedger.statementCsv(a.name, a.lines, _state.value.currency) { df.format(Date(it)) }
    }
}

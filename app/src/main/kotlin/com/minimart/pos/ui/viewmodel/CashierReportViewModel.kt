package com.minimart.pos.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.repository.CashierReportRepository
import com.minimart.pos.data.repository.SettingsRepository
import com.minimart.pos.util.Accountability
import com.minimart.pos.util.AccountabilitySummary
import com.minimart.pos.util.CashierPerformance
import com.minimart.pos.util.ErrorAdvice
import com.minimart.pos.util.Lang
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

enum class CashierPeriod { TODAY, YESTERDAY, WEEK, MONTH }

data class CashierReportState(
    val loading: Boolean = true, val period: CashierPeriod = CashierPeriod.TODAY, val currency: String = "KES",
    val rows: List<CashierPerformance> = emptyList(), val summary: AccountabilitySummary? = null, val error: String? = null
)

/** The daily cashier report: who sold what, discounts, refunds and voids, no-sale drawer opens and cash over or short. */
@HiltViewModel
class CashierReportViewModel @Inject constructor(
    private val repo: CashierReportRepository,
    private val settings: SettingsRepository
) : ViewModel() {
    private val _state = MutableStateFlow(CashierReportState())
    val state: StateFlow<CashierReportState> = _state.asStateFlow()

    init { load(CashierPeriod.TODAY) }

    private fun startOfDay(daysBack: Int): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, -daysBack)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun load(period: CashierPeriod) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, period = period, error = null)
            try {
                val (start, end) = when (period) {
                    CashierPeriod.TODAY -> startOfDay(0) to Long.MAX_VALUE
                    CashierPeriod.YESTERDAY -> startOfDay(1) to startOfDay(0)
                    CashierPeriod.WEEK -> startOfDay(6) to Long.MAX_VALUE
                    CashierPeriod.MONTH -> startOfDay(29) to Long.MAX_VALUE
                }
                val rows = Accountability.build(repo.inputs(start, end))
                _state.value = CashierReportState(false, period, settings.currency.first(), rows, Accountability.summarize(rows))
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = ErrorAdvice.explain(e, Lang.t("loading the cashier report", "تحميل تقرير الكاشير")))
            }
        }
    }
}

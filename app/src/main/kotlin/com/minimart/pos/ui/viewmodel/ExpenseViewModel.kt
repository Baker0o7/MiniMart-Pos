package com.minimart.pos.ui.viewmodel

import com.minimart.pos.data.entity.totalOf
import com.minimart.pos.util.sumOfMoney
import com.minimart.pos.util.Lang
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.entity.Expense
import com.minimart.pos.data.entity.ExpenseCategory
import com.minimart.pos.data.repository.ExpenseRepository
import com.minimart.pos.data.repository.SaleRepository
import com.minimart.pos.data.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import com.minimart.pos.util.todayStartMs
import com.minimart.pos.util.weekStartMs
import com.minimart.pos.util.monthStartMs
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

data class ProfitLossState(
    val period: ReportPeriod = ReportPeriod.TODAY,
    val totalRevenue: Double = 0.0,
    val totalExpenses: Double = 0.0,
    val netProfit: Double = 0.0,
    val profitMargin: Double = 0.0,
    val expenses: List<Expense> = emptyList(),
    val expensesByCategory: Map<ExpenseCategory, Double> = emptyMap(),
    val currency: String = "KES",
    val isLoading: Boolean = false,
    val successMessage: String? = null,
    val error: String? = null
)

@HiltViewModel
class ExpenseViewModel @Inject constructor(
    private val expenseRepo: ExpenseRepository,
    private val saleRepo: SaleRepository,
    private val settingsRepo: SettingsRepository
) : ViewModel() {

    /** One-tap quick-fills for the add dialog, from the last 120 days of expenses. */
    val suggestions: StateFlow<List<com.minimart.pos.util.ExpenseSuggestion>> =
        expenseRepo.getExpensesByDateRange(System.currentTimeMillis() - 120L * 86_400_000L, Long.MAX_VALUE)
            .map { list -> com.minimart.pos.util.ExpenseSuggestions.from(list.map { com.minimart.pos.util.ExpenseLite(it.title, it.category.name, it.supplierName, it.amount, it.createdAt) }) }
            .catch { emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _period = MutableStateFlow(ReportPeriod.MONTH)
    val period: StateFlow<ReportPeriod> = _period.asStateFlow()

    private val _customRange = MutableStateFlow<Pair<Long, Long>?>(null)
    val customRange: StateFlow<Pair<Long, Long>?> = _customRange.asStateFlow()

    private val _uiState = MutableStateFlow(ProfitLossState())
    val uiState: StateFlow<ProfitLossState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepo.currency
                .catch { emit("KES") }
                .collect { cur -> _uiState.update { it.copy(currency = cur) } }
        }
        viewModelScope.launch {
            // collectLatest: the inner Room flow never completes, so a plain collect {} meant
            // later period changes were never processed and the tabs appeared to do nothing.
            combine(_period, _customRange) { p, c -> Pair(p, c) }.collectLatest { (period, custom) ->
                val (start, end) = periodRange(period, custom)
                combine(
                    expenseRepo.getExpensesByDateRange(start, end),
                    // Bug fix: was getSalesByDateRange().filter{COMPLETED} — loaded ALL
                    // sales into memory then discarded voided/refunded ones in Kotlin.
                    // New getCompletedSalesByDateRange filters in SQL instead.
                    saleRepo.getCompletedSalesByDateRange(start, end)
                ) { expenses, sales ->
                    val totalExpenses = expenses.sumOfMoney { it.amount }
                    val totalRevenue  = sales.totalOf()
                    val netProfit     = totalRevenue - totalExpenses
                    val margin        = if (totalRevenue > 0) (netProfit / totalRevenue) * 100 else 0.0
                    val byCategory    = expenses.groupBy { it.category }
                        .mapValues { (_, list) -> list.sumOfMoney { it.amount } }
                    _uiState.update { state ->
                        state.copy(
                            period = period,
                            totalRevenue = totalRevenue,
                            totalExpenses = totalExpenses,
                            netProfit = netProfit,
                            profitMargin = margin,
                            expenses = expenses,
                            expensesByCategory = byCategory
                        )
                    }
                }.catch { }.collect()
            }
        }
    }

    fun setPeriod(p: ReportPeriod) { _period.value = p }

    fun setCustomRange(startMs: Long, endMs: Long) {
        _customRange.value = Pair(startMs, endMs)
        _period.value = ReportPeriod.CUSTOM
    }

    private var expenseInFlight = false

    fun addExpense(expense: Expense) {
        // A fast double-tap on Save must not record the same expense twice.
        if (expenseInFlight) return
        expenseInFlight = true
        viewModelScope.launch {
            try {
                // Every expense used to be stored against cashier #1 whoever was signed in.
                val userId = settingsRepo.loggedInUserId.first() ?: expense.cashierId
                expenseRepo.insert(expense.copy(cashierId = userId))
                // A back-dated expense is outside the open-ended "Today" window, so say so
                // instead of letting it look like the save did nothing.
                val hiddenByPeriod = expense.createdAt < todayStartMs() && _period.value == ReportPeriod.TODAY
                _uiState.update {
                    it.copy(successMessage = if (hiddenByPeriod)
                        Lang.t("Saved as an earlier day's expense. Switch to Week or Month to see it.", "حُفظ كمصروف ليوم سابق. انتقل إلى الأسبوع أو الشهر لرؤيته.")
                    else Lang.t("Expense recorded", "تم تسجيل المصروف"))
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = com.minimart.pos.util.ErrorAdvice.explain(e, "That")) }
            } finally {
                expenseInFlight = false
            }
        }
    }

    fun deleteExpense(expense: Expense) {
        viewModelScope.launch {
            try {
                expenseRepo.delete(expense)
                _uiState.update { it.copy(successMessage = Lang.t("Expense deleted", "تم حذف المصروف")) }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = com.minimart.pos.util.ErrorAdvice.explain(e, "That")) }
            }
        }
    }

    fun clearMessages() { _uiState.update { it.copy(successMessage = null, error = null) } }

    private fun periodRange(period: ReportPeriod, custom: Pair<Long, Long>?): Pair<Long, Long> {
        if (period == ReportPeriod.CUSTOM && custom != null) return custom
        val now = System.currentTimeMillis()
        val start = when (period) {
            ReportPeriod.TODAY  -> todayStartMs()
            ReportPeriod.WEEK   -> weekStartMs()    // Monday 00:00 (was wrong on Sundays)
            ReportPeriod.MONTH  -> monthStartMs()   // 1st of month 00:00
            ReportPeriod.CUSTOM -> now - 90L * 24 * 60 * 60 * 1000
        }
        // Open-ended: this ViewModel lives for a long time, and a frozen "now" end meant an
        // expense added a minute later (createdAt > end) never appeared until the period was
        // toggled.
        return Pair(start, Long.MAX_VALUE)
    }
}

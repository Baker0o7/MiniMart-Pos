package com.minimart.pos.util

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.sqrt

data class ForecastDay(val date: LocalDate, val takingsCents: Long)

data class CashForecast(
    val days: Int, val expectedTakingsCents: Long, val expectedExpensesCents: Long,
    /** Net = takings - expenses. The low and high figures are a normal range, not a promise: real weeks fall outside it now and then. */
    val expectedNetCents: Long, val lowNetCents: Long, val highNetCents: Long,
    val weeks: List<ForecastWeek>, val basedOnDays: Int
)

data class ForecastWeek(val from: LocalDate, val takingsCents: Long, val netCents: Long)

/**
 * Looks forward from the shop's own history: each weekday is expected to sell what that weekday sold on average over the
 * last [HISTORY_DAYS] days, and expenses are expected at the recent daily average. Days with no sales count as zero, so
 * a day the shop is closed pulls its weekday down honestly. With less than [MIN_DAYS] days of history it says nothing
 * rather than guess. It does not know about holidays, price changes or a big purchase coming: the owner does.
 */
object CashForecasts {
    const val HISTORY_DAYS = 56
    const val MIN_DAYS = 14

    /**
     * [takings] and [expenses] map ISO days to cents for days with activity. [today] is not included in the history (it
     * is not finished); the forecast starts tomorrow. [firstDay] is the first day the shop has any data for, so a new shop
     * is not averaged with weeks before it opened.
     */
    fun project(takings: Map<String, Long>, expenses: Map<String, Long>, firstDay: LocalDate?, today: LocalDate, horizon: Int = 14): CashForecast? {
        if (firstDay == null) return null
        val start = maxOf(today.minusDays(HISTORY_DAYS.toLong()), firstDay)
        val history = generateSequence(start) { it.plusDays(1) }.takeWhile { it.isBefore(today) }.toList()
        if (history.size < MIN_DAYS) return null
        val byWeekday = history.groupBy { it.dayOfWeek }.mapValues { (_, ds) -> ds.map { (takings[it.toString()] ?: 0L).toDouble() } }
        fun mean(v: List<Double>) = if (v.isEmpty()) 0.0 else v.sum() / v.size
        fun variance(v: List<Double>): Double { if (v.size < 2) return 0.0; val m = mean(v); return v.sumOf { (it - m) * (it - m) } / v.size }
        val dailyExpenses = history.sumOf { (expenses[it.toString()] ?: 0L) }.toDouble() / history.size

        val future = (1..horizon).map { today.plusDays(it.toLong()) }
        val perDay = future.map { d -> byWeekday[d.dayOfWeek].orEmpty().let { mean(it) } }
        val varTotal = future.sumOf { d -> variance(byWeekday[d.dayOfWeek].orEmpty()) }
        val sd = sqrt(varTotal)
        val takingsTotal = perDay.sum()
        val expensesTotal = dailyExpenses * horizon
        val net = takingsTotal - expensesTotal
        val weeks = future.zip(perDay).chunked(7).map { w ->
            val t = w.sumOf { it.second }; ForecastWeek(w.first().first, Math.round(t), Math.round(t - dailyExpenses * w.size))
        }
        return CashForecast(horizon, Math.round(takingsTotal), Math.round(expensesTotal), Math.round(net),
            Math.round(net - sd), Math.round(net + sd), weeks, history.size)
    }
}

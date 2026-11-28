package com.minimart.pos.util

/** One counted product: what the books said when it was counted, what was really on the shelf, and its cost. */
data class CountLine(val productName: String, val expected: Double, val counted: Double, val unitCost: Double, val weighed: Boolean = false) {
    val difference: Double get() = counted - expected
    /** Money value of the difference at cost: negative for a shortage. */
    val value: Money get() = Money.fromDouble(difference * unitCost)
    val matches: Boolean get() = Math.abs(difference) < 1e-9
}

data class CountSummary(
    val lines: Int, val matched: Int, val short: Int, val over: Int,
    val shortValue: Money, val overValue: Money, val net: Money
)

enum class CountFlag { LARGE_SHORTAGE, LARGE_OVERAGE }

/**
 * Rules for a stock take: what a count changes, how big the differences are, and which ones deserve a second look
 * before an owner or manager approves them.
 */
object StockTakeRules {
    /**
     * The change to apply to stock when a count is approved: counted minus what the books said when it was counted.
     * Sales made since the count was entered are therefore kept, not wiped out by an old figure.
     */
    fun adjustment(line: CountLine): Double = line.difference

    /** A count must be zero or more; whole numbers for counted products, up to 3 decimals for weighed ones. */
    fun validCount(value: Double, weighed: Boolean): Boolean =
        value.isFinite() && value >= 0.0 && value <= 9_999_999.0 && (weighed || value == Math.floor(value))

    fun summarize(lines: List<CountLine>): CountSummary {
        val short = lines.filter { it.difference < -1e-9 }
        val over = lines.filter { it.difference > 1e-9 }
        val shortValue = short.map { it.value }.sum()
        val overValue = over.map { it.value }.sum()
        return CountSummary(lines.size, lines.count { it.matches }, short.size, over.size, shortValue, overValue, shortValue + overValue)
    }

    /**
     * A difference worth a recount: worth at least [bigValue] at cost, or at least half of what the books held
     * (with a few units, so one missing item of two is not flagged).
     */
    fun flag(line: CountLine, bigValue: Money = Money.fromCents(500_000)): CountFlag? {
        if (line.matches) return null
        val big = Money.fromCents(Math.abs(line.value.cents)).cents >= bigValue.cents
        val half = line.expected >= 4.0 && Math.abs(line.difference) >= line.expected / 2.0
        if (!big && !half) return null
        return if (line.difference < 0) CountFlag.LARGE_SHORTAGE else CountFlag.LARGE_OVERAGE
    }

    /** Biggest shortages first, the ones to look into before approving. */
    fun worst(lines: List<CountLine>, count: Int = 10): List<CountLine> =
        lines.filter { it.difference < -1e-9 }.sortedBy { it.value.cents }.take(count)
}

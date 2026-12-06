package com.minimart.pos.util

/** Why stock was written off. [movement] is the matching reason in the stock history. */
enum class LossReason(val code: String, val movement: String, val needsNote: Boolean) {
    EXPIRED("EXPIRED", "LOSS_EXPIRED", false),
    DAMAGED("DAMAGED", "LOSS_DAMAGED", false),
    THEFT("THEFT", "LOSS_THEFT", true),
    WASTAGE("WASTAGE", "LOSS_WASTAGE", false),
    /** Stock that is gone and nobody knows why. A note is required so someone can follow it up. */
    MISSING("MISSING", "LOSS_MISSING", true);

    companion object { fun from(code: String): LossReason? = values().firstOrNull { it.code == code } }
}

data class LossEntry(val productName: String, val reason: LossReason, val quantity: Double, val value: Money, val at: Long, val reviewed: Boolean)

data class LossSummary(
    val total: Money, val count: Int, val unreviewed: Int,
    val byReason: Map<LossReason, Money>,
    /** The products that lost the most money, biggest first. */
    val top: List<Pair<String, Money>>
)

/** Rules for writing stock off, kept apart from the screens so they are tested without a phone. */
object StockLossRules {
    enum class Problem { BAD_QUANTITY, NOT_WHOLE, MORE_THAN_STOCK, NOTE_NEEDED }

    /** What is wrong with a write-off, or null when it can be recorded. A theft needs a note so it can be followed up. */
    fun check(quantity: Double, available: Double, reason: LossReason, note: String, weighed: Boolean): Problem? = when {
        !quantity.isFinite() || quantity <= 0.0 -> Problem.BAD_QUANTITY
        !weighed && quantity != Math.floor(quantity) -> Problem.NOT_WHOLE
        quantity > available + 1e-9 -> Problem.MORE_THAN_STOCK
        reason.needsNote && note.trim().length < 3 -> Problem.NOTE_NEEDED
        else -> null
    }

    fun summarize(entries: List<LossEntry>, topCount: Int = 5): LossSummary = LossSummary(
        total = entries.map { it.value }.sum(),
        count = entries.size,
        unreviewed = entries.count { !it.reviewed },
        byReason = LossReason.values().associateWith { r -> entries.filter { it.reason == r }.map { it.value }.sum() }.filterValues { it.cents != 0L },
        top = entries.groupBy { it.productName }.map { (n, l) -> n to l.map { it.value }.sum() }
            .sortedByDescending { it.second.cents }.take(topCount)
    )

    /** Share of [lossValue] in [salesValue] as a percentage ("shrinkage"); null when there were no sales to compare with. */
    fun shrinkagePercent(lossValue: Money, salesValue: Money): Double? =
        if (salesValue.cents <= 0) null else lossValue.cents * 100.0 / salesValue.cents
}

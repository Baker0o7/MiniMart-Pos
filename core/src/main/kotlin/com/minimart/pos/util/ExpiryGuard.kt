package com.minimart.pos.util

/** A batch still on the shelf, in the order it will be sold: [expiry] is 0 when the product has no date. */
data class ShelfBatch(val remaining: Double, val expiry: Long)

enum class ExpiryStatus { OK, SOON, EXPIRED }

/** The result of looking at what the next units of a product to be sold would come from. */
data class ExpiryCheck(val status: ExpiryStatus, val expiry: Long = 0L)

object ExpiryGuard {
    private const val DAY = 24L * 60 * 60 * 1000

    /** Earliest-expiry batches go first; undated stock goes after them; ties keep the order received. */
    fun sellOrder(batches: List<ShelfBatch>): List<ShelfBatch> =
        batches.withIndex().sortedWith(compareBy<IndexedValue<ShelfBatch>>({ if (it.value.expiry > 0) 0 else 1 }, { it.value.expiry }, { it.index })).map { it.value }

    /**
     * Looks at the [qty] units about to be sold, taken in [sellOrder]. EXPIRED when any of them is past its date;
     * SOON when none is but one expires within [soonDays]; otherwise OK.
     */
    fun check(batches: List<ShelfBatch>, qty: Double, now: Long, soonDays: Int = 7): ExpiryCheck {
        var need = qty
        var worst = ExpiryCheck(ExpiryStatus.OK)
        for (b in sellOrder(batches)) {
            if (need <= 0.0) break
            if (b.remaining <= 0.0) continue
            need -= b.remaining
            if (b.expiry <= 0) continue
            if (b.expiry < now) return ExpiryCheck(ExpiryStatus.EXPIRED, b.expiry)
            if (worst.status == ExpiryStatus.OK && b.expiry < now + soonDays * DAY) worst = ExpiryCheck(ExpiryStatus.SOON, b.expiry)
        }
        return worst
    }
}

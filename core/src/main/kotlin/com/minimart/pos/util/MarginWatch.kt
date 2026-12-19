package com.minimart.pos.util

/** What the margin check needs about one product. [priceCents] is what the shop keeps per unit (shelf price less VAT). */
data class MarginFact(val name: String, val priceCents: Long, val costCents: Long, val soldRecently: Boolean)

data class MarginAlert(val title: String, val detail: String)

/**
 * Finds products that are being sold at a loss or at a very thin margin. Why: a supplier raises a price, nobody changes
 * the shelf price, and profit quietly disappears. Only products with a cost on record and sales in the last 30 days are
 * checked, so an unfinished catalogue does not fill the screen with noise.
 */
object MarginWatch {
    /** Below this share of the price kept as profit, a product is "thin". */
    const val THIN_PERCENT = 10.0

    fun marginPercent(f: MarginFact): Double = if (f.priceCents <= 0) 0.0 else (f.priceCents - f.costCents) * 100.0 / f.priceCents

    fun detect(facts: List<MarginFact>, maxAlerts: Int = 6): List<MarginAlert> {
        val checked = facts.filter { it.costCents > 0 && it.priceCents > 0 && it.soldRecently }
        val loss = checked.filter { it.priceCents <= it.costCents }.sortedByDescending { it.costCents - it.priceCents }
        val thin = checked.filter { it.priceCents > it.costCents && marginPercent(it) < THIN_PERCENT }.sortedBy { marginPercent(it) }
        val out = mutableListOf<MarginAlert>()
        loss.forEach {
            out += MarginAlert("Selling at a loss: ${it.name}",
                "Costs ${Money.fromCents(it.costCents).format()} but sells for ${Money.fromCents(it.priceCents).format()} before VAT. Raise the price or check the cost.")
        }
        thin.forEach {
            out += MarginAlert("Thin margin: ${it.name}",
                "Only ${"%.1f".format(java.util.Locale.US, marginPercent(it))}% of the price is profit. A small cost rise would turn it into a loss.")
        }
        return out.take(maxAlerts)
    }
}

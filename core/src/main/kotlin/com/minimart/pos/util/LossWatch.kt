package com.minimart.pos.util

data class LossAlert(val title: String, val detail: String)

/**
 * Spots stock write-offs that are out of the ordinary, by comparing the last 7 days with the 4 weeks before. It never
 * accuses anyone: it only says "this is unusual, have a look", because a big write-off is often an honest flood or fridge failure.
 */
object LossWatch {
    private const val DAY = 86_400_000L
    /** Below this (in cents) nothing is worth an alert, however much it is above normal. */
    const val FLOOR_CENTS = 20_000L

    fun detect(entries: List<LossEntry>, now: Long): List<LossAlert> {
        val recent = entries.filter { now - it.at in 0 until 7 * DAY }
        val base = entries.filter { now - it.at in 7 * DAY until 35 * DAY }
        if (recent.isEmpty()) return emptyList()
        val out = mutableListOf<LossAlert>()

        // 1. One write-off far bigger than this shop's usual.
        val values = base.map { it.value.cents }.sorted()
        val threshold = if (values.size >= 3) maxOf(FLOOR_CENTS, 3 * values[values.size / 2]) else FLOOR_CENTS * 5
        recent.filter { it.value.cents >= threshold }.sortedByDescending { it.value.cents }.take(3).forEach {
            out += LossAlert("Large write-off: ${it.productName}",
                "${it.value.format()} written off as ${it.reason.name.lowercase()} in the last 7 days, far more than the usual write-off here.")
        }

        // 2. A product losing much more this week than its normal week.
        val baseWeekly = base.groupBy { it.productName }.mapValues { (_, l) -> l.sumOf { it.value.cents } / 4 }
        recent.groupBy { it.productName }.forEach { (name, l) ->
            val now7 = l.sumOf { it.value.cents }
            val usual = baseWeekly[name] ?: 0L
            if (now7 >= maxOf(FLOOR_CENTS, 3 * usual) && out.none { a -> a.title.endsWith(name) })
                out += LossAlert("Unusual losses: $name",
                    "${Money.fromCents(now7).format()} lost this week" + if (usual > 0) ", against about ${Money.fromCents(usual).format()} in a normal week." else ", and nothing like it in the 4 weeks before.")
        }

        // 3. Theft or unexplained losses nobody has followed up.
        val open = recent.count { (it.reason == LossReason.THEFT || it.reason == LossReason.MISSING) && !it.reviewed }
        if (open > 0) out += LossAlert("Not yet followed up", "$open theft or missing-stock write-off(s) from the last 7 days have not been reviewed.")
        return out
    }
}

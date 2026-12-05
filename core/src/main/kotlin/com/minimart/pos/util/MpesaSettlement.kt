package com.minimart.pos.util

/** One payout from Safaricom to the owner's bank or phone: [grossCents] left the M-Pesa balance, [feeCents] was kept as charges. */
data class SettlementRow(val at: Long, val grossCents: Long, val feeCents: Long) {
    val netCents: Long get() = grossCents - feeCents
}

/** What the shop's M-Pesa money looks like for a period: still waiting at Safaricom, paid out, and charges. */
data class SettlementSummary(val waitingCents: Long, val count: Int, val grossCents: Long, val feeCents: Long) {
    val netCents: Long get() = grossCents - feeCents
}

object SettlementRules {
    /** Returns a plain-language problem, or null when the amounts can be saved. */
    fun validate(grossCents: Long, feeCents: Long): String? = when {
        grossCents <= 0 -> "Type the amount Safaricom paid out."
        feeCents < 0 -> "Charges cannot be negative."
        feeCents >= grossCents -> "Charges must be less than the amount paid out."
        else -> null
    }

    /** [waitingCents] is the ledger's M-Pesa balance: sales received minus everything already settled. */
    fun summarize(waitingCents: Long, rows: List<SettlementRow>) =
        SettlementSummary(waitingCents, rows.size, rows.sumOf { it.grossCents }, rows.sumOf { it.feeCents })
}

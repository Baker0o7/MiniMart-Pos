package com.minimart.pos.util

/** What a database holds, in the few numbers an owner recognises. Read from a backup or from the live database. */
data class BackupFacts(val sales: Long, val products: Long, val customers: Long, val lastSaleAt: Long)

/**
 * Compares a backup with the live data before a restore, so the owner sees *what would be lost* instead of just
 * "this will replace everything". Restoring an old file over newer data is the most common backup mistake.
 */
object BackupCompare {
    private const val DAY = 86_400_000L

    data class Verdict(val lines: List<String>, val losesNewerData: Boolean)

    fun compare(backup: BackupFacts, current: BackupFacts, now: Long): Verdict {
        val lines = mutableListOf<String>()
        lines += "Backup holds ${backup.sales} sales, ${backup.products} products and ${backup.customers} customers" +
            (if (backup.lastSaleAt > 0) ", last sale ${ago(backup.lastSaleAt, now)}." else ".")
        lines += "Right now: ${current.sales} sales, ${current.products} products and ${current.customers} customers" +
            (if (current.lastSaleAt > 0) ", last sale ${ago(current.lastSaleAt, now)}." else ".")
        val lostSales = current.sales - backup.sales
        val lostDays = if (current.lastSaleAt > backup.lastSaleAt) (current.lastSaleAt - backup.lastSaleAt) / DAY else 0L
        val loses = lostSales > 0 || current.lastSaleAt > backup.lastSaleAt
        if (loses) {
            val part = buildList {
                if (lostSales > 0) add("$lostSales ${if (lostSales == 1L) "sale" else "sales"}")
                if (current.products > backup.products) add("${current.products - backup.products} products")
                if (current.customers > backup.customers) add("${current.customers - backup.customers} customers")
            }
            lines += "Restoring will lose ${part.joinToString(", ").ifEmpty { "recent changes" }}" +
                (if (lostDays >= 1) " (about $lostDays ${if (lostDays == 1L) "day" else "days"} of trading)." else ".")
        } else lines += "Nothing newer than this backup would be lost."
        return Verdict(lines, loses)
    }

    internal fun ago(at: Long, now: Long): String {
        val days = ((now - at) / DAY).coerceAtLeast(0)
        return when (days) { 0L -> "today"; 1L -> "yesterday"; else -> "$days days ago" }
    }
}

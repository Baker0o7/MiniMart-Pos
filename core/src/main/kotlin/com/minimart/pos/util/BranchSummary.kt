package com.minimart.pos.util

import java.security.MessageDigest
import java.time.LocalDate

/** One shop's figures for one day, in cents. [grossProfitCents] is only meaningful when [costKnown]. */
data class BranchDayFigures(
    val day: String, val sales: Int, val takingsCents: Long, val grossProfitCents: Long,
    val costKnown: Boolean, val expensesCents: Long, val vatCents: Long
)

/**
 * The small text file a branch sends its owner: one line of totals per day, no customers, no products, no staff.
 * It carries a checksum so a file damaged on its way (a cut-off WhatsApp download) is refused rather than half-read.
 * The checksum is NOT a secret code: anyone can write a valid file, so the owner should only open files from their own branches.
 * Everything in it is untrusted until [decode] accepts it.
 */
object BranchFile {
    const val HEADER = "MINIMART-BRANCH 1"
    const val MAX_DAYS = 400
    private val idRegex = Regex("^[A-Za-z0-9-]{8,64}$")
    private const val MAX_CENTS = 1_000_000_000_000L

    sealed class Decoded {
        data class Ok(val branchId: String, val name: String, val currency: String, val days: List<BranchDayFigures>) : Decoded()
        data class Rejected(val why: String) : Decoded()
    }

    /** Names are shown on screen, so control characters and line breaks are removed and the length is capped. */
    fun cleanName(raw: String): String = raw.filter { !it.isISOControl() }.trim().take(40)

    private fun checksum(body: String): String =
        MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)).joinToString("") { String.format(java.util.Locale.ROOT, "%02x", it) }

    fun encode(branchId: String, name: String, currency: String, days: List<BranchDayFigures>): String {
        val body = buildString {
            append(HEADER).append('\n')
            append("branch=").append(branchId).append('\n')
            append("name=").append(cleanName(name).replace('|', ' ')).append('\n')
            append("currency=").append(currency.filter { it.isLetter() }.take(5)).append('\n')
            days.sortedBy { it.day }.takeLast(MAX_DAYS).forEach {
                append(it.day).append('|').append(it.sales).append('|').append(it.takingsCents).append('|').append(it.grossProfitCents).append('|')
                    .append(if (it.costKnown) 1 else 0).append('|').append(it.expensesCents).append('|').append(it.vatCents).append('\n')
            }
        }
        return body + "check=" + checksum(body) + "\n"
    }

    fun decode(text: String, today: LocalDate): Decoded {
        if (text.length > 200_000) return Decoded.Rejected("That file is too big to be a branch summary.")
        val lines = text.replace("\r\n", "\n").trimEnd('\n').split('\n')
        if (lines.size < 5 || lines[0] != HEADER) return Decoded.Rejected("This is not a MiniMart branch summary file.")
        val checkLine = lines.last()
        if (!checkLine.startsWith("check=")) return Decoded.Rejected("The file is cut off. Ask the branch to send it again.")
        val body = lines.dropLast(1).joinToString("\n") + "\n"
        if (checksum(body) != checkLine.removePrefix("check=")) return Decoded.Rejected("The file is damaged or was changed. Ask the branch to send it again.")
        val id = lines[1].removePrefix("branch=").takeIf { lines[1].startsWith("branch=") && idRegex.matches(it) }
            ?: return Decoded.Rejected("The branch code in the file is not valid.")
        val name = cleanName(lines[2].removePrefix("name=")).takeIf { lines[2].startsWith("name=") && it.isNotEmpty() }
            ?: return Decoded.Rejected("The branch has no name in the file.")
        val currency = lines[3].removePrefix("currency=").filter { it.isLetter() }.take(5).ifEmpty { "KES" }
        val dayLines = lines.subList(4, lines.size - 1)
        if (dayLines.size > MAX_DAYS) return Decoded.Rejected("The file has too many days.")
        val seen = HashSet<String>()
        val days = ArrayList<BranchDayFigures>()
        for (l in dayLines) {
            val f = l.split('|')
            if (f.size != 7) return Decoded.Rejected("A line in the file is not readable.")
            val date = runCatching { LocalDate.parse(f[0]) }.getOrNull() ?: return Decoded.Rejected("A date in the file is not valid.")
            if (date.isAfter(today.plusDays(1))) return Decoded.Rejected("The file has a day in the future. Check the date on the branch's phone.")
            if (!seen.add(f[0])) return Decoded.Rejected("The file lists the same day twice.")
            val sales = f[1].toIntOrNull()?.takeIf { it in 0..1_000_000 } ?: return Decoded.Rejected("A sales count in the file is not valid.")
            val nums = f.subList(2, 4).plus(f.subList(5, 7)).map { it.toLongOrNull()?.takeIf { v -> v in -MAX_CENTS..MAX_CENTS } }
            if (nums.any { it == null }) return Decoded.Rejected("An amount in the file is not valid.")
            val known = when (f[4]) { "1" -> true; "0" -> false; else -> return Decoded.Rejected("A line in the file is not readable.") }
            days += BranchDayFigures(f[0], sales, nums[0]!!, nums[1]!!, known, nums[2]!!, nums[3]!!)
        }
        return Decoded.Ok(id, name, currency, days)
    }
}

/** A stored day for one branch, as the consolidated report reads it. */
data class BranchRow(val branchId: String, val branchName: String, val figures: BranchDayFigures)

data class BranchTotals(
    val branchId: String, val name: String, val days: Int, val sales: Int, val takingsCents: Long, val grossProfitCents: Long,
    /** False when some day had no cost data, so gross profit is understated. */
    val costKnown: Boolean, val expensesCents: Long, val vatCents: Long, val lastDay: String?
) { val netProfitCents: Long get() = grossProfitCents - expensesCents }

object BranchReport {
    /** Totals per branch for [from]..[to] (inclusive ISO days), biggest takings first. */
    fun totals(rows: List<BranchRow>, from: String, to: String): List<BranchTotals> =
        rows.filter { it.figures.day in from..to }.groupBy { it.branchId }.map { (id, l) ->
            BranchTotals(id, l.maxByOrNull { it.figures.day }!!.branchName, l.size, l.sumOf { it.figures.sales },
                l.sumOf { it.figures.takingsCents }, l.sumOf { it.figures.grossProfitCents }, l.all { it.figures.costKnown },
                l.sumOf { it.figures.expensesCents }, l.sumOf { it.figures.vatCents }, l.maxOf { it.figures.day })
        }.sortedByDescending { it.takingsCents }

    fun overall(t: List<BranchTotals>): BranchTotals? = if (t.isEmpty()) null else
        BranchTotals("all", "All branches", t.sumOf { it.days }, t.sumOf { it.sales }, t.sumOf { it.takingsCents }, t.sumOf { it.grossProfitCents },
            t.all { it.costKnown }, t.sumOf { it.expensesCents }, t.sumOf { it.vatCents }, t.mapNotNull { it.lastDay }.maxOrNull())

    /** How many days old a branch's latest figures are, or null when it never reported. Used to warn the owner. */
    fun daysBehind(lastDay: String?, today: LocalDate): Int? =
        lastDay?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { java.time.temporal.ChronoUnit.DAYS.between(it, today).toInt().coerceAtLeast(0) }
}

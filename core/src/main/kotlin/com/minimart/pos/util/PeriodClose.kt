package com.minimart.pos.util

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Month-end closing rules. A closed month is final: nothing new is booked into it. Late records (a supplier invoice found
 * after closing, say) are booked on the first open day instead, with the real date in the memo, so closed figures never move.
 * Months are keyed "2026-11" so they sort as text.
 */
object PeriodClose {
    fun monthKey(at: Long, zone: ZoneId): String = YearMonth.from(java.time.Instant.ofEpochMilli(at).atZone(zone)).toString()

    fun startOf(key: String, zone: ZoneId): Long = YearMonth.parse(key).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

    /** First moment after the month (exclusive end). */
    fun endOf(key: String, zone: ZoneId): Long = YearMonth.parse(key).plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

    /** The first moment still open for posting: the end of the latest closed month, or 0 when nothing is closed. */
    fun openFrom(closed: Collection<String>, zone: ZoneId): Long = closed.maxOrNull()?.let { endOf(it, zone) } ?: 0L

    /** Where a record dated [at] is booked. Never earlier than [openFrom]. */
    fun bookedAt(at: Long, openFrom: Long): Long = maxOf(at, openFrom)

    fun lateMemo(memo: String, at: Long, zone: ZoneId): String =
        "$memo (dated ${LocalDate.ofInstant(java.time.Instant.ofEpochMilli(at), zone)}, booked after that month was closed)"

    /**
     * The one month that may be closed next: the month after the latest closed one, or the month of the first entry when
     * nothing is closed yet. Months close in order, and only after they have ended. Null when there is nothing to close.
     */
    fun nextToClose(closed: Collection<String>, firstEntryAt: Long, now: Long, zone: ZoneId): String? {
        val candidate = closed.maxOrNull()?.let { YearMonth.parse(it).plusMonths(1).toString() }
            ?: if (firstEntryAt > 0) monthKey(firstEntryAt, zone) else return null
        return candidate.takeIf { endOf(it, zone) <= now }
    }
}

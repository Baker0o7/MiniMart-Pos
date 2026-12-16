package com.minimart.pos.data.repository

import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.entity.BranchDay
import com.minimart.pos.util.BranchDayFigures
import com.minimart.pos.util.BranchFile
import com.minimart.pos.util.BranchReport
import com.minimart.pos.util.BranchRow
import com.minimart.pos.util.BranchTotals
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * Branch summaries without a cloud: this shop writes its own daily totals to a file, and an owner phone reads files
 * from the other branches. Only totals travel; nothing here touches sales, customers or stock.
 */
class BranchRepository @Inject constructor(
    private val db: AppDatabase,
    private val profit: ProfitBreakdownRepository,
    private val settings: SettingsRepository
) {
    sealed class ImportResult {
        data class Done(val name: String, val days: Int) : ImportResult()
        data class Failed(val why: String) : ImportResult()
    }

    suspend fun branchName(): String = settings.branchName.first().ifBlank { settings.storeName.first() }.let { BranchFile.cleanName(it).ifEmpty { "My shop" } }

    private suspend fun ownDays(days: Int, now: Long, zone: ZoneId): List<BranchDayFigures> {
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val start = today.minusDays((days - 1).toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        return profit.byDay(start, now, zone).map {
            BranchDayFigures(it.key, it.sales, it.takings.cents, it.grossProfit.cents, it.costKnown, it.expenses.cents, it.vat.cents)
        }
    }

    /** The text of this shop's summary file for the last [days] days (today included, so send it after closing). */
    suspend fun ownFile(days: Int = 35, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String =
        BranchFile.encode(settings.branchId(), branchName(), settings.currency.first(), ownDays(days, now, zone))

    suspend fun import(text: String, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): ImportResult {
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when (val d = BranchFile.decode(text, today)) {
            is BranchFile.Decoded.Rejected -> ImportResult.Failed(d.why)
            is BranchFile.Decoded.Ok -> {
                if (d.branchId == settings.branchId()) return ImportResult.Failed("This file came from this shop. Open files from your other branches.")
                if (d.currency != settings.currency.first().filter { it.isLetter() }.take(5)) return ImportResult.Failed("This branch uses ${d.currency}, but this shop uses ${settings.currency.first()}. Figures in two currencies cannot be added together.")
                db.branchDayDao().upsert(d.days.map {
                    BranchDay(d.branchId, it.day, d.name, it.sales, it.takingsCents, it.grossProfitCents, it.costKnown, it.expensesCents, it.vatCents, now)
                })
                db.branchDayDao().pruneBefore(today.minusDays(BranchFile.MAX_DAYS.toLong()).toString())
                ImportResult.Done(d.name, d.days.size)
            }
        }
    }

    suspend fun remove(branchId: String) = db.branchDayDao().removeBranch(branchId)

    /** This shop plus every imported branch, for [daysBack] days ending today. */
    suspend fun report(daysBack: Int, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): List<BranchTotals> {
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val from = today.minusDays((daysBack - 1).toLong()).toString()
        val ownId = settings.branchId()
        val ownName = branchName()
        val own = ownDays(daysBack, now, zone).map { BranchRow(ownId, ownName, it) }
        val others = db.branchDayDao().between(from, today.toString()).map {
            BranchRow(it.branchId, it.branchName, BranchDayFigures(it.day, it.sales, it.takingsCents, it.grossProfitCents, it.costKnown, it.expensesCents, it.vatCents))
        }
        return BranchReport.totals(own + others, from, today.toString())
    }

    suspend fun ownBranchId(): String = settings.branchId()
    suspend fun today(zone: ZoneId = ZoneId.systemDefault()): LocalDate = LocalDate.now(zone)
}

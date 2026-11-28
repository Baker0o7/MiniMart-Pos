package com.minimart.pos.data.repository

import androidx.room.withTransaction
import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.entity.StockLoss
import com.minimart.pos.util.LossReason
import com.minimart.pos.util.StockLossRules
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

sealed class LossResult {
    data class Ok(val id: Long, val costValue: Double) : LossResult()
    data class Refused(val problem: StockLossRules.Problem) : LossResult()
    object NotFound : LossResult()
}

/** Stock the oldest-first batches say has passed its expiry date. */
data class ExpiredStock(val productId: Long, val productName: String, val quantity: Double, val value: Double)

/**
 * Writes stock off for a reason (expired, damaged, theft, wastage). One transaction takes the goods out of the oldest
 * batches, lowers the stock, keeps the stock-history reason, and files the loss for review.
 */
@Singleton
class StockLossRepository @Inject constructor(
    private val db: AppDatabase,
    private val batches: BatchRepository
) {
    private val control get() = db.stockControlDao()
    private val products get() = db.productDao()

    fun lossesSince(since: Long) = control.lossesSince(since)
    fun unreviewedCount() = control.unreviewedLossCount()

    suspend fun record(productId: Long, quantity: Double, reason: LossReason, note: String, by: String): LossResult = db.withTransaction {
        val p = products.getProductById(productId) ?: return@withTransaction LossResult.NotFound
        val available = if (p.isWeighed) p.stockKg else p.stock.toDouble()
        StockLossRules.check(quantity, available, reason, note, p.isWeighed)?.let { return@withTransaction LossResult.Refused(it) }
        val cost = FifoCosting.total(batches.consume(productId, quantity))
        val id = control.insertLoss(StockLoss(
            productId = productId, productName = p.name, quantity = quantity, reason = reason.code, note = note.trim().take(200),
            unitCost = if (quantity > 0) Math.round(cost / quantity * 10000.0) / 10000.0 else 0.0, costValue = cost,
            at = System.currentTimeMillis(), recordedBy = by, reviewed = false, reviewedBy = "", reviewedAt = 0L
        ))
        db.tagStock(reason.movement, id) {
            if (p.isWeighed) products.decrementStockKg(productId, quantity) else products.decrementStock(productId, quantity.roundToInt())
        }
        LossResult.Ok(id, cost)
    }

    /** Batches past their expiry date that still hold stock, per product, for the "write off expired" list. */
    suspend fun expiredStock(now: Long = System.currentTimeMillis()): List<ExpiredStock> =
        db.batchDao().expiredBatches(now).groupBy { it.productId }.mapNotNull { (pid, list) ->
            val p = products.getProductById(pid) ?: return@mapNotNull null
            val have = if (p.isWeighed) p.stockKg else p.stock.toDouble()
            val qty = minOf(list.sumOf { it.remaining }, have)
            if (qty <= 0.0) null else ExpiredStock(pid, p.name, qty, list.sumOf { it.remaining * it.unitCost })
        }.sortedByDescending { it.value }

    /** Writes off every expired batch in one go; returns how many products were written off. */
    suspend fun writeOffExpired(by: String, now: Long = System.currentTimeMillis()): Int = db.withTransaction {
        var done = 0
        for (b in db.batchDao().expiredBatches(now).groupBy { it.productId }.values) {
            val pid = b.first().productId
            val p = products.getProductById(pid) ?: continue
            val have = if (p.isWeighed) p.stockKg else p.stock.toDouble()
            var left = minOf(b.sumOf { it.remaining }, have)
            if (!p.isWeighed) left = Math.floor(left)
            if (left <= 0.0) continue
            var value = 0.0
            for (batch in b) {
                if (left <= 0.0) break
                val take = minOf(batch.remaining, left)
                db.batchDao().consume(batch.id, take)
                value += take * batch.unitCost
                left -= take
            }
            val qty = (minOf(b.sumOf { it.remaining }, have)).let { if (p.isWeighed) it else Math.floor(it) }
            val cost = Math.round(value * 100.0) / 100.0
            val id = control.insertLoss(StockLoss(
                productId = pid, productName = p.name, quantity = qty, reason = LossReason.EXPIRED.code, note = "Past its expiry date",
                unitCost = if (qty > 0) Math.round(cost / qty * 10000.0) / 10000.0 else 0.0, costValue = cost,
                at = now, recordedBy = by, reviewed = false, reviewedBy = "", reviewedAt = 0L
            ))
            db.tagStock(LossReason.EXPIRED.movement, id) {
                if (p.isWeighed) products.decrementStockKg(pid, qty) else products.decrementStock(pid, qty.roundToInt())
            }
            done++
        }
        done
    }

    suspend fun review(id: Long, by: String): Boolean = control.markLossReviewed(id, by, System.currentTimeMillis()) > 0
    suspend fun reviewAll(by: String): Int = control.markAllLossesReviewed(by, System.currentTimeMillis())
}

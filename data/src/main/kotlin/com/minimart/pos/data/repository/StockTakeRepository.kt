package com.minimart.pos.data.repository

import androidx.room.withTransaction
import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.entity.StockCount
import com.minimart.pos.data.entity.StockCountLine
import com.minimart.pos.data.entity.StockMovement
import com.minimart.pos.util.StockTakeRules
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

enum class CountError { NOT_FOUND, NOT_OPEN, NOT_WAITING, BAD_COUNT, NO_LINES, NAME_NEEDED }

sealed class CountResult {
    data class Ok(val id: Long = 0) : CountResult()
    data class Refused(val error: CountError) : CountResult()
}

/**
 * Stock takes. Anyone can count; the counts wait in a session until an owner or manager approves them, and only then
 * does stock change (each approved difference becomes a COUNT line in the stock history).
 *
 * A line remembers what the books said when it was counted, and approval applies *counted minus that figure*, so
 * sales made while the shelves were being counted are kept rather than overwritten.
 */
@Singleton
class StockTakeRepository @Inject constructor(
    private val db: AppDatabase,
    private val batches: BatchRepository
) {
    private val dao get() = db.stockControlDao()
    private val products get() = db.productDao()

    fun counts() = dao.counts()
    fun observeCount(id: Long) = dao.observeCount(id)
    fun lines(countId: Long) = dao.lines(countId)

    suspend fun start(name: String, by: String): CountResult {
        val n = name.trim().take(60)
        if (n.isEmpty()) return CountResult.Refused(CountError.NAME_NEEDED)
        val id = dao.insertCount(StockCount(name = n, status = StockCount.Status.OPEN, createdAt = System.currentTimeMillis(), createdBy = by,
            submittedAt = 0L, decidedAt = 0L, decidedBy = "", note = ""))
        return CountResult.Ok(id)
    }

    /** Records what was found on the shelf for one product. Counting the same product again replaces the earlier count. */
    suspend fun countProduct(countId: Long, productId: Long, counted: Double): CountResult = db.withTransaction {
        val c = dao.getCount(countId) ?: return@withTransaction CountResult.Refused(CountError.NOT_FOUND)
        if (c.status != StockCount.Status.OPEN) return@withTransaction CountResult.Refused(CountError.NOT_OPEN)
        val p = products.getProductById(productId) ?: return@withTransaction CountResult.Refused(CountError.NOT_FOUND)
        if (!StockTakeRules.validCount(counted, p.isWeighed)) return@withTransaction CountResult.Refused(CountError.BAD_COUNT)
        val existing = dao.lineFor(countId, productId)
        dao.upsertLine(StockCountLine(
            id = existing?.id ?: 0, countId = countId, productId = productId, productName = p.name,
            expected = if (p.isWeighed) p.stockKg else p.stock.toDouble(), counted = counted,
            unitCost = p.costPrice, weighed = p.isWeighed, countedAt = System.currentTimeMillis()
        ))
        CountResult.Ok(countId)
    }

    suspend fun removeLine(lineId: Long): Boolean = dao.deleteLine(lineId) > 0

    /** Sends the count for approval. Counting stops; nothing changes in stock yet. */
    suspend fun submit(countId: Long, by: String): CountResult = db.withTransaction {
        if (dao.getCount(countId) == null) return@withTransaction CountResult.Refused(CountError.NOT_FOUND)
        if (dao.linesOnce(countId).isEmpty()) return@withTransaction CountResult.Refused(CountError.NO_LINES)
        val moved = dao.moveCount(countId, StockCount.Status.OPEN, StockCount.Status.SUBMITTED, System.currentTimeMillis(), by, "")
        if (moved == 0) CountResult.Refused(CountError.NOT_OPEN) else CountResult.Ok(countId)
    }

    /** Back to counting, for a recount (an owner or manager asks for one before approving). */
    suspend fun reopen(countId: Long, by: String, note: String): CountResult {
        val moved = dao.moveCount(countId, StockCount.Status.SUBMITTED, StockCount.Status.OPEN, System.currentTimeMillis(), by, note.trim().take(200))
        return if (moved == 0) CountResult.Refused(CountError.NOT_WAITING) else CountResult.Ok(countId)
    }

    suspend fun cancel(countId: Long, by: String): CountResult {
        val moved = dao.moveCount(countId, StockCount.Status.OPEN, StockCount.Status.CANCELLED, System.currentTimeMillis(), by, "")
        return if (moved == 0) CountResult.Refused(CountError.NOT_OPEN) else CountResult.Ok(countId)
    }

    suspend fun reject(countId: Long, by: String, note: String): CountResult {
        val moved = dao.moveCount(countId, StockCount.Status.SUBMITTED, StockCount.Status.REJECTED, System.currentTimeMillis(), by, note.trim().take(200))
        return if (moved == 0) CountResult.Refused(CountError.NOT_WAITING) else CountResult.Ok(countId)
    }

    /** Approves the count and applies every difference to stock, in one transaction. Returns the number of products changed. */
    suspend fun approve(countId: Long, by: String): Int = db.withTransaction {
        val now = System.currentTimeMillis()
        val moved = dao.moveCount(countId, StockCount.Status.SUBMITTED, StockCount.Status.APPROVED, now, by, "")
        if (moved == 0) return@withTransaction -1
        var changed = 0
        db.tagStock(StockMovement.Reasons.COUNT, countId) {
            for (line in dao.linesOnce(countId)) {
                val delta = StockTakeRules.adjustment(com.minimart.pos.util.CountLine(line.productName, line.expected, line.counted, line.unitCost, line.weighed))
                if (Math.abs(delta) < 1e-9) continue
                val p = products.getProductById(line.productId) ?: continue
                if (delta > 0) {
                    if (p.isWeighed) products.incrementStockKg(p.id, delta) else products.incrementStock(p.id, delta.roundToInt())
                    batches.addBatch(p.id, delta, line.unitCost, "Stock count #$countId")
                } else {
                    val take = -delta
                    // Stock may have fallen since the count was entered; never go below zero.
                    if (p.isWeighed) products.decrementStockKg(p.id, take) else products.decrementStockClamped(p.id, take.roundToInt())
                    batches.consume(p.id, take)
                }
                changed++
            }
        }
        changed
    }
}

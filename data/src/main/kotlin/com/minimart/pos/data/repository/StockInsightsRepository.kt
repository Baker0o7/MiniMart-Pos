package com.minimart.pos.data.repository

import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.util.MoveLine
import com.minimart.pos.util.MovementRow
import com.minimart.pos.util.PricePoint
import com.minimart.pos.util.ProductRecon
import com.minimart.pos.util.StockFacts
import com.minimart.pos.util.StockInsight
import com.minimart.pos.util.StockIntelligence
import com.minimart.pos.util.StockReconciliation
import com.minimart.pos.util.TrailInput
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Gathers what the supplier price, reconciliation and intelligence screens need and hands it to the pure rules in
 * :core. Reads only; nothing here changes stock.
 */
@Singleton
class StockInsightsRepository @Inject constructor(private val db: AppDatabase) {
    private companion object { const val DAY = 24L * 60 * 60 * 1000; const val SOON_DAYS = 14 }

    /** Every priced delivery, oldest first. */
    suspend fun pricePoints(): List<PricePoint> = db.purchasingDao().supplierPriceRows().map {
        PricePoint(it.supplierId, it.supplierName, it.productId, it.productName, it.unitCost, it.quantity, it.at)
    }

    /** Every stock change since [since] across all products, with the product name, for the movement ledger. */
    suspend fun movements(since: Long): List<MovementRow> {
        val products = db.productDao().getAllIncludingInactive().associateBy { it.id }
        return db.stockMovementDao().since(since).map {
            val p = products[it.productId]
            MovementRow(it.at, p?.name ?: "#${it.productId}", it.delta, it.reason, it.stockAfter, p?.isWeighed ?: false)
        }
    }

    /**
     * Reconciles every product that has stock history. Products with no history yet are left out: with nothing
     * recorded there is nothing to compare. Sales are counted from the day the history began.
     */
    suspend fun reconcile(): List<ProductRecon> {
        val first = db.stockMovementDao().firstMovementAt() ?: return emptyList()
        val sold = db.saleDao().soldQtySince(first).associate { it.productId to it.qty }
        // One query for the whole history instead of one per product (hundreds of queries on a big shop). Same order as allFor: by time, then id.
        val byProduct = db.stockMovementDao().since(0L).groupBy { it.productId }
        val inputs = db.productDao().getAllIncludingInactive().mapNotNull { p ->
            val moves = byProduct[p.id].orEmpty()
            if (moves.isEmpty()) return@mapNotNull null
            TrailInput(
                p.id, p.name, p.isWeighed, p.costPrice,
                if (p.isWeighed) p.stockKg else p.stock.toDouble(),
                moves.map { MoveLine(it.at, it.delta, it.reason, it.stockAfter) },
                sold[p.id] ?: 0.0
            )
        }
        return StockReconciliation.reconcileAll(inputs)
    }

    /** The inventory dashboard rows for every active product. */
    suspend fun intelligence(now: Long = System.currentTimeMillis()): List<StockInsight> {
        val sales30 = db.saleDao().soldBetween(now - 30 * DAY, now).associate { it.productId to it.qty }
        val sales90 = db.saleDao().soldBetween(now - 90 * DAY, now).associate { it.productId to it.qty }
        val last = db.saleDao().lastSoldNow().associate { it.productId to it.lastSoldAt }
        val expiry = db.batchDao().expirySummary(now, now + SOON_DAYS * DAY).associateBy { it.productId }
        val facts = db.productDao().getAllIncludingInactive().filter { it.isActive }.map { p ->
            StockFacts(
                p.id, p.name, p.category.ifBlank { "General" },
                if (p.isWeighed) p.stockKg else p.stock.toDouble(),
                p.costPrice, p.price,
                sales30[p.id] ?: 0.0, sales90[p.id] ?: 0.0, last[p.id] ?: 0L, p.createdAt,
                p.lowStockThreshold.toDouble(), p.reorderQuantity,
                expiry[p.id]?.expiredQty ?: 0.0, expiry[p.id]?.soonQty ?: 0.0
            )
        }
        return StockIntelligence.analyseAll(facts, now)
    }
}

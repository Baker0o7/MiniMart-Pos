package com.minimart.pos.data.repository

import androidx.room.withTransaction
import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.entity.Product
import com.minimart.pos.util.CsvParse
import com.minimart.pos.util.ImportedProduct
import com.minimart.pos.util.ProductCsv
import com.minimart.pos.util.ProductLine
import javax.inject.Inject
import javax.inject.Singleton

/** What an import would do, worked out before anything is saved. */
data class ImportPreview(val parse: CsvParse, val create: List<ImportedProduct>, val update: List<ImportedProduct>)

data class ImportOutcome(val created: Int, val updated: Int)

/**
 * Loads products from a CSV. New products get their opening stock (and a cost layer for FIFO). Products already in the
 * shop are matched by barcode and have their details and prices updated, but their stock is left alone, because stock
 * should change through sales, receiving or a stock take where it is logged.
 */
@Singleton
class ProductImportRepository @Inject constructor(private val db: AppDatabase, private val batches: BatchRepository) {

    suspend fun preview(text: String): ImportPreview {
        val parse = ProductCsv.parse(text)
        val dao = db.productDao()
        val (update, create) = parse.products.partition { p -> p.barcode.isNotEmpty() && dao.getProductByBarcode(p.barcode) != null }
        return ImportPreview(parse, create, update)
    }

    suspend fun apply(preview: ImportPreview, now: Long = System.currentTimeMillis()): ImportOutcome = db.withTransaction {
        val dao = db.productDao()
        var created = 0; var updated = 0
        for (p in preview.update) {
            val old = dao.getProductByBarcode(p.barcode) ?: continue
            dao.updateProduct(old.copy(
                name = p.name, costPrice = p.cost, category = p.category, unit = p.unit, lowStockThreshold = p.lowStock,
                supplierName = p.supplier.ifBlank { old.supplierName }, reorderQuantity = p.reorderQty,
                expiryDate = if (p.expiry > 0) p.expiry else old.expiryDate,
                maxStock = p.maxStock ?: old.maxStock, isFavorite = p.pinned ?: old.isFavorite,
                price = if (old.isWeighed) old.price else p.price, pricePerKg = if (old.isWeighed) p.price else old.pricePerKg,
                updatedAt = now
            ))
            updated++
        }
        for (p in preview.create) {
            val barcode = p.barcode.ifEmpty { "IMP-$now-${p.row}" }
            dao.releaseDeletedBarcode(barcode)
            if (dao.getAnyByBarcode(barcode) != null) continue   // taken since the preview
            val id = dao.insertProduct(Product(
                barcode = barcode, name = p.name, price = p.price, costPrice = p.cost,
                stock = p.stock.toInt(), stockKg = if (p.weighed) p.stock else 0.0, isWeighed = p.weighed, pricePerKg = if (p.weighed) p.price else 0.0,
                lowStockThreshold = p.lowStock, category = p.category, unit = p.unit, supplierName = p.supplier,
                reorderQuantity = p.reorderQty, expiryDate = p.expiry, maxStock = p.maxStock ?: 0, isFavorite = p.pinned ?: false,
                createdAt = now, updatedAt = now
            ))
            if (p.stock > 0.0) batches.recordManualChange(id, p.stock, p.cost, "Imported")
            created++
        }
        ImportOutcome(created, updated)
    }

    /** Every active product as CSV lines, in name order. */
    suspend fun exportLines(): List<ProductLine> = db.productDao().getAllIncludingInactive().filter { it.isActive }.sortedBy { it.name.lowercase() }.map {
        ProductLine(it.barcode, it.name, if (it.isWeighed) it.pricePerKg else it.price, it.costPrice, if (it.isWeighed) it.stockKg else it.stock.toDouble(),
            it.category, it.unit, it.lowStockThreshold, it.supplierName, it.reorderQuantity, it.expiryDate, it.isWeighed, it.maxStock, it.isFavorite)
    }
}

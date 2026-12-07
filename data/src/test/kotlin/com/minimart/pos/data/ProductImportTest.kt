package com.minimart.pos.data

import com.minimart.pos.data.repository.BatchRepository
import com.minimart.pos.data.repository.ProductImportRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ProductImportTest : DbTestBase() {
    private fun repo() = ProductImportRepository(db, BatchRepository(db.batchDao(), db.productDao()))

    @Test fun newProductsAreCreatedWithStockAndACostLayer() = runBlocking {
        val r = repo(); val prev = r.preview("barcode,name,price,cost,stock\n111111,Sugar,180,150,40\n,Salt,50,30,10\n")
        assertEquals(2, prev.create.size); assertTrue(prev.update.isEmpty())
        val out = r.apply(prev)
        assertEquals(2, out.created)
        val sugar = db.productDao().getProductByBarcode("111111")!!
        assertEquals(40, sugar.stock)
        assertEquals(40.0, db.batchDao().openBatches(sugar.id).sumOf { it.remaining }, 1e-9)
        assertEquals(2, db.productDao().getAllIncludingInactive().size)
    }

    @Test fun existingProductsAreUpdatedByBarcodeAndKeepTheirStock() = runBlocking {
        val r = repo(); r.apply(r.preview("barcode,name,price,cost,stock\n111111,Sugar,180,150,40\n"))
        val prev = r.preview("barcode,name,price,cost,stock\n111111,Sugar 1kg,200,160,999\n")
        assertEquals(1, prev.update.size); assertTrue(prev.create.isEmpty())
        val out = r.apply(prev)
        assertEquals(1, out.updated)
        val p = db.productDao().getProductByBarcode("111111")!!
        assertEquals("Sugar 1kg", p.name); assertEquals(200.0, p.price, 0.0); assertEquals(40, p.stock)
    }

    @Test fun badRowsAreReportedAndNothingElseIsLost() = runBlocking {
        val r = repo(); val prev = r.preview("name,price\nGood,10\nBad,abc\n")
        assertEquals(1, prev.parse.problems.size)
        assertEquals(1, r.apply(prev).created)
    }

    @Test fun exportListsActiveProductsAndRoundTrips() = runBlocking {
        val r = repo(); r.apply(r.preview("barcode,name,price,cost,stock,weighed\n111111,Sugar,180,150,40,no\n222222,Rice,150,120,7.5,yes\n"))
        val lines = r.exportLines()
        assertEquals(listOf("Rice", "Sugar"), lines.map { it.name }); assertEquals(7.5, lines[0].stock, 0.0)
        val csv = com.minimart.pos.util.ProductCsv.export(lines)
        assertTrue(r.preview(csv).update.size == 2)
    }

    @Test fun maxStockAndPinningAreImportedAndLeftAloneWhenTheColumnIsMissing() = runBlocking {
        val r = repo()
        r.apply(r.preview("barcode,name,price,low_stock,max_stock,pinned\n111111,Sugar,180,5,50,yes\n"))
        val dao = db.productDao()
        assertEquals(50, dao.getProductByBarcode("111111")!!.maxStock); assertTrue(dao.getProductByBarcode("111111")!!.isFavorite)
        r.apply(r.preview("barcode,name,price\n111111,Sugar,190\n"))        // no such columns: keep what is there
        assertEquals(50, dao.getProductByBarcode("111111")!!.maxStock); assertTrue(dao.getProductByBarcode("111111")!!.isFavorite)
        r.apply(r.preview("barcode,name,price,max_stock,pinned\n111111,Sugar,190,0,no\n"))
        assertEquals(0, dao.getProductByBarcode("111111")!!.maxStock); assertFalse(dao.getProductByBarcode("111111")!!.isFavorite)
        val line = r.exportLines().single(); assertEquals(0, line.maxStock)
    }
}

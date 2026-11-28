package com.minimart.pos.data

import androidx.room.withTransaction
import com.minimart.pos.data.entity.Product
import com.minimart.pos.data.entity.StockMovement
import com.minimart.pos.data.repository.tagStock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StockMovementTest : DbTestBase() {
    private fun product(stock: Int = 10, weighed: Boolean = false, kg: Double = 0.0) = runBlocking {
        db.productDao().insertProduct(Product(barcode = "p${System.nanoTime()}", name = "Item", price = 10.0, stock = stock, isWeighed = weighed, stockKg = kg))
    }
    private fun moves(id: Long) = runBlocking { db.stockMovementDao().allFor(id) }

    @Test fun aNewProductWithStockStartsItsHistory() {
        val id = product(stock = 12)
        val m = moves(id).single()
        assertEquals(12.0, m.delta, 0.0); assertEquals(12.0, m.stockAfter, 0.0); assertEquals(StockMovement.Reasons.NEW_PRODUCT, m.reason)
    }

    @Test fun anUntaggedChangeIsRecordedAsOther() = runBlocking {
        val id = product(10)
        db.productDao().decrementStock(id, 3)
        val m = moves(id).last()
        assertEquals(-3.0, m.delta, 0.0); assertEquals(7.0, m.stockAfter, 0.0); assertEquals(StockMovement.Reasons.OTHER, m.reason)
    }

    @Test fun aTaggedChangeCarriesItsReasonAndReference() = runBlocking {
        val id = product(10)
        db.tagStock(StockMovement.Reasons.SALE, 55L) { db.productDao().decrementStock(id, 2) }
        val m = moves(id).last()
        assertEquals(StockMovement.Reasons.SALE, m.reason); assertEquals(55L, m.ref); assertEquals(-2.0, m.delta, 0.0)
        // the label is cleared afterwards: the next change is unexplained again
        db.productDao().incrementStock(id, 1)
        assertEquals(StockMovement.Reasons.OTHER, moves(id).last().reason)
    }

    @Test fun aRolledBackChangeLeavesNoHistory() = runBlocking {
        val id = product(10)
        runCatching {
            db.withTransaction {
                db.tagStock(StockMovement.Reasons.SALE, 1L) { db.productDao().decrementStock(id, 4) }
                throw IllegalStateException("boom")
            }
        }
        assertEquals(1, moves(id).size)   // only the starting line
        assertEquals(10, db.productDao().getProductById(id)!!.stock)
    }

    @Test fun weighedProductsAreTrackedInKilograms() = runBlocking {
        val id = product(stock = 0, weighed = true, kg = 5.5)
        db.productDao().decrementStockKg(id, 1.25)
        val m = moves(id).last()
        assertEquals(-1.25, m.delta, 1e-9); assertEquals(4.25, m.stockAfter, 1e-9)
    }

    @Test fun anUnchangedStockWritesNothing() = runBlocking {
        val id = product(10)
        db.productDao().incrementStock(id, 0)
        assertEquals(1, moves(id).size)
    }

    @Test fun everyMovementChainsOntoThePreviousOne() = runBlocking {
        val id = product(10)
        db.tagStock(StockMovement.Reasons.SALE, 1) { db.productDao().decrementStock(id, 4) }
        db.tagStock(StockMovement.Reasons.RECEIVE, 2) { db.productDao().incrementStock(id, 20) }
        val list = moves(id)
        list.zipWithNext().forEach { (a, b) -> assertEquals(a.stockAfter, b.stockAfter - b.delta, 1e-9) }
        assertEquals(26.0, list.last().stockAfter, 0.0)
    }
}

class Migration23To24Test : DbTestBase() {
    @Test fun addsTheTablesWritesOpeningLinesAndRunsTwice() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx).name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(23) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE products (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, stock INTEGER NOT NULL, stockKg REAL NOT NULL, isWeighed INTEGER NOT NULL)")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, o: Int, n: Int) {}
                }).build())
        val sdb = helper.writableDatabase
        sdb.execSQL("INSERT INTO products (stock, stockKg, isWeighed) VALUES (7, 0, 0), (0, 0, 0), (0, 12.5, 1)")
        com.minimart.pos.data.db.AppMigrations.MIGRATION_23_24.migrate(sdb)
        com.minimart.pos.data.db.AppMigrations.MIGRATION_23_24.migrate(sdb)   // again: nothing doubles
        sdb.query("SELECT productId, delta, reason, stockAfter FROM stock_movements ORDER BY productId").use { c ->
            assertEquals(2, c.count)
            c.moveToFirst(); assertEquals(7.0, c.getDouble(1), 0.0); assertEquals("OPENING", c.getString(2))
            c.moveToNext(); assertEquals(12.5, c.getDouble(3), 0.0)
        }
        helper.close()
    }
}

class StockControlTest : DbTestBase() {
    private val batches get() = com.minimart.pos.data.repository.BatchRepository(db.batchDao(), db.productDao())
    private val losses get() = com.minimart.pos.data.repository.StockLossRepository(db, batches)
    private val takes get() = com.minimart.pos.data.repository.StockTakeRepository(db, batches)

    private fun product(stock: Int, cost: Double = 10.0, weighed: Boolean = false, kg: Double = 0.0) = runBlocking {
        val id = db.productDao().insertProduct(Product(barcode = "p${System.nanoTime()}", name = "Item", price = 20.0, costPrice = cost, stock = stock, isWeighed = weighed, stockKg = kg))
        if (stock > 0) batches.addBatch(id, stock.toDouble(), cost, "Opening")
        if (kg > 0) batches.addBatch(id, kg, cost, "Opening")
        id
    }
    private fun stock(id: Long) = runBlocking { db.productDao().getProductById(id)!!.stock }
    private fun last(id: Long) = runBlocking { db.stockMovementDao().allFor(id).last() }

    @Test fun aLossLowersStockCostsTheOldestBatchAndKeepsItsReason() = runBlocking {
        val id = product(10, cost = 12.0)
        val r = losses.record(id, 3.0, com.minimart.pos.util.LossReason.DAMAGED, "", "cashier")
        assertTrue(r is com.minimart.pos.data.repository.LossResult.Ok)
        assertEquals(36.0, (r as com.minimart.pos.data.repository.LossResult.Ok).costValue, 1e-9)
        assertEquals(7, stock(id))
        assertEquals("LOSS_DAMAGED", last(id).reason)
        assertEquals(r.id, last(id).ref)
        assertEquals(7.0, db.batchDao().openBatches(id).sumOf { it.remaining }, 1e-9)
    }

    @Test fun refusedLossesChangeNothing() = runBlocking {
        val id = product(5)
        assertTrue(losses.record(id, 6.0, com.minimart.pos.util.LossReason.WASTAGE, "", "x") is com.minimart.pos.data.repository.LossResult.Refused)
        assertTrue(losses.record(id, 1.0, com.minimart.pos.util.LossReason.THEFT, "", "x") is com.minimart.pos.data.repository.LossResult.Refused)
        assertTrue(losses.record(999L, 1.0, com.minimart.pos.util.LossReason.WASTAGE, "", "x") is com.minimart.pos.data.repository.LossResult.NotFound)
        assertEquals(5, stock(id))
    }

    @Test fun expiredBatchesAreFoundAndWrittenOff() = runBlocking {
        val id = product(0)
        batches.addBatch(id, 6.0, 5.0, "PO", expiryDate = 1_000L)       // long expired
        batches.addBatch(id, 4.0, 7.0, "PO", expiryDate = 0L)           // no expiry
        db.productDao().incrementStock(id, 10)
        val found = losses.expiredStock(now = 5_000L)
        assertEquals(1, found.size); assertEquals(6.0, found[0].quantity, 0.0); assertEquals(30.0, found[0].value, 1e-9)
        assertEquals(1, losses.writeOffExpired("owner", now = 5_000L))
        assertEquals(4, stock(id))
        assertEquals("LOSS_EXPIRED", last(id).reason)
        assertEquals(0, losses.writeOffExpired("owner", now = 5_000L))   // nothing left to write off
    }

    @Test fun reviewingALossIsOneWay() = runBlocking {
        val id = product(5)
        losses.record(id, 1.0, com.minimart.pos.util.LossReason.WASTAGE, "", "x")
        val lossId = last(id).ref
        assertTrue(losses.review(lossId, "owner"))
        assertFalse(losses.review(lossId, "owner"))
    }

    @Test fun aCountChangesNothingUntilItIsApproved() = runBlocking {
        val id = product(10)
        val c = (takes.start("Aisle 1", "cashier") as com.minimart.pos.data.repository.CountResult.Ok).id
        takes.countProduct(c, id, 7.0)
        assertEquals(10, stock(id))
        takes.submit(c, "cashier")
        assertEquals(10, stock(id))
        assertEquals(1, takes.approve(c, "owner"))
        assertEquals(7, stock(id))
        assertEquals("COUNT", last(id).reason); assertEquals(c, last(id).ref)
        assertEquals(7.0, db.batchDao().openBatches(id).sumOf { it.remaining }, 1e-9)
    }

    @Test fun salesMadeWhileCountingAreKept() = runBlocking {
        val id = product(10)
        val c = (takes.start("Aisle 1", "a") as com.minimart.pos.data.repository.CountResult.Ok).id
        takes.countProduct(c, id, 8.0)                  // books said 10, shelf had 8 (2 missing)
        db.productDao().decrementStock(id, 3)           // 3 sold afterwards: stock now 7
        takes.submit(c, "a"); takes.approve(c, "owner")
        assertEquals(5, stock(id))                       // 7 - 2, not "8"
    }

    @Test fun anApprovedCountCanAddStockAndNeverGoesBelowZero() = runBlocking {
        val up = product(2); val down = product(5)
        val c = (takes.start("All", "a") as com.minimart.pos.data.repository.CountResult.Ok).id
        takes.countProduct(c, up, 6.0); takes.countProduct(c, down, 0.0)
        db.productDao().decrementStock(down, 4)         // only 1 left by approval time
        takes.submit(c, "a"); assertEquals(2, takes.approve(c, "owner"))
        assertEquals(6, stock(up)); assertEquals(0, stock(down))
        assertEquals(6.0, db.batchDao().openBatches(up).sumOf { it.remaining }, 1e-9)   // opening 2 + counted-in 4
    }

    @Test fun approvalHappensOnceAndOnlyAfterSubmitting() = runBlocking {
        val id = product(10)
        val c = (takes.start("x", "a") as com.minimart.pos.data.repository.CountResult.Ok).id
        takes.countProduct(c, id, 5.0)
        assertEquals(-1, takes.approve(c, "owner"))          // still open
        takes.submit(c, "a")
        assertEquals(1, takes.approve(c, "owner"))
        assertEquals(-1, takes.approve(c, "owner"))          // second tap does nothing
        assertEquals(5, stock(id))
    }

    @Test fun aRejectedCountLeavesStockAlone() = runBlocking {
        val id = product(10)
        val c = (takes.start("x", "a") as com.minimart.pos.data.repository.CountResult.Ok).id
        takes.countProduct(c, id, 1.0); takes.submit(c, "a")
        assertTrue(takes.reject(c, "owner", "recount please") is com.minimart.pos.data.repository.CountResult.Ok)
        assertEquals(-1, takes.approve(c, "owner"))
        assertEquals(10, stock(id))
    }

    @Test fun badCountsAndClosedSessionsAreRefused() = runBlocking {
        val id = product(10)
        val c = (takes.start("x", "a") as com.minimart.pos.data.repository.CountResult.Ok).id
        assertTrue(takes.countProduct(c, id, -1.0) is com.minimart.pos.data.repository.CountResult.Refused)
        assertTrue(takes.countProduct(c, id, 2.5) is com.minimart.pos.data.repository.CountResult.Refused)
        assertTrue(takes.submit(c, "a") is com.minimart.pos.data.repository.CountResult.Refused)   // no lines yet
        assertTrue(takes.start("  ", "a") is com.minimart.pos.data.repository.CountResult.Refused)
        takes.countProduct(c, id, 4.0); takes.submit(c, "a")
        assertTrue(takes.countProduct(c, id, 3.0) is com.minimart.pos.data.repository.CountResult.Refused)
    }

    @Test fun recountingReplacesTheEarlierCountAndReopenAllowsIt() = runBlocking {
        val id = product(10)
        val c = (takes.start("x", "a") as com.minimart.pos.data.repository.CountResult.Ok).id
        takes.countProduct(c, id, 5.0); takes.countProduct(c, id, 9.0)
        assertEquals(1, db.stockControlDao().linesOnce(c).size)
        takes.submit(c, "a"); takes.reopen(c, "owner", "check again")
        assertTrue(takes.countProduct(c, id, 8.0) is com.minimart.pos.data.repository.CountResult.Ok)
        assertEquals(8.0, db.stockControlDao().linesOnce(c).single().counted, 0.0)
    }

    @Test fun weighedProductsAreCountedInKilograms() = runBlocking {
        val id = product(0, weighed = true, kg = 10.0)
        val c = (takes.start("x", "a") as com.minimart.pos.data.repository.CountResult.Ok).id
        takes.countProduct(c, id, 8.5); takes.submit(c, "a"); takes.approve(c, "owner")
        assertEquals(8.5, db.productDao().getProductById(id)!!.stockKg, 1e-9)
    }
}

class Migration24To25Test : DbTestBase() {
    @Test fun addsTheTablesAndRunsTwice() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx).name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(24) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build())
        val sdb = helper.writableDatabase
        com.minimart.pos.data.db.AppMigrations.MIGRATION_24_25.migrate(sdb)
        com.minimart.pos.data.db.AppMigrations.MIGRATION_24_25.migrate(sdb)
        listOf("stock_losses", "stock_counts", "stock_count_lines").forEach { t ->
            sdb.query("SELECT COUNT(*) FROM `$t`").use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)) }
        }
        helper.close()
    }
}

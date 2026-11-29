package com.minimart.pos.data

import com.minimart.pos.data.entity.Product
import com.minimart.pos.data.entity.StockMovement
import com.minimart.pos.data.repository.StockInsightsRepository
import com.minimart.pos.data.repository.tagStock
import com.minimart.pos.util.ReconStatus
import com.minimart.pos.util.StockFlag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StockInsightsRepositoryTest : DbTestBase() {
    private fun repo() = StockInsightsRepository(db)
    private fun product(name: String, stock: Int, cost: Double = 10.0, added: Long = System.currentTimeMillis()) = runBlocking {
        db.productDao().insertProduct(Product(barcode = "b-$name-${System.nanoTime()}", name = name, price = 20.0, costPrice = cost, stock = stock, createdAt = added))
    }

    @Test fun anUntaggedStockChangeShowsAsUnexplained() = runBlocking {
        val id = product("Soda", 10)
        db.tagStock(StockMovement.Reasons.RECEIVE, 1) { db.productDao().incrementStock(id, 5) }
        db.productDao().decrementStock(id, 4)          // nobody said why
        val r = repo().reconcile().single { it.productId == id }
        assertEquals(ReconStatus.UNEXPLAINED, r.status)
        assertEquals(-4.0, r.unexplained, 1e-9)
        assertEquals(5.0, r.byReason.getValue(StockMovement.Reasons.RECEIVE), 1e-9)
    }

    @Test fun aProductWithOnlyTaggedChangesIsOk() = runBlocking {
        val id = product("Milk", 10)
        db.tagStock(StockMovement.Reasons.RECEIVE, 1) { db.productDao().incrementStock(id, 5) }
        assertEquals(ReconStatus.OK, repo().reconcile().single { it.productId == id }.status)
    }

    @Test fun anOldProductThatNeverSoldIsDeadStock() = runBlocking {
        val old = System.currentTimeMillis() - 200L * 24 * 60 * 60 * 1000
        val id = product("Dusty", 10, added = old)
        val i = repo().intelligence().single { it.facts.productId == id }
        assertTrue(StockFlag.DEAD in i.flags)
        assertEquals(10000L, i.stockValue.cents)
    }

    @Test fun noPriceHistoryWithoutDeliveries() = runBlocking {
        assertTrue(repo().pricePoints().isEmpty())
    }
}

class MoneyReportsRepositoryTest : DbTestBase() {
    private fun repo() = com.minimart.pos.data.repository.MoneyReportsRepository(db)

    @Test fun supplierOwesReceivedGoodsMinusPaymentsAndPaymentsGetADatedRow() = runBlocking {
        val sup = db.purchasingDao().insertSupplier(com.minimart.pos.data.entity.Supplier(name = "Bidco"))
        val po = db.purchasingDao().insertOrder(com.minimart.pos.data.entity.PurchaseOrder(supplierId = sup, status = com.minimart.pos.data.entity.PurchaseOrderStatus.RECEIVED, receivedAt = 1000L))
        db.purchasingDao().insertItems(listOf(com.minimart.pos.data.entity.PurchaseOrderItem(poId = po, productId = 1, productName = "Oil", quantity = 10.0, receivedQty = 10.0, unitCost = 50.0)))
        assertEquals(50000L, repo().balances().single().owed.cents)

        com.minimart.pos.data.repository.PurchasingRepository(db.purchasingDao(), db.productDao(), com.minimart.pos.data.repository.BatchRepository(db.batchDao(), db.productDao()), db).recordPayment(po, 200.0, "amina")
        val acct = repo().account(sup)!!
        assertEquals(30000L, acct.owed.cents)
        assertEquals(30000L, acct.lines.last().balance.cents)
        assertEquals(1, db.supplierPaymentDao().forSupplier(sup).size)
    }

    @Test fun cashFlowCountsSalesExpensesAndSupplierPayments() = runBlocking {
        db.expenseDao().insertExpense(com.minimart.pos.data.entity.Expense(title = "Rent", amount = 400.0, category = com.minimart.pos.data.entity.ExpenseCategory.RENT))
        val r = repo().cashFlow(0L, Long.MAX_VALUE)
        assertEquals(40000L, r.expenses.cents)
        assertEquals(-40000L, r.net.cents)
    }
}

class Migration25To26Test : DbTestBase() {
    @Test fun addsThePaymentsTableAndRunsTwice() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx).name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(25) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build())
        val sdb = helper.writableDatabase
        com.minimart.pos.data.db.AppMigrations.MIGRATION_25_26.migrate(sdb)
        com.minimart.pos.data.db.AppMigrations.MIGRATION_25_26.migrate(sdb)
        sdb.query("SELECT COUNT(*) FROM `supplier_payments`").use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)) }
        helper.close()
    }
}

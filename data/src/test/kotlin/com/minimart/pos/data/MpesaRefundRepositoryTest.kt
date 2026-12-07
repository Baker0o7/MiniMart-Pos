package com.minimart.pos.data

import com.minimart.pos.data.entity.*
import com.minimart.pos.data.repository.MpesaRefundRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MpesaRefundRepositoryTest : DbTestBase() {
    private val repo get() = MpesaRefundRepository(db)

    private fun sale(receipt: String, status: SaleStatus, method: PaymentMethod, ref: String?, total: Double = 100.0, cash: Double = 0.0) = runBlocking {
        val who = db.userDao().insertUser(User(username = "u$receipt", pinHash = "x", displayName = "U"))
        db.saleDao().insertSale(Sale(receiptNumber = receipt, subtotal = total, taxAmount = 0.0, discountAmount = 0.0, totalAmount = total,
            amountPaid = total, changeGiven = 0.0, cashPortion = cash, paymentMethod = method, mpesaRef = ref, status = status, cashierId = who,
            createdAt = 1_000, statusChangedAt = 2_000))
    }

    @Test fun onlyRefundedMpesaSalesAreListedAndCompletedOnesAreNot() = runBlocking {
        val a = sale("A", SaleStatus.REFUNDED, PaymentMethod.MPESA, "QGH7XYZ123")
        sale("B", SaleStatus.COMPLETED, PaymentMethod.MPESA, "QGH7XYZ124")
        sale("C", SaleStatus.REFUNDED, PaymentMethod.CASH, null)
        assertEquals(listOf(a), repo.pending().map { it.saleId })
        assertEquals(100_00L, repo.pending().single().mpesaCents)
    }

    @Test fun splitSaleOwesOnlyItsMpesaPart() = runBlocking {
        // A cash-and-M-Pesa sale is stored with the cash method, a cash portion and the M-Pesa code (as checkPayment reads it).
        sale("S", SaleStatus.VOIDED, PaymentMethod.CASH, "QGH7XYZ125", total = 500.0, cash = 200.0)
        assertEquals(300_00L, repo.pending().single().mpesaCents)
    }

    @Test fun markingSentRemovesItAndCannotBeDoneTwice() = runBlocking {
        val a = sale("A", SaleStatus.REFUNDED, PaymentMethod.MPESA, "QGH7XYZ123")
        assertTrue(repo.markSent(a, "RFD1234567", "owner"))
        assertFalse(repo.markSent(a, "again", "owner"))
        assertTrue(repo.pending().isEmpty())
        assertEquals(1, db.mpesaRefundDao().all().size)
    }

    @Test fun aSaleNotWaitingForARefundCannotBeMarked() = runBlocking {
        val b = sale("B", SaleStatus.COMPLETED, PaymentMethod.MPESA, "QGH7XYZ124")
        assertFalse(repo.markSent(b, "x", "owner"))
    }
}

class Migration29To30Test : DbTestBase() {
    @Test fun addsRefundsSentAndRunsTwice() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx).name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(29) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build())
        val sdb = helper.writableDatabase
        com.minimart.pos.data.db.AppMigrations.MIGRATION_29_30.migrate(sdb)
        com.minimart.pos.data.db.AppMigrations.MIGRATION_29_30.migrate(sdb)
        sdb.query("SELECT COUNT(*) FROM `mpesa_refunds_sent`").use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)) }
        helper.close()
    }
}

class Migration30To31Test : DbTestBase() {
    @Test fun addsMaxStockDefaultingToNoLimitAndRunsTwice() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx).name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(30) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE `products` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL)")
                        db.execSQL("INSERT INTO products (name) VALUES ('Soda')")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build())
        val sdb = helper.writableDatabase
        com.minimart.pos.data.db.AppMigrations.MIGRATION_30_31.migrate(sdb)
        com.minimart.pos.data.db.AppMigrations.MIGRATION_30_31.migrate(sdb)
        sdb.query("SELECT maxStock FROM products").use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)) }
        helper.close()
    }
}

class Migration31To32Test : DbTestBase() {
    @Test fun addsIsFavoriteDefaultingToNotPinnedAndRunsTwice() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx).name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(31) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE `products` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL)")
                        db.execSQL("INSERT INTO products (name) VALUES ('Soda')")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build())
        val sdb = helper.writableDatabase
        com.minimart.pos.data.db.AppMigrations.MIGRATION_31_32.migrate(sdb)
        com.minimart.pos.data.db.AppMigrations.MIGRATION_31_32.migrate(sdb)
        sdb.query("SELECT isFavorite FROM products").use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)) }
        helper.close()
    }
}

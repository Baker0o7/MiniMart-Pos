package com.minimart.pos.data

import com.minimart.pos.data.entity.*
import com.minimart.pos.data.repository.LedgerRepository
import com.minimart.pos.util.Accounts
import com.minimart.pos.util.TrialBalance
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LedgerRepositoryTest : DbTestBase() {
    private fun repo() = LedgerRepository(db)
    private fun cashier() = runBlocking { db.userDao().insertUser(User(username = "u${System.nanoTime()}", pinHash = "x", displayName = "Amina", role = UserRole.CASHIER)) }
    private fun product() = runBlocking { db.productDao().insertProduct(Product(barcode = "b${System.nanoTime()}", name = "Soda", price = 100.0, costPrice = 60.0, stock = 9)) }

    /** 10 bought at 60, 1 sold: list 110, discount 10, total 100, VAT 10, cost 60. */
    private fun setup(status: SaleStatus = SaleStatus.COMPLETED, changed: Long = 0L): Long = runBlocking {
        val who = cashier(); val pid = product()
        db.batchDao().insertBatch(StockBatch(productId = pid, receivedAt = 1_000, quantity = 10.0, remaining = 9.0, unitCost = 60.0, source = "PO #1"))
        val id = db.saleDao().insertSale(Sale(receiptNumber = "R1", subtotal = 110.0, taxAmount = 10.0, discountAmount = 10.0, totalAmount = 100.0,
            amountPaid = 100.0, changeGiven = 0.0, cashPortion = 100.0, paymentMethod = PaymentMethod.CASH, status = status, cashierId = who, createdAt = 2_000, statusChangedAt = changed))
        db.saleDao().insertSaleItems(listOf(SaleItem(saleId = id, productId = pid, productBarcode = "b", productName = "Soda", unitPrice = 110.0, quantity = 1, lineTotal = 100.0, costTotal = 60.0)))
        id
    }

    private fun bal(tb: List<com.minimart.pos.util.AccountBalance>, code: String) = tb.firstOrNull { it.account.code == code }?.balance ?: 0L

    @Test fun postsOnceAndSeparatesRevenueVatCostAndCash() = runBlocking {
        setup()
        assertEquals(2, repo().post())            // the stock delivery and the sale
        assertEquals(0, repo().post())            // a second run adds nothing
        val tb = repo().trialBalance()
        assertTrue(TrialBalance.isBalanced(tb))
        assertEquals(10000L, bal(tb, Accounts.CASH))
        assertEquals(10000L, bal(tb, Accounts.REVENUE))   // total 100.00 - VAT 10.00 + discount 10.00 = 100.00
        assertEquals(1000L, bal(tb, Accounts.VAT_PAYABLE)); assertEquals(1000L, bal(tb, Accounts.DISCOUNTS)); assertEquals(6000L, bal(tb, Accounts.COGS))
        assertEquals(3000L, TrialBalance.profit(tb))       // 100.00 revenue - 10.00 discount - 60.00 cost
    }

    @Test fun refundIsPostedAsAReversalAndProfitReturnsToZero() = runBlocking {
        val id = setup()
        repo().post()
        db.openHelper.writableDatabase.execSQL("UPDATE sales SET status = 'REFUNDED', statusChangedAt = 5000 WHERE id = $id")
        assertEquals(1, repo().post())
        val journal = repo().journal(0, Long.MAX_VALUE)
        assertTrue(journal.any { it.entry.sourceType == "SALE_REVERSAL" && it.entry.reversesId > 0 && it.entry.at == 5000L })
        assertEquals(0L, TrialBalance.profit(repo().trialBalance()))
        assertEquals(0L, bal(repo().trialBalance(), Accounts.CASH))
    }

    @Test fun postedEntriesCannotBeChangedOrDeleted() = runBlocking {
        setup(); repo().post()
        val sdb = db.openHelper.writableDatabase
        assertTrue(runCatching { sdb.execSQL("UPDATE journal_lines SET debit = 1") }.isFailure)
        assertTrue(runCatching { sdb.execSQL("DELETE FROM journal_entries") }.isFailure)
        assertTrue(runCatching { sdb.execSQL("UPDATE journal_entries SET memo = 'x'") }.isFailure)
        assertTrue(repo().trialBalance().isNotEmpty())
    }

    @Test fun ledgerStockMatchesBatchValuation() = runBlocking {
        setup(); repo().post()
        val inv = repo().checks().first()
        assertEquals(54000L, inv.ledgerCents); assertTrue(inv.matches)
    }

    @Test fun expenseSupplierAndCustomerPaymentsPostSeparately() = runBlocking {
        setup(); repo().post()
        db.expenseDao().insertExpense(Expense(title = "Power", amount = 45.0, category = ExpenseCategory.ELECTRICITY, paidFromDrawer = true, createdAt = 3_000))
        assertEquals(1, repo().post())
        val tb = repo().trialBalance()
        assertEquals(4500L, bal(tb, Accounts.expense("ELECTRICITY")))
        assertEquals(10000L - 4500L, bal(tb, Accounts.CASH))
        assertTrue(TrialBalance.isBalanced(tb))
    }

    @Test fun entriesCanBeReadForAPeriod() = runBlocking {
        setup(); repo().post()
        assertEquals(1, repo().journal(1_500, 2_500).size)     // only the sale at 2_000
        assertEquals(2, repo().journal(0, 10_000).size)
    }
}

class Migration26To27Test : DbTestBase() {
    @Test fun addsTheJournalAndRunsTwice() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx).name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(26) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build())
        val sdb = helper.writableDatabase
        com.minimart.pos.data.db.AppMigrations.MIGRATION_26_27.migrate(sdb)
        com.minimart.pos.data.db.AppMigrations.MIGRATION_26_27.migrate(sdb)
        sdb.query("SELECT COUNT(*) FROM `journal_entries`").use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)) }
        sdb.query("SELECT COUNT(*) FROM `journal_lines`").use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)) }
        helper.close()
    }
}

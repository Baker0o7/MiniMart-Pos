package com.minimart.pos.data

import com.minimart.pos.data.entity.Customer
import com.minimart.pos.data.entity.Expense
import com.minimart.pos.data.entity.ExpenseCategory
import com.minimart.pos.data.entity.PaymentMethod
import com.minimart.pos.data.entity.Product
import com.minimart.pos.data.entity.PurchaseOrder
import com.minimart.pos.data.entity.PurchaseOrderItem
import com.minimart.pos.data.entity.Sale
import com.minimart.pos.data.entity.SaleItem
import com.minimart.pos.data.entity.Supplier
import com.minimart.pos.data.repository.BatchRepository
import com.minimart.pos.data.repository.CustomerRepository
import com.minimart.pos.data.repository.IntegrityChecker
import com.minimart.pos.data.repository.LedgerRepository
import com.minimart.pos.data.repository.MpesaSettlementRepository
import com.minimart.pos.data.repository.ProductRepository
import com.minimart.pos.data.repository.ProfitBreakdownRepository
import com.minimart.pos.data.repository.PurchasingRepository
import com.minimart.pos.data.repository.SaleRepository
import com.minimart.pos.data.repository.StockLossRepository
import com.minimart.pos.util.LedgerChecks
import com.minimart.pos.util.LossReason
import com.minimart.pos.util.TrialBalance
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One shop story, with every expected figure worked out by hand (comments show the sums) rather than read back from the
 * code under test. The point: the net profit the ledger reports must equal the profit worked out from the sales,
 * losses, expenses and M-Pesa charges, and every money account must land on the number a person would expect.
 *
 * Stock: 10 at 40 (batch A) and 10 at 50 (batch B), so 900 goes into stock and 900 is owed to the supplier.
 * Shelf price is 116 a unit, which holds 16 of VAT, so the shop keeps 100 a unit.
 */
class AccountingScenarioTest : DbTestBase() {
    private val products get() = ProductRepository(db.productDao())
    private val batches get() = BatchRepository(db.batchDao(), db.productDao())
    private val customers get() = CustomerRepository(db.customerDao(), db)
    private val sales get() = SaleRepository(db.saleDao(), products, customers, batches, db)
    private val purchasing get() = PurchasingRepository(db.purchasingDao(), db.productDao(), batches, db)
    private val ledger get() = LedgerRepository(db)

    /** Orders and receives [qty] at [cost]; returns the purchase order id so it can be paid later. */
    private suspend fun stockIn(productId: Long, qty: Int, cost: Double): Long {
        val supplier = purchasing.saveSupplier(Supplier(name = "Supplier ${System.nanoTime()}"))
        val po = purchasing.saveDraft(PurchaseOrder(supplierId = supplier),
            listOf(PurchaseOrderItem(poId = 0, productId = productId, productName = "Maize flour", quantity = qty.toDouble(), unitCost = cost)))
        purchasing.markOrdered(po)
        val line = purchasing.getItems(po).single()
        purchasing.receive(po, mapOf(line.id to qty.toDouble()), updateCostPrices = true)
        return po
    }

    private var receiptNo = 0
    private fun sale(units: Int, method: PaymentMethod, ref: String? = null): Pair<Sale, List<SaleItem>> {
        val total = 116.0 * units
        val s = Sale(
            receiptNumber = "RCP-${++receiptNo}", subtotal = total, taxAmount = 16.0 * units, totalAmount = total,
            amountPaid = if (method == PaymentMethod.CREDIT) 0.0 else total, changeGiven = 0.0,
            cashPortion = if (method == PaymentMethod.CASH) total else 0.0, paymentMethod = method, mpesaRef = ref, cashierId = 1
        )
        val item = SaleItem(saleId = 0, productId = 0, productBarcode = "x", productName = "Maize flour", unitPrice = 116.0, quantity = units, lineTotal = total)
        return s to listOf(item)
    }

    @Test fun netProfitFromTheLedgerAgreesWithTheFiguresWorkedOutByHand() = runBlocking {
        val p = db.productDao().insertProduct(Product(barcode = "bc-acc", name = "Maize flour", price = 100.0, stock = 0))
        val customerId = db.customerDao().insertCustomer(Customer(name = "Amina", phone = "0700000009"))

        // Purchases at different prices.
        val poA = stockIn(p, 10, 40.0)   // 400
        stockIn(p, 10, 50.0)             // 500

        // S1 cash, 5 units: takings 500 + 80 VAT = 580, cost 5 x 40 = 200.
        val (s1, l1) = sale(5, PaymentMethod.CASH)
        val id1 = sales.completeSale(s1, l1.map { it.copy(productId = p) })
        // S2 M-Pesa, 8 units: 800 + 128 = 928, FIFO cost 5 x 40 + 3 x 50 = 350.
        val (s2, l2) = sale(8, PaymentMethod.MPESA, "QWE12ABC34")
        sales.completeSale(s2, l2.map { it.copy(productId = p) })
        // S3 on credit, 2 units: 200 + 32 = 232, cost 2 x 50 = 100.
        val (s3, l3) = sale(2, PaymentMethod.CREDIT)
        val id3 = sales.completeSale(s3, l3.map { it.copy(productId = p) }, customerId = customerId, creditAmount = 232.0)

        // The cash sale is refunded and the credit sale voided: both put the goods and the cost layers back (A 5, B 7 left).
        sales.refundSale(id1, "customer returned the flour")
        sales.voidSale(id3, "rung up by mistake")
        assertEquals(12, db.productDao().getProductById(p)?.stock)

        // S4 cash, 6 units: 600 + 96 = 696, cost 5 x 40 + 1 x 50 = 250 (the returned cheap batch is used first again).
        val (s4, l4) = sale(6, PaymentMethod.CASH)
        sales.completeSale(s4, l4.map { it.copy(productId = p) })

        // Damaged 2 and expired 1, both from batch B at 50: 100 + 50 = 150.
        val losses = StockLossRepository(db, batches)
        assertTrue(losses.record(p, 2.0, LossReason.DAMAGED, "dropped", "owner") is com.minimart.pos.data.repository.LossResult.Ok)
        assertTrue(losses.record(p, 1.0, LossReason.EXPIRED, "", "owner") is com.minimart.pos.data.repository.LossResult.Ok)
        assertEquals(3, db.productDao().getProductById(p)?.stock)

        // Supplier payment: batch A's order is paid in full (400); the 500 for batch B is still owed.
        purchasing.recordPayment(poA, 400.0, "owner")
        // Expenses: electricity 300 from the drawer, transport 200 from other funds.
        db.expenseDao().insertExpense(Expense(title = "Power", amount = 300.0, category = ExpenseCategory.ELECTRICITY, paidFromDrawer = true))
        db.expenseDao().insertExpense(Expense(title = "Delivery", amount = 200.0, category = ExpenseCategory.TRANSPORT, paidFromDrawer = false))
        // M-Pesa pays out the 928 held for S2 and charges 12.
        ledger.post()
        assertNull(MpesaSettlementRepository(db, ledger).record(92_800, 1_200, "S2 payout", "owner"))

        val tb = ledger.trialBalance()
        fun bal(code: String) = tb.firstOrNull { it.account.code == code }?.balance ?: 0L

        // Money accounts, in cents.
        assertEquals("cash: S4 696 less 300 power (S1 came in and went back out)", 39_600L, bal("1000"))
        assertEquals("M-Pesa: 928 in, 928 paid out", 0L, bal("1010"))
        assertEquals("other funds: 916 payout - 400 supplier - 200 transport", 31_600L, bal("1030"))
        assertEquals("credit: the voided sale leaves nothing owed", 0L, bal("1100"))
        assertEquals("stock: 900 in - 600 sold - 150 lost", 15_000L, bal("1200"))
        assertEquals("owed to supplier: 900 - 400", 50_000L, bal("2000"))
        assertEquals("VAT kept: 128 + 96 (reversed sales take theirs back)", 22_400L, bal("2100"))
        assertEquals("revenue: 800 + 600", 140_000L, bal("4000"))
        assertEquals("cost of goods: 350 + 250", 60_000L, bal("5000"))
        assertEquals("stock lost", 15_000L, bal("5100"))
        assertEquals("M-Pesa charges", 1_200L, bal("6910"))

        // Net profit worked out independently: 1400 revenue - 600 cost - 150 loss - 500 expenses - 12 charges = 138.
        val expected = 140_000L - 60_000L - 15_000L - 50_000L - 1_200L
        assertEquals(13_800L, expected)
        assertTrue("the books must balance", TrialBalance.isBalanced(tb))
        assertEquals("ledger profit", expected, TrialBalance.profit(tb))

        // The Profit screen: takings less VAT, cost of goods and expenses. It does not know about stock losses or
        // M-Pesa charges, so those two are taken off here to compare like with like.
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val buckets = ProfitBreakdownRepository(db).byDay(now - 2 * day, now + day)
        assertEquals("profit screen gross profit (800)", 80_000L, buckets.sumOf { it.grossProfit.cents })
        val screenNet = buckets.sumOf { it.netProfit.cents }
        assertEquals("profit screen net before losses and M-Pesa charges (800 - 500)", 30_000L, screenNet)
        assertEquals("profit screen less losses and charges equals the ledger", TrialBalance.profit(tb), screenNet - 15_000L - 1_200L)

        // Cross-checks the ledger runs on itself, and the database integrity check.
        ledger.checks().forEach { assertTrue("${it.title}: ${it.differenceCents} cents apart", LedgerChecks.withinTolerance(it)) }
        val report = IntegrityChecker(db).check()
        assertTrue("integrity problems: ${report.issues}", report.ok)
        // Posting again changes nothing.
        ledger.post()
        assertEquals(TrialBalance.profit(tb), TrialBalance.profit(ledger.trialBalance()))
    }
}

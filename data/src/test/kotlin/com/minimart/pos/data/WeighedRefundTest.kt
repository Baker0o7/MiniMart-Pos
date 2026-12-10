package com.minimart.pos.data

import com.minimart.pos.data.entity.PaymentMethod
import com.minimart.pos.data.entity.Product
import com.minimart.pos.data.entity.Sale
import com.minimart.pos.data.entity.SaleItem
import com.minimart.pos.data.repository.BatchRepository
import com.minimart.pos.data.repository.CustomerRepository
import com.minimart.pos.data.repository.ProductRepository
import com.minimart.pos.data.repository.SaleRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** A weighed sale that took less off stock than it sold (a till sold goods the main phone had run out of) gives back only that much. */
class WeighedRefundTest : DbTestBase() {
    private val repo by lazy {
        SaleRepository(db.saleDao(), ProductRepository(db.productDao()), CustomerRepository(db.customerDao(), db),
            BatchRepository(db.batchDao(), db.productDao()), db)
    }

    private fun sale(receipt: String, total: Double) =
        Sale(receiptNumber = receipt, subtotal = total, taxAmount = 0.0, totalAmount = total, amountPaid = total,
            changeGiven = 0.0, cashPortion = total, paymentMethod = PaymentMethod.CASH, cashierId = 1, createdAt = 1_000L)

    private fun kgLine(pid: Long, kg: Double) =
        SaleItem(saleId = 0, productId = pid, productBarcode = "RICE", productName = "Rice",
            unitPrice = 100.0, quantity = 1, lineTotal = 100.0 * kg, weightKg = kg)

    private suspend fun stockKg(pid: Long) = db.productDao().getProductById(pid)!!.stockKg

    @Test fun refundGivesBackOnlyTheKilosThatCameOffStock() = runBlocking {
        val pid = db.productDao().insertProduct(Product(barcode = "RICE", name = "Rice", price = 100.0, pricePerKg = 100.0, isWeighed = true, stockKg = 2.0, stock = 2))
        val id = repo.applyRemoteSale(sale("W-1", 500.0), listOf(kgLine(pid, 5.0)), null, null, 0.0, 0.0)   // sold 5 kg with only 2 kg on record
        assertEquals(0.0, stockKg(pid), 1e-9)
        repo.refundSale(id, "returned")
        assertEquals(2.0, stockKg(pid), 1e-9)   // not 5
    }

    @Test fun anOrdinaryWeighedRefundGivesBackEverything() = runBlocking {
        val pid = db.productDao().insertProduct(Product(barcode = "RICE", name = "Rice", price = 100.0, pricePerKg = 100.0, isWeighed = true, stockKg = 10.0, stock = 10))
        val id = repo.applyRemoteSale(sale("W-1", 300.0), listOf(kgLine(pid, 3.0)), null, null, 0.0, 0.0)
        assertEquals(7.0, stockKg(pid), 1e-9)
        repo.refundSale(id, "returned")
        assertEquals(10.0, stockKg(pid), 1e-9)
    }

    @Test fun twoLinesOfTheSameProductShareTheStockThatIsLeft() = runBlocking {
        val pid = db.productDao().insertProduct(Product(barcode = "RICE", name = "Rice", price = 100.0, pricePerKg = 100.0, isWeighed = true, stockKg = 3.0, stock = 3))
        val id = repo.applyRemoteSale(sale("W-1", 400.0), listOf(kgLine(pid, 2.0), kgLine(pid, 2.0)), null, null, 0.0, 0.0)
        assertEquals(0.0, stockKg(pid), 1e-9)
        repo.voidSale(id, "rung wrong")
        assertEquals(3.0, stockKg(pid), 1e-9)
    }
}

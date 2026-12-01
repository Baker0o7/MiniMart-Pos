package com.minimart.pos.data

import com.minimart.pos.data.entity.Expense
import com.minimart.pos.data.entity.PaymentMethod
import com.minimart.pos.data.entity.Product
import com.minimart.pos.data.entity.Sale
import com.minimart.pos.data.entity.SaleItem
import com.minimart.pos.data.entity.SaleStatus
import com.minimart.pos.data.entity.Shift
import com.minimart.pos.data.entity.ShiftStatus
import com.minimart.pos.data.entity.User
import com.minimart.pos.data.entity.UserRole
import com.minimart.pos.data.repository.ProfitBreakdownRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class ProfitBreakdownRepositoryTest : DbTestBase() {
    private val zone = ZoneId.of("UTC")
    private val day = 24L * 60 * 60 * 1000
    private val d0 = 1_800_000_000_000L / day * day            // a UTC midnight
    private fun repo() = ProfitBreakdownRepository(db)

    private fun cashier() = runBlocking { db.userDao().insertUser(User(username = "u${System.nanoTime()}", pinHash = "x", displayName = "Amina", role = UserRole.CASHIER)) }
    private fun product() = runBlocking { db.productDao().insertProduct(Product(barcode = "b${System.nanoTime()}", name = "Soda", price = 100.0, costPrice = 60.0, stock = 50)) }

    /** A sale of 100 (discount 10 on a 110 list price, VAT 12.41 inside) that cost 60. */
    private fun sale(at: Long, who: Long, pid: Long, status: SaleStatus = SaleStatus.COMPLETED, changed: Long = 0L) = runBlocking {
        val id = db.saleDao().insertSale(Sale(receiptNumber = "R${System.nanoTime()}", subtotal = 110.0, taxAmount = 10.0, discountAmount = 10.0,
            totalAmount = 100.0, amountPaid = 100.0, changeGiven = 0.0, paymentMethod = PaymentMethod.CASH, status = status,
            cashierId = who, createdAt = at, statusChangedAt = changed))
        db.saleDao().insertSaleItems(listOf(SaleItem(saleId = id, productId = pid, productBarcode = "b", productName = "Soda", unitPrice = 110.0, quantity = 1, lineTotal = 100.0, costTotal = 60.0)))
        id
    }

    @Test fun dayShowsDiscountReturnAndCostInWholeCents() = runBlocking {
        val u = cashier(); val p = product()
        sale(d0 + 3_600_000, u, p)
        sale(d0 + 7_200_000, u, p, SaleStatus.REFUNDED, changed = d0 + day + 3_600_000)   // refunded the next day
        val days = repo().byDay(d0, d0 + 2 * day, zone)
        val one = days.first { it.key == java.time.Instant.ofEpochMilli(d0).atZone(zone).toLocalDate().toString() }
        val two = days.first { it.key != one.key }
        assertEquals(2, one.sales); assertEquals(22000L, one.listPrice.cents); assertEquals(2000L, one.discounts.cents)
        assertEquals(20000L, one.takings.cents); assertEquals(12000L, one.cost.cents); assertEquals(1, two.returnsCount)
        assertEquals(10000L, two.returns.cents)
        assertEquals(6000L, one.grossProfit.cents); assertEquals(-3000L, two.grossProfit.cents)
        assertEquals(3000L, com.minimart.pos.util.ProfitBreakdown.totals(days).grossProfit.cents)   // one sale really kept: 90 - 60
    }

    @Test fun anEarlierSaleRefundedInTheWindowIsPickedUp() = runBlocking {
        val u = cashier(); val p = product()
        sale(d0 - 10 * day, u, p, SaleStatus.VOIDED, changed = d0 + 3_600_000)
        val b = repo().byDay(d0, d0 + day, zone).single()
        assertEquals(0, b.sales); assertEquals(1, b.returnsCount)
    }

    @Test fun shiftGroupsSalesOfThatCashierAndExpensesAddToTheDay() = runBlocking {
        val u = cashier(); val p = product()
        db.shiftDao().insertShift(Shift(cashierId = u, cashierName = "Amina", clockIn = d0, clockOut = d0 + 8 * 3_600_000L, status = ShiftStatus.CLOSED))
        sale(d0 + 3_600_000, u, p); sale(d0 + 10 * 3_600_000L, u, p)
        db.expenseDao().insertExpense(Expense(title = "Ice", amount = 5.0, createdAt = d0 + 4 * 3_600_000L))
        val shifts = repo().byShift(d0, d0 + day, zone)
        assertEquals(2, shifts.size)
        assertEquals(1, shifts.first { it.label != "No shift" }.sales)
        assertEquals(500L, repo().byDay(d0, d0 + day, zone).single().expenses.cents)
    }
}

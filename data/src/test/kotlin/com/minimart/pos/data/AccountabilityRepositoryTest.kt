package com.minimart.pos.data

import com.minimart.pos.data.entity.PaymentMethod
import com.minimart.pos.data.entity.Sale
import com.minimart.pos.data.entity.SaleStatus
import com.minimart.pos.data.entity.User
import com.minimart.pos.data.entity.UserRole
import com.minimart.pos.data.repository.ApprovalRepository
import com.minimart.pos.data.repository.ApprovalResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

class ApprovalAndCashierReportTest : DbTestBase() {
    private fun sha(pin: String) = MessageDigest.getInstance("SHA-256").digest(pin.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun user(name: String, role: UserRole, pin: String) = runBlocking { db.userDao().insertUser(User(username = name, pinHash = sha(pin), displayName = name, role = role)) }

    @Test fun aManagerPinApprovesAndACashierPinDoesNot() = runBlocking {
        user("boss", UserRole.MANAGER, "4321"); user("till", UserRole.CASHIER, "1111")
        val repo = ApprovalRepository(db) { pin, hash -> sha(pin) == hash }
        assertTrue(repo.approve("4321") is ApprovalResult.Approved)
        assertTrue(repo.approve("1111") is ApprovalResult.Wrong)
    }

    @Test fun threeWrongPinsLockEvenTheRightOne() = runBlocking {
        user("boss", UserRole.OWNER, "4321")
        val repo = ApprovalRepository(db) { pin, hash -> sha(pin) == hash }
        repeat(2) { assertTrue(repo.approve("0000", 1000L) is ApprovalResult.Wrong) }
        assertTrue(repo.approve("0000", 1000L) is ApprovalResult.Locked)
        assertTrue(repo.approve("4321", 2000L) is ApprovalResult.Locked)
        assertTrue(repo.approve("4321", 1000L + 31_000L) is ApprovalResult.Approved)
    }

    @Test fun cashierTotalsCountEachStatusSeparately() = runBlocking {
        val id = user("amina", UserRole.CASHIER, "2222")
        fun sale(n: String, total: Double, disc: Double, status: SaleStatus) = runBlocking {
            db.saleDao().insertSale(Sale(receiptNumber = n, subtotal = total + disc, taxAmount = 0.0, discountAmount = disc, totalAmount = total, amountPaid = total, changeGiven = 0.0, paymentMethod = PaymentMethod.CASH, status = status, cashierId = id))
        }
        sale("A", 100.0, 10.0, SaleStatus.COMPLETED); sale("B", 50.5, 0.0, SaleStatus.COMPLETED)
        sale("C", 30.0, 0.0, SaleStatus.REFUNDED); sale("D", 20.0, 0.0, SaleStatus.VOIDED)
        val row = db.saleDao().cashierSales(0L, Long.MAX_VALUE).single { it.cashierId == id }
        assertEquals(2, row.sales); assertEquals(15050L, row.salesCents); assertEquals(1000L, row.discountCents)
        assertEquals(1, row.refunds); assertEquals(3000L, row.refundCents); assertEquals(1, row.voids); assertEquals(2000L, row.voidCents)
    }
}

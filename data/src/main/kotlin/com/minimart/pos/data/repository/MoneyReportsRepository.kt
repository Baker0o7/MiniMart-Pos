package com.minimart.pos.data.repository

import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.entity.PurchaseOrderStatus
import com.minimart.pos.data.entity.poLabel
import com.minimart.pos.util.Ageing
import com.minimart.pos.util.CashFlow
import com.minimart.pos.util.CashFlowInput
import com.minimart.pos.util.CashFlowReport
import com.minimart.pos.util.LedgerLine
import com.minimart.pos.util.MethodTotal
import com.minimart.pos.util.Money
import com.minimart.pos.util.SupplierBill
import com.minimart.pos.util.SupplierLedger
import com.minimart.pos.util.SupplierPayment
import com.minimart.pos.util.sum
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

data class SupplierBalance(val supplierId: Long, val name: String, val owed: Money, val bills: Int)

data class SupplierAccount(val supplierId: Long, val name: String, val lines: List<LedgerLine>, val owed: Money, val ageing: Ageing)

/** Reads for the supplier ledger and the cash-flow report. Nothing here changes money or stock. */
@Singleton
class MoneyReportsRepository @Inject constructor(private val db: AppDatabase) {
    private suspend fun billsFor(supplierId: Long?): Map<Long, List<SupplierBill>> {
        val orders = db.purchasingDao().getOrders().first()
            .filter { (supplierId == null || it.supplierId == supplierId) && it.status != PurchaseOrderStatus.DRAFT && it.status != PurchaseOrderStatus.CANCELLED }
        val items = db.purchasingDao().getAllItems().first().groupBy { it.poId }
        return orders.mapNotNull { o ->
            val value = (items[o.id] ?: emptyList()).map { Money.fromDouble(it.receivedValue) }.sum()
            val paid = Money.fromDouble(o.amountPaid)
            if (!value.isPositive() && !paid.isPositive()) null
            else o.supplierId to SupplierBill(o.id, poLabel(o.id), if (o.receivedAt > 0) o.receivedAt else if (o.orderedAt > 0) o.orderedAt else o.createdAt, value, paid)
        }.groupBy({ it.first }, { it.second })
    }

    /** Every supplier the shop owes money to, biggest balance first. */
    suspend fun balances(): List<SupplierBalance> {
        val names = db.purchasingDao().getAllSuppliersIncludingInactive().first().associate { it.id to it.name }
        return billsFor(null).map { (id, bills) -> SupplierBalance(id, names[id] ?: "#$id", SupplierLedger.outstanding(bills), bills.size) }
            .filter { it.owed.isPositive() }.sortedByDescending { it.owed.cents }
    }

    suspend fun account(supplierId: Long, now: Long = System.currentTimeMillis()): SupplierAccount? {
        val supplier = db.purchasingDao().getSupplier(supplierId) ?: return null
        val bills = billsFor(supplierId)[supplierId] ?: emptyList()
        val payments = db.supplierPaymentDao().forSupplier(supplierId).map { SupplierPayment(it.poId, it.at, Money.fromCents(it.cents), it.note) }
        return SupplierAccount(supplierId, supplier.name, SupplierLedger.statement(bills, payments), SupplierLedger.outstanding(bills), SupplierLedger.ageing(bills, now))
    }

    /** Money in and out between [start] and [end], plus what is owed right now. */
    suspend fun cashFlow(start: Long, end: Long): CashFlowReport {
        val methods = db.saleDao().ledgerByMethod(start, end).map { MethodTotal(it.method, Money.fromCents(it.soldCents), Money.fromCents(it.reversedCents)) }
        val expenses = db.expenseDao().centsByCategory(start, end).associate { it.category to Money.fromCents(it.cents) }
        return CashFlow.build(CashFlowInput(
            methods, Money.fromCents(db.customerDao().paymentsReceivedCents(start, end)), expenses,
            Money.fromCents(db.supplierPaymentDao().totalBetween(start, end)),
            Money.fromCents(db.customerDao().owedByCustomersCents()),
            balances().map { it.owed }.sum()
        ))
    }
}

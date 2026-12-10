package com.minimart.pos.data.repository

import androidx.room.withTransaction
import com.minimart.pos.data.dao.SaleDao
import com.minimart.pos.data.dao.TopSellerResult
import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.entity.*
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import com.minimart.pos.data.dao.SaleStats
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SaleRepository @Inject constructor(
    private val saleDao: SaleDao,
    private val productRepository: ProductRepository,
    private val customerRepository: CustomerRepository,
    private val batches: BatchRepository,
    private val db: AppDatabase
) {
    fun getSalesToday(startMs: Long): Flow<List<Sale>> = saleDao.getSalesToday(startMs)
    fun getTotalRevenueToday(startMs: Long): Flow<Double?> = saleDao.getTotalRevenueToday(startMs)
    fun getTotalRevenueBetween(start: Long, end: Long): Flow<Double?> = saleDao.getTotalRevenueBetween(start, end)
    fun getSaleCountToday(startMs: Long): Flow<Int> = saleDao.getSaleCountToday(startMs)
    fun getTopSellers(startMs: Long, endMs: Long = Long.MAX_VALUE): Flow<List<TopSellerResult>> =
        saleDao.getTopSellingProducts(startMs, endMs)
    fun getProductSalesStats(startMs: Long, endMs: Long = Long.MAX_VALUE) = saleDao.getProductSalesStats(startMs, endMs)
    fun basketTotals(startMs: Long, endMs: Long = Long.MAX_VALUE) = saleDao.basketTotals(startMs, endMs)
    fun productPairs(startMs: Long, endMs: Long = Long.MAX_VALUE) = saleDao.productPairs(startMs, endMs)
    fun staffActivity(startMs: Long, endMs: Long = Long.MAX_VALUE) = saleDao.staffActivity(startMs, endMs)
    fun getLastSoldTimes() = saleDao.getLastSoldTimes()
    fun getDailyProductUnits(startMs: Long, offsetMs: Long) = saleDao.getDailyProductUnits(startMs, offsetMs)
    fun getSalesByDateRange(start: Long, end: Long): Flow<List<Sale>> = saleDao.getSalesByDateRange(start, end)
    fun getCompletedSalesByDateRange(start: Long, end: Long): Flow<List<Sale>> = saleDao.getCompletedSalesByDateRange(start, end)

    /** Sales History, loaded a page at a time. */
    fun pagedCompletedSales(query: String): Flow<PagingData<SaleWithItems>> =
        Pager(PagingConfig(pageSize = 30, enablePlaceholders = false)) {
            saleDao.pagedCompletedSales(query.trim())
        }.flow

    fun completedSalesStats(query: String): Flow<SaleStats> = saleDao.completedSalesStats(query.trim())

    suspend fun getSaleWithItems(saleId: Long): SaleWithItems? = saleDao.getSaleWithItems(saleId)

    /** Complete a sale: persist the sale, items, and decrement stock — all atomically.
     *
     * Bug fix: this used to be two separate, uncoordinated steps — insertSaleWithItems()
     * (its own transaction), then a forEach loop calling decrementStock() per item (each
     * its own tiny transaction). If the app crashed or was killed by the OS partway
     * through that loop, the sale + items were already committed but only SOME products
     * had their stock decremented — silently corrupting inventory counts and risking
     * overselling on the next sale (the stock check would pass against a stale, too-high
     * number). Wrapping the whole thing in db.withTransaction{} makes it all-or-nothing.
     */
    suspend fun completeSale(
        sale: Sale,
        items: List<SaleItem>,
        customerId: Long? = null,
        creditAmount: Double = 0.0,
        purchaseAmount: Double = 0.0,
        /** Runs inside the same transaction, after the sale is saved: used to queue it for sync so a crash can never save a sale that is not queued. */
        inSameTransaction: suspend (saleId: Long) -> Unit = {}
    ): Long = db.withTransaction {
        checkPayment(sale, items, customerId != null, creditAmount)
        // Cost the goods from the oldest batches first; the cost is stored on each line.
        val (costedItems, allocations) = batches.costLines(items)
        val saleId = saleDao.insertSaleWithItems(sale, costedItems)
        batches.saveAllocations(saleDao.getItemIds(saleId), allocations)
        db.tagStock(com.minimart.pos.data.entity.StockMovement.Reasons.SALE, saleId) {
          items.forEach { item ->
            if (item.weightKg > 0.0) {
                // Weighed item: deduct the actual kilograms sold (floored at 0 — weighed stock is
                // never allowed to block a sale, since the scale ticket already exists).
                productRepository.decrementStockKg(item.productId, item.weightKg)
            } else {
                val updated = productRepository.decrementStock(item.productId, item.quantity)
                // Throwing rolls the whole sale back.
                if (updated == 0) {
                    throw IllegalStateException("Not enough stock for ${item.productName}")
                }
            }
          }
        }
        // Customer credit / purchase stats are part of the same transaction so a failure here
        // can no longer leave a committed CREDIT sale with no recorded debt.
        if (customerId != null) {
            if (creditAmount > 0.0) {
                if (!customerRepository.useCredit(customerId, creditAmount, saleId))
                    throw IllegalStateException("Customer account not found")
            } else if (purchaseAmount > 0.0) {
                customerRepository.recordPurchase(customerId, purchaseAmount, saleId)
            }
        }
        inSameTransaction(saleId)
        saleId
    }

    /**
     * The checks no screen can be trusted to do alone: lines and totals agree, the payment covers the
     * bill, credit has a customer, and an M-Pesa reference is well formed, not already used by a live
     * sale, and (when the SMS tracker has seen that payment) was for at least this amount.
     */
    suspend fun mpesaRefUseCount(ref: String): Int = saleDao.countClaimingMpesaRef(ref.trim())
    suspend fun mpesaSalesBetween(start: Long, end: Long): List<Sale> = saleDao.mpesaSalesBetween(start, end)
    suspend fun saleCount(): Int = saleDao.saleCount()
    suspend fun profitBetween(start: Long, end: Long): Double = saleDao.profitBetween(start, end)
    fun claimedMpesaRefs(): kotlinx.coroutines.flow.Flow<List<String>> = saleDao.claimedMpesaRefs()

    private suspend fun checkPayment(sale: Sale, items: List<SaleItem>, hasCustomer: Boolean, creditAmount: Double) {
        PaymentValidator.validate(sale, items, creditAmount, hasCustomer)?.let { throw IllegalArgumentException(it) }
        val ref = sale.mpesaRef?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (saleDao.countClaimingMpesaRef(ref) > 0)
            throw IllegalArgumentException("M-Pesa reference $ref was already used for another sale")
        db.mpesaPaymentDao().findByCode(ref)?.let { paid ->
            val due = if (sale.paymentMethod == PaymentMethod.MPESA) sale.totalAmount else sale.amountPaid - sale.cashPortion
            if (paid.amount + 0.011 < due)
                throw IllegalArgumentException("M-Pesa payment $ref was only ${String.format(java.util.Locale.US, "%.2f", paid.amount)}, less than the ${String.format(java.util.Locale.US, "%.2f", due)} due")
        }
    }

    /**
     * Records a sale that was rung up on another till and synced in. It is validated like any other
     * sale, but stock is taken off without ever blocking (the goods already left the shop), products and
     * customers are matched by barcode / phone, and a barcode this device has never seen gets a minimal
     * product so the sale history stays intact. Returns the new sale id.
     */
    suspend fun applyRemoteSale(
        sale: Sale,
        items: List<SaleItem>,
        customerName: String?,
        customerPhone: String?,
        creditAmount: Double,
        purchaseAmount: Double
    ): Long = db.withTransaction {
        val hasCustomer = !customerName.isNullOrBlank() || !customerPhone.isNullOrBlank()
        checkPayment(sale, items, hasCustomer, creditAmount)

        // Stock left per product while this sale's lines are applied one by one (two lines can share a product).
        val stockLeft = HashMap<Long, Int>()
        val kgLeft = HashMap<Long, Double>()
        val mapped = items.map { item ->
            val product = productRepository.getAnyByBarcode(item.productBarcode)
                ?: Product(
                    barcode = item.productBarcode, name = item.productName,
                    price = item.unitPrice,
                    stock = 0
                ).let { stub -> stub.copy(id = productRepository.insert(stub)) }
            // The goods already left the shop, so stock is never pushed below zero; remember how many units that really
            // took off so a refund gives back exactly those.
            var appliedKg = -1.0
            if (item.weightKg > 0.0) {
                val left = kgLeft.getOrPut(product.id) { product.stockKg.coerceAtLeast(0.0) }
                val taken = minOf(left, item.weightKg)
                kgLeft[product.id] = left - taken
                appliedKg = taken
            }
            val applied = if (item.weightKg > 0.0) -1 else {
                val left = stockLeft.getOrPut(product.id) { product.stock.coerceAtLeast(0) }
                val taken = minOf(left, item.quantity.coerceAtLeast(0))
                stockLeft[product.id] = left - taken
                taken
            }
            item.copy(productId = product.id, stockApplied = applied, stockAppliedKg = appliedKg)
        }
        // The main device does the costing, from its own batches (a till's own figure is not trusted).
        val (costedMapped, allocations) = batches.costLines(mapped)
        val saleId = saleDao.insertSaleWithItems(sale, costedMapped)
        batches.saveAllocations(saleDao.getItemIds(saleId), allocations)
        mapped.forEach { item ->
            if (item.weightKg > 0.0) { if (item.stockAppliedKg > 0.0) productRepository.decrementStockKg(item.productId, item.stockAppliedKg) }
            else if (item.stockApplied > 0) productRepository.decrementStockClamped(item.productId, item.stockApplied)
        }

        if (hasCustomer) {
            val phone = customerPhone?.trim().orEmpty()
            val name = customerName?.trim().orEmpty()
            var customer = (if (phone.isNotEmpty()) customerRepository.getByPhone(phone)
                            else customerRepository.getByNameWithoutPhone(name))
            if (customer == null) {
                val id = customerRepository.saveCustomer(Customer(name = name.ifEmpty { phone }, phone = phone))
                customer = customerRepository.getById(id)
            }
            if (customer != null) {
                if (creditAmount > 0.0) customerRepository.useCredit(customer.id, creditAmount, saleId)
                else if (purchaseAmount > 0.0) customerRepository.recordPurchase(customer.id, purchaseAmount, saleId)
            }
        }
        saleId
    }

    /** Looks a synced sale up on this device (receipt number + creation time identify it across tills). */
    suspend fun findSale(receiptNumber: String, createdAt: Long): Sale? =
        saleDao.findByReceiptAndTime(receiptNumber, createdAt)

    fun searchSales(query: String) = saleDao.searchSales(query)

    /** Refund a COMPLETED sale: marks it refunded, restores stock and gives back any customer
     * credit it used — all in one transaction. Does nothing if the sale was already refunded
     * or voided (previously a second refund/void restored the stock again). */
    suspend fun refundSale(saleId: Long, reason: String, inSameTransaction: suspend (Sale) -> Unit = {}): Unit =
        reverseSale(saleId, reason, refund = true, inSameTransaction)

    /** Void a COMPLETED sale: same guarantees as [refundSale]. */
    suspend fun voidSale(saleId: Long, reason: String, inSameTransaction: suspend (Sale) -> Unit = {}): Unit =
        reverseSale(saleId, reason, refund = false, inSameTransaction)

    private suspend fun reverseSale(saleId: Long, reason: String, refund: Boolean, inSameTransaction: suspend (Sale) -> Unit): Unit = db.withTransaction<Unit> {
        val saleWithItems = saleDao.getSaleWithItems(saleId) ?: return@withTransaction
        if (saleWithItems.sale.status != SaleStatus.COMPLETED) return@withTransaction
        val changed = if (refund) saleDao.refundSale(saleId, reason) else saleDao.voidSale(saleId, reason)
        if (changed == 0) return@withTransaction
        db.tagStock(if (refund) com.minimart.pos.data.entity.StockMovement.Reasons.REFUND else com.minimart.pos.data.entity.StockMovement.Reasons.VOID, saleId) {
          saleWithItems.items.forEach { item ->
            if (item.weightKg > 0.0) {
                val backKg = if (item.stockAppliedKg >= 0.0) item.stockAppliedKg else item.weightKg
                if (backKg > 0.0) productRepository.incrementStockKg(item.productId, backKg)
            }
            else {
                val back = if (item.stockApplied >= 0) item.stockApplied else item.quantity
                if (back > 0) productRepository.incrementStock(item.productId, back)
            }
          }
        }
        customerRepository.reverseCreditForSale(saleId, reason)
        batches.restoreForSale(saleId)
        inSameTransaction(saleWithItems.sale)
    }
}

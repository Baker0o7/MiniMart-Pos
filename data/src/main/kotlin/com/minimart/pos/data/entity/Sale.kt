package com.minimart.pos.data.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

// ─── Sale (header) ────────────────────────────────────────────────────────────

enum class PaymentMethod { CASH, MPESA, CARD, MIXED, CREDIT }
enum class SaleStatus { COMPLETED, REFUNDED, VOIDED }

@Entity(tableName = "sales",
    // Bug fix: createdAt and status are queried in every revenue/report query with no
    // index — each query did a full table scan. On a busy store with 10k+ sales,
    // this makes the dashboard and Reports screen progressively slower.
    indices = [Index("createdAt"), Index("status")])
data class Sale(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val receiptNumber: String,           // e.g. "RCP-20250412-0001"
    val subtotal: Double,
    val taxAmount: Double,
    val discountAmount: Double = 0.0,
    val totalAmount: Double,
    val amountPaid: Double,
    val changeGiven: Double,
    // Bug fix: for MIXED (split cash+credit) payments, amountPaid stores
    // creditAmount + cashAmount COMBINED — there was no way to recover just the
    // cash portion for end-of-shift till reconciliation. This field always holds
    // the actual cash physically collected for this sale (0.0 for MPESA/CARD/CREDIT,
    // the full totalAmount for CASH, and just the cash share for MIXED).
    @ColumnInfo(defaultValue = "0.0") val cashPortion: Double = 0.0,
    val paymentMethod: PaymentMethod,
    val mpesaRef: String? = null,        // M-Pesa transaction reference
    val status: SaleStatus = SaleStatus.COMPLETED,
    val cashierId: Long,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** When the sale was refunded or voided (0 while completed, and for reversals made before v18). */
    @ColumnInfo(defaultValue = "0") val statusChangedAt: Long = 0L,
    /**
     * The same amounts as [totalAmount] and [cashPortion], kept as exact whole cents. Totals, shift cash-up, reports and
     * exports add THESE (read them with `Sale.totalMoney()` / `cashMoney()`); the decimal columns stay for older code
     * and for display. A new Sale works the cents out from its decimals, `SaleDao.insertSaleWithItems` sets them again
     * on save, migration 18→19 filled them for old sales, and `IntegrityChecker.repairSaleCents` fixes any that drift.
     */
    @ColumnInfo(defaultValue = "0") val totalCents: Long = centsOf(totalAmount),
    @ColumnInfo(defaultValue = "0") val cashPortionCents: Long = centsOf(cashPortion)
)

/** Whole cents of an amount; 0 for NaN or infinity, so building a bad Sale reaches the payment check that rejects it instead of crashing here. */
internal fun centsOf(amount: Double): Long = if (amount.isFinite()) com.minimart.pos.util.Money.fromDouble(amount).cents else 0L

// ─── Sale Line Item ───────────────────────────────────────────────────────────

@Entity(
    tableName = "sale_items",
    foreignKeys = [
        ForeignKey(entity = Sale::class, parentColumns = ["id"], childColumns = ["saleId"],
            onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Product::class, parentColumns = ["id"], childColumns = ["productId"],
            onDelete = ForeignKey.RESTRICT)
    ],
    indices = [Index("saleId"), Index("productId")]
)
data class SaleItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val saleId: Long,
    val productId: Long,
    val productBarcode: String,
    val productName: String,             // snapshot at time of sale
    val unitPrice: Double,
    val quantity: Int,
    val discountAmount: Double = 0.0,
    val taxAmount: Double = 0.0,
    val lineTotal: Double,               // (unitPrice * quantity) - discount + tax
    // Bug fix: weightKg was never persisted — weighed (PLU/scale) items always stored
    // quantity=1 and lost the actual weight. Receipts showed "1 pcs" instead of "0.500 kg"
    // and refunds couldn't reconstruct the correct line total for weighed sales.
    @androidx.room.ColumnInfo(defaultValue = "0.0") val weightKg: Double = 0.0,
    // What the goods on this line cost (FIFO batches), so profit is real, not estimated from the
    // product's latest cost price. 0 on sales made before batch costing existed.
    @androidx.room.ColumnInfo(defaultValue = "0.0") val costTotal: Double = 0.0,
    // Units actually taken off the shelf count for this line. -1 means "all of [quantity]" (every normal sale and every
    // sale from before this column). A till's sale applied here when stock was short takes off less than it sold, and a
    // refund must give back only what was taken, or the stock count grows out of thin air.
    @androidx.room.ColumnInfo(defaultValue = "-1") val stockApplied: Int = -1,
    // The same for weighed lines, in kg: how much really came off exact stock. -1 means "all of [weightKg]".
    @androidx.room.ColumnInfo(defaultValue = "-1.0") val stockAppliedKg: Double = -1.0
)

// ─── Sale with items (Room relation) ─────────────────────────────────────────

data class SaleWithItems(
    @Embedded val sale: Sale,
    @Relation(parentColumn = "id", entityColumn = "saleId")
    val items: List<SaleItem>
)

// ─── Cart Item (in-memory, not persisted) ─────────────────────────────────────

data class CartItem(
    val product: Product,
    var quantity: Int = 1,
    var discount: Double = 0.0,
    // For weighed products: actual weight from PLU barcode
    val weightKg: Double = 0.0,
    // The shop's carton deals for this product; the saving follows the quantity (see UnitMath.dealDiscount).
    val deals: List<com.minimart.pos.util.PackDeal> = emptyList()
) {
    // ── Inclusive VAT (tax is already inside the selling price) ───────────────
    val lineSubtotal: Double get() = if (product.isWeighed && weightKg > 0)
        com.minimart.pos.util.PluDecoder.calculatePrice(product.pricePerKg, weightKg)
    else product.price * quantity
    val lineTax: Double get() = if (product.taxRate > 0)
        lineSubtotal - (lineSubtotal / (1.0 + product.taxRate)) else 0.0
    val lineNet: Double get() = lineSubtotal - lineTax
    /** What the carton deals save on this line (never on weighed lines). */
    val dealDiscount: Double get() = if (product.isWeighed || deals.isEmpty()) 0.0 else com.minimart.pos.util.UnitMath.dealDiscount(quantity, deals)
    val lineDiscount: Double get() = (com.minimart.pos.util.Money.fromDouble(discount.coerceAtLeast(0.0)) +
        com.minimart.pos.util.Money.fromDouble(dealDiscount)).toDouble().coerceIn(0.0, lineSubtotal)
    val lineTotal: Double get() = lineSubtotal - lineDiscount
    // Display helpers
    val displayWeight: String get() = if (product.isWeighed && weightKg > 0)
        "${String.format(java.util.Locale.US, "%.3f", weightKg)} kg" else "${quantity} pcs"
}

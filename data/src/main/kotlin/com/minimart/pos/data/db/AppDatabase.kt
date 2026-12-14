package com.minimart.pos.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import com.minimart.pos.data.dao.*
import com.minimart.pos.data.entity.*
import javax.inject.Inject

@Database(
    entities = [Product::class, Sale::class, SaleItem::class, User::class, Expense::class, Shift::class, com.minimart.pos.data.entity.Customer::class, com.minimart.pos.data.entity.CreditTransaction::class, com.minimart.pos.data.entity.SyncLog::class, MpesaPayment::class,
        Supplier::class, PurchaseOrder::class, PurchaseOrderItem::class,
        com.minimart.pos.data.entity.StockBatch::class, com.minimart.pos.data.entity.SaleItemCost::class, LedgerEntry::class, Uom::class, ProductUnit::class, StockMovement::class, StockContext::class, StockLoss::class, StockCount::class, StockCountLine::class, SupplierPaymentRow::class, JournalEntry::class, JournalLineRow::class, com.minimart.pos.data.entity.MpesaSettlement::class, com.minimart.pos.data.entity.MpesaRefundSent::class, com.minimart.pos.data.entity.ClosedPeriod::class, com.minimart.pos.data.entity.BranchDay::class],
    version = 35,
    exportSchema = false
)
@TypeConverters(AppTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun productDao(): ProductDao
    abstract fun saleDao(): SaleDao
    abstract fun userDao(): UserDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun shiftDao(): ShiftDao
    abstract fun customerDao(): com.minimart.pos.data.dao.CustomerDao
    abstract fun syncDao(): com.minimart.pos.data.dao.SyncDao
    abstract fun mpesaPaymentDao(): MpesaPaymentDao
    abstract fun purchasingDao(): PurchasingDao
    abstract fun batchDao(): BatchDao
    abstract fun uomDao(): UomDao
    abstract fun stockMovementDao(): StockMovementDao
    abstract fun stockControlDao(): StockControlDao
    abstract fun supplierPaymentDao(): SupplierPaymentDao
    abstract fun journalDao(): JournalDao
    abstract fun branchDayDao(): com.minimart.pos.data.dao.BranchDayDao
    abstract fun closedPeriodDao(): com.minimart.pos.data.dao.ClosedPeriodDao
    abstract fun mpesaRefundDao(): com.minimart.pos.data.dao.MpesaRefundDao
    abstract fun mpesaSettlementDao(): com.minimart.pos.data.dao.MpesaSettlementDao
    companion object { const val DATABASE_NAME = "minimart_pos.db" }
}

/**
 * Bug fix: AppDatabase used .fallbackToDestructiveMigration() with NO Migration objects,
 * even though the version number has been bumped repeatedly (most recently v8→v9→v10 in
 * this very project). Every one of those jumps would silently WIPE the entire database —
 * every product, sale, customer, credit balance, and shift record — on any device updating
 * across a version boundary, with no warning.
 *
 * Versions 1–7 were bumped during early, pre-release development (some bumps had no real
 * schema change at all — see the v1→v2 commit, which only fixed a seed-SQL bug and bumped
 * the version purely to force a fresh dev-device DB). Reconstructing exact migrations for
 * that period isn't safe without the original schema JSON (exportSchema was false), so
 * .fallbackToDestructiveMigration() is kept as the fallback for anything below v8.
 *
 * From v8 onward the schema deltas are fully known and verified against the entity diffs,
 * so real migrations are provided. Room tries an explicit Migration first and only falls
 * back to destructive recreation when no explicit path covers the upgrade — so any device
 * currently on v8 or v9 will now upgrade to v10 with all data intact.
 *
 * IMPORTANT for future schema changes: every time the database `version` is bumped, add a
 * matching Migration here (or data will be silently wiped again on the next release).
 */
object AppMigrations {
    /** v8 → v9: weighing-scale / PLU support added to products. */
    val MIGRATION_8_9 = object : androidx.room.migration.Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE products ADD COLUMN pluCode TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE products ADD COLUMN isWeighed INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE products ADD COLUMN pricePerKg REAL NOT NULL DEFAULT 0.0")
        }
    }

    /** v9 → v10: cashPortion added to sales for accurate shift cash reconciliation. */
    val MIGRATION_9_10 = object : androidx.room.migration.Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE sales ADD COLUMN cashPortion REAL NOT NULL DEFAULT 0.0")
        }
    }

    /** v10 → v11: added DB indices for performance on high-query columns.
     * SQLite CREATE INDEX is safe on existing tables — no data is affected. */
    val MIGRATION_10_11 = object : androidx.room.migration.Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE INDEX IF NOT EXISTS index_sales_createdAt ON sales(createdAt)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_sales_status ON sales(status)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_products_pluCode ON products(pluCode)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_customers_phone ON customers(phone)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_log_status ON sync_log(status)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_log_createdAt ON sync_log(createdAt)")
        }
    }

    /** v11 → v12: weightKg added to sale_items so weighed (PLU/scale) sale records
     * can be correctly reconstructed for receipts, history, and refunds. */
    val MIGRATION_11_12 = object : androidx.room.migration.Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE sale_items ADD COLUMN weightKg REAL NOT NULL DEFAULT 0.0")
        }
    }

    /** v12 → v13: exact kg stock for weighed products. Existing weighed stock figures are
     * carried over as kilograms (they were previously a meaningless unit count). */
    val MIGRATION_12_13 = object : androidx.room.migration.Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE products ADD COLUMN stockKg REAL NOT NULL DEFAULT 0.0")
            db.execSQL("UPDATE products SET stockKg = stock WHERE isWeighed = 1")
        }
    }

    /** v13 → v14: incoming M-Pesa payments read from SMS. */
    val MIGRATION_13_14 = object : androidx.room.migration.Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `mpesa_payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `code` TEXT NOT NULL, `amount` REAL NOT NULL, `senderName` TEXT NOT NULL, `senderPhone` TEXT NOT NULL, `receivedAt` INTEGER NOT NULL, `rawMessage` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_mpesa_payments_code` ON `mpesa_payments` (`code`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_mpesa_payments_receivedAt` ON `mpesa_payments` (`receivedAt`)")
        }
    }

    /** v14 → v15: suppliers and purchase orders. */
    val MIGRATION_14_15 = object : androidx.room.migration.Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `suppliers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT NOT NULL, `email` TEXT NOT NULL, `address` TEXT NOT NULL, `notes` TEXT NOT NULL, `isActive` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_suppliers_name` ON `suppliers` (`name`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `purchase_orders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `supplierId` INTEGER NOT NULL, `status` TEXT NOT NULL, `notes` TEXT NOT NULL, `amountPaid` REAL NOT NULL, `createdAt` INTEGER NOT NULL, `orderedAt` INTEGER NOT NULL, `receivedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchase_orders_supplierId` ON `purchase_orders` (`supplierId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchase_orders_status` ON `purchase_orders` (`status`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `purchase_order_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `poId` INTEGER NOT NULL, `productId` INTEGER NOT NULL, `productName` TEXT NOT NULL, `quantity` REAL NOT NULL, `receivedQty` REAL NOT NULL, `unitCost` REAL NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchase_order_items_poId` ON `purchase_order_items` (`poId`)")
        }
    }

    /** v15 → v16: FIFO batch costing. Existing stock simply has no batches yet; it is costed at the
     *  product's cost price until new deliveries create batches. */
    val MIGRATION_15_16 = object : androidx.room.migration.Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE sale_items ADD COLUMN costTotal REAL NOT NULL DEFAULT 0.0")
            db.execSQL("CREATE TABLE IF NOT EXISTS `stock_batches` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `productId` INTEGER NOT NULL, `receivedAt` INTEGER NOT NULL, `quantity` REAL NOT NULL, `remaining` REAL NOT NULL, `unitCost` REAL NOT NULL, `source` TEXT NOT NULL, `batchNumber` TEXT NOT NULL, `expiryDate` INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_stock_batches_productId` ON `stock_batches` (`productId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_stock_batches_productId_receivedAt` ON `stock_batches` (`productId`, `receivedAt`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `sale_item_costs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `saleItemId` INTEGER NOT NULL, `batchId` INTEGER NOT NULL, `quantity` REAL NOT NULL, `unitCost` REAL NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sale_item_costs_saleItemId` ON `sale_item_costs` (`saleItemId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sale_item_costs_batchId` ON `sale_item_costs` (`batchId`)")
        }
    }

    /** v16 → v17: every stored amount becomes an exact whole number of cents (12.3400000001 → 12.34).
     *  Older versions added Double sums that drifted by fractions of a cent; this removes that drift once.
     *  Per-unit costs are left alone because a unit cost may legitimately have more than two decimals. */
    val MIGRATION_16_17 = object : androidx.room.migration.Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MONEY_COLUMNS.forEach { (table, columns) ->
                columns.forEach { col -> db.execSQL("UPDATE `$table` SET `$col` = ROUND(`$col`, 2) WHERE `$col` IS NOT NULL") }
            }
        }
    }

    /**
     * Cash-up accuracy: expenses can be marked as paid from the drawer, sales remember when they were refunded or
     * voided, and shifts keep what was paid out and refunded. Existing rows keep 0 / false (nothing is guessed).
     */
    val MIGRATION_17_18 = object : androidx.room.migration.Migration(17, 18) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE expenses ADD COLUMN paidFromDrawer INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE sales ADD COLUMN statusChangedAt INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE shifts ADD COLUMN cashPaidOut REAL NOT NULL DEFAULT 0.0")
            db.execSQL("ALTER TABLE shifts ADD COLUMN cashRefunded REAL NOT NULL DEFAULT 0.0")
        }
    }

    /** SQL that fills the cents columns of every existing sale from its decimal amounts. Shared with the test. */
    const val BACKFILL_SALE_CENTS =
        "UPDATE sales SET totalCents = CAST(ROUND(totalAmount * 100) AS INTEGER), cashPortionCents = CAST(ROUND(cashPortion * 100) AS INTEGER)"

    /**
     * v18 → v19, phase 1 of whole-cent money: sales get exact integer copies of the total and the cash share. The old
     * decimal columns are untouched, so nothing can be lost and an older build's data still reads the same.
     */
    val MIGRATION_18_19 = object : androidx.room.migration.Migration(18, 19) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE sales ADD COLUMN totalCents INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE sales ADD COLUMN cashPortionCents INTEGER NOT NULL DEFAULT 0")
            db.execSQL(BACKFILL_SALE_CENTS)
        }
    }

    /** The shadow ledger table, exactly as Room expects it for `LedgerEntry`. Shared with the test that compares it to Room's own. */
    const val CREATE_LEDGER_TABLE =
        "CREATE TABLE IF NOT EXISTS `ledger_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `kind` TEXT NOT NULL, " +
        "`saleId` INTEGER NOT NULL, `receipt` TEXT NOT NULL, `cents` INTEGER NOT NULL, `cashCents` INTEGER NOT NULL, `method` TEXT NOT NULL)"
    const val CREATE_LEDGER_INDEX = "CREATE INDEX IF NOT EXISTS `index_ledger_entries_saleId` ON `ledger_entries` (`saleId`)"

    /** Gives every sale that already exists its ledger lines (a sale line, plus a reversal for refunded or voided ones). */
    val BACKFILL_LEDGER = listOf(
        "INSERT INTO ledger_entries (at, kind, saleId, receipt, cents, cashCents, method) " +
            "SELECT createdAt, 'SALE', id, receiptNumber, CAST(ROUND(totalAmount * 100) AS INTEGER), CAST(ROUND(cashPortion * 100) AS INTEGER), paymentMethod FROM sales",
        "INSERT INTO ledger_entries (at, kind, saleId, receipt, cents, cashCents, method) " +
            "SELECT CASE WHEN statusChangedAt > 0 THEN statusChangedAt ELSE createdAt END, 'REVERSAL', id, receiptNumber, " +
            "-CAST(ROUND(totalAmount * 100) AS INTEGER), -CAST(ROUND(cashPortion * 100) AS INTEGER), paymentMethod FROM sales WHERE status <> 'COMPLETED'"
    )

    /**
     * v19 → v20: the shadow ledger (see `LedgerEntry`). A new table only: nothing existing is touched, and sales that are
     * already recorded get their ledger lines so the new check starts from a true picture.
     */
    val MIGRATION_19_20 = object : androidx.room.migration.Migration(19, 20) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(CREATE_LEDGER_TABLE)
            db.execSQL(CREATE_LEDGER_INDEX)
            BACKFILL_LEDGER.forEach { db.execSQL(it) }
        }
    }

    /**
     * v20 → v21: `sale_items.stockApplied`, the units a sale really took off stock (-1 = all of them, which is what every
     * existing row did). Lets a refund of a till sale that was applied while stock was short give back only what was taken.
     */
    val MIGRATION_20_21 = object : androidx.room.migration.Migration(20, 21) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE sale_items ADD COLUMN stockApplied INTEGER NOT NULL DEFAULT -1")
        }
    }

    /**
     * v21 → v22: units of measure. `uoms` is the managed unit list; `product_units` holds each product's pack sizes
     * (1 carton = 24 pcs). Stock and sales stay in the product's base unit, so no existing row changes. The default units
     * are added by UomRepository.ensureDefaults(), the same way for new and upgraded installs.
     */
    val MIGRATION_21_22 = object : androidx.room.migration.Migration(21, 22) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `uoms` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `code` TEXT NOT NULL, `name` TEXT NOT NULL, `isActive` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_uoms_code` ON `uoms` (`code`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `product_units` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `productId` INTEGER NOT NULL, `unitCode` TEXT NOT NULL, `factor` INTEGER NOT NULL, `sellable` INTEGER NOT NULL, `purchasable` INTEGER NOT NULL, FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_units_productId` ON `product_units` (`productId`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_product_units_productId_unitCode` ON `product_units` (`productId`, `unitCode`)")
        }
    }

    /** Pack price, pack barcode and pack cost on [ProductUnit] (units of measure 2.0). Safe to run twice. */
    val MIGRATION_22_23 = object : androidx.room.migration.Migration(22, 23) {
        override fun migrate(db: SupportSQLiteDatabase) {
            fun has(col: String): Boolean = db.query("PRAGMA table_info(`product_units`)").use { c ->
                val i = c.getColumnIndex("name"); var found = false
                while (c.moveToNext()) if (c.getString(i) == col) found = true
                found
            }
            if (!has("price")) db.execSQL("ALTER TABLE `product_units` ADD COLUMN `price` REAL NOT NULL DEFAULT 0.0")
            if (!has("barcode")) db.execSQL("ALTER TABLE `product_units` ADD COLUMN `barcode` TEXT NOT NULL DEFAULT ''")
            if (!has("cost")) db.execSQL("ALTER TABLE `product_units` ADD COLUMN `cost` REAL NOT NULL DEFAULT 0.0")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_units_barcode` ON `product_units` (`barcode`)")
        }
    }

    /**
     * Stock movement history. Creates the two tables and writes one OPENING line per product that has stock now, so
     * the history starts from what the shop already had. Earlier history cannot be recovered. Safe to run twice.
     */
    val MIGRATION_23_24 = object : androidx.room.migration.Migration(23, 24) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `stock_movements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `productId` INTEGER NOT NULL, `at` INTEGER NOT NULL, `delta` REAL NOT NULL, `reason` TEXT NOT NULL, `ref` INTEGER NOT NULL, `stockAfter` REAL NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_stock_movements_productId_at` ON `stock_movements` (`productId`, `at`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_stock_movements_reason` ON `stock_movements` (`reason`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `stock_context` (`id` INTEGER NOT NULL, `reason` TEXT NOT NULL, `ref` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("INSERT OR IGNORE INTO `stock_context` (`id`, `reason`, `ref`) VALUES (1, '', 0)")
            val empty = db.query("SELECT COUNT(*) FROM stock_movements").use { it.moveToFirst() && it.getLong(0) == 0L }
            if (empty) db.execSQL(
                "INSERT INTO stock_movements (productId, at, delta, reason, ref, stockAfter) " +
                    "SELECT id, CAST(strftime('%s','now') AS INTEGER) * 1000, " +
                    "CASE WHEN isWeighed = 1 THEN stockKg ELSE stock END, 'OPENING', 0, " +
                    "CASE WHEN isWeighed = 1 THEN stockKg ELSE stock END FROM products " +
                    "WHERE (isWeighed = 0 AND stock != 0) OR (isWeighed = 1 AND stockKg != 0)"
            )
        }
    }

    /** Stock losses and stock counts (counting sessions with owner/manager approval). Safe to run twice. */
    val MIGRATION_24_25 = object : androidx.room.migration.Migration(24, 25) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `stock_losses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `productId` INTEGER NOT NULL, `productName` TEXT NOT NULL, `quantity` REAL NOT NULL, `reason` TEXT NOT NULL, `note` TEXT NOT NULL, `unitCost` REAL NOT NULL, `costValue` REAL NOT NULL, `at` INTEGER NOT NULL, `recordedBy` TEXT NOT NULL, `reviewed` INTEGER NOT NULL, `reviewedBy` TEXT NOT NULL, `reviewedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_stock_losses_productId` ON `stock_losses` (`productId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_stock_losses_at` ON `stock_losses` (`at`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `stock_counts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `createdBy` TEXT NOT NULL, `submittedAt` INTEGER NOT NULL, `decidedAt` INTEGER NOT NULL, `decidedBy` TEXT NOT NULL, `note` TEXT NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `stock_count_lines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `countId` INTEGER NOT NULL, `productId` INTEGER NOT NULL, `productName` TEXT NOT NULL, `expected` REAL NOT NULL, `counted` REAL NOT NULL, `unitCost` REAL NOT NULL, `weighed` INTEGER NOT NULL, `countedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_stock_count_lines_countId_productId` ON `stock_count_lines` (`countId`, `productId`)")
        }
    }

    val MIGRATION_25_26 = object : androidx.room.migration.Migration(25, 26) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `supplier_payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `supplierId` INTEGER NOT NULL, `poId` INTEGER NOT NULL, `cents` INTEGER NOT NULL, `at` INTEGER NOT NULL, `note` TEXT NOT NULL, `recordedBy` TEXT NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_supplier_payments_supplierId` ON `supplier_payments` (`supplierId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_supplier_payments_at` ON `supplier_payments` (`at`)")
        }
    }

    val MIGRATION_26_27 = object : androidx.room.migration.Migration(26, 27) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `journal_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `sourceType` TEXT NOT NULL, `sourceId` INTEGER NOT NULL, `memo` TEXT NOT NULL, `reversesId` INTEGER NOT NULL, `postedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_journal_entries_sourceType_sourceId` ON `journal_entries` (`sourceType`, `sourceId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_journal_entries_at` ON `journal_entries` (`at`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `journal_lines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `entryId` INTEGER NOT NULL, `account` TEXT NOT NULL, `debit` INTEGER NOT NULL, `credit` INTEGER NOT NULL, FOREIGN KEY(`entryId`) REFERENCES `journal_entries`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_journal_lines_entryId` ON `journal_lines` (`entryId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_journal_lines_account` ON `journal_lines` (`account`)")
        }
    }

    val MIGRATION_27_28 = object : androidx.room.migration.Migration(27, 28) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Every payment saved so far came from an SMS, so the default is the honest value. Safe to run twice.
            val has = db.query("PRAGMA table_info(`mpesa_payments`)").use { c ->
                val n = c.getColumnIndex("name"); var f = false
                while (c.moveToNext()) if (c.getString(n) == "source") f = true
                f
            }
            if (!has) db.execSQL("ALTER TABLE `mpesa_payments` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'SMS'")
        }
    }

    val MIGRATION_28_29 = object : androidx.room.migration.Migration(28, 29) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `mpesa_settlements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `grossCents` INTEGER NOT NULL, `feeCents` INTEGER NOT NULL, `note` TEXT NOT NULL, `recordedBy` TEXT NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_mpesa_settlements_at` ON `mpesa_settlements` (`at`)")
        }
    }

    val MIGRATION_29_30 = object : androidx.room.migration.Migration(29, 30) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `mpesa_refunds_sent` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `saleId` INTEGER NOT NULL, `cents` INTEGER NOT NULL, `note` TEXT NOT NULL, `at` INTEGER NOT NULL, `recordedBy` TEXT NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_mpesa_refunds_sent_saleId` ON `mpesa_refunds_sent` (`saleId`)")
        }
    }

    val MIGRATION_30_31 = object : androidx.room.migration.Migration(30, 31) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val has = db.query("PRAGMA table_info(`products`)").use { c ->
                val n = c.getColumnIndex("name"); var f = false
                while (c.moveToNext()) if (c.getString(n) == "maxStock") f = true
                f
            }
            if (!has) db.execSQL("ALTER TABLE `products` ADD COLUMN `maxStock` INTEGER NOT NULL DEFAULT 0")
        }
    }

    val MIGRATION_31_32 = object : androidx.room.migration.Migration(31, 32) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val has = db.query("PRAGMA table_info(`products`)").use { c ->
                val n = c.getColumnIndex("name"); var f = false
                while (c.moveToNext()) if (c.getString(n) == "isFavorite") f = true
                f
            }
            if (!has) db.execSQL("ALTER TABLE `products` ADD COLUMN `isFavorite` INTEGER NOT NULL DEFAULT 0")
        }
    }

    val MIGRATION_32_33 = object : androidx.room.migration.Migration(32, 33) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `closed_periods` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `month` TEXT NOT NULL, `closedAt` INTEGER NOT NULL, `closedBy` TEXT NOT NULL, `netProfitCents` INTEGER NOT NULL, `debitsCents` INTEGER NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_closed_periods_month` ON `closed_periods` (`month`)")
        }
    }

    val MIGRATION_33_34 = object : androidx.room.migration.Migration(33, 34) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val has = db.query("PRAGMA table_info(`sale_items`)").use { c ->
                val n = c.getColumnIndex("name"); var f = false
                while (c.moveToNext()) if (c.getString(n) == "stockAppliedKg") f = true
                f
            }
            if (!has) db.execSQL("ALTER TABLE `sale_items` ADD COLUMN `stockAppliedKg` REAL NOT NULL DEFAULT -1.0")
        }
    }

    val MIGRATION_34_35 = object : androidx.room.migration.Migration(34, 35) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `branch_days` (`branchId` TEXT NOT NULL, `day` TEXT NOT NULL, `branchName` TEXT NOT NULL, `sales` INTEGER NOT NULL, `takingsCents` INTEGER NOT NULL, `grossProfitCents` INTEGER NOT NULL, `costKnown` INTEGER NOT NULL, `expensesCents` INTEGER NOT NULL, `vatCents` INTEGER NOT NULL, `importedAt` INTEGER NOT NULL, PRIMARY KEY(`branchId`, `day`))")
        }
    }

    /** Whole-amount money columns (not per-unit costs). Used by [MIGRATION_16_17] and its test. */
    val MONEY_COLUMNS: List<Pair<String, List<String>>> = listOf(
        "products" to listOf("price", "pricePerKg"),
        "sales" to listOf("subtotal", "taxAmount", "discountAmount", "totalAmount", "amountPaid", "changeGiven", "cashPortion"),
        "sale_items" to listOf("unitPrice", "discountAmount", "taxAmount", "lineTotal", "costTotal"),
        "customers" to listOf("creditBalance", "totalPurchases"),
        "credit_transactions" to listOf("amount", "balanceAfter"),
        "expenses" to listOf("amount"),
        "mpesa_payments" to listOf("amount"),
        "purchase_orders" to listOf("amountPaid"),
        "shifts" to listOf("openingFloat", "closingFloat", "totalCashSales", "totalMpesaSales", "totalCardSales",
            "totalSales", "totalDiscounts", "expectedCash", "cashDiscrepancy")
    )

    val ALL = arrayOf(MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26, MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29, MIGRATION_29_30, MIGRATION_30_31, MIGRATION_31_32, MIGRATION_32_33, MIGRATION_33_34, MIGRATION_34_35)
}

class AppTypeConverters {
    @TypeConverter fun fromPaymentMethod(v: PaymentMethod): String = v.name
    @TypeConverter fun toPaymentMethod(v: String): PaymentMethod = PaymentMethod.valueOf(v)
    @TypeConverter fun fromSaleStatus(v: SaleStatus): String = v.name
    @TypeConverter fun toSaleStatus(v: String): SaleStatus = SaleStatus.valueOf(v)
    @TypeConverter fun fromUserRole(v: UserRole): String = v.name
    @TypeConverter fun toUserRole(v: String): UserRole = UserRole.valueOf(v)
    @TypeConverter fun fromExpenseCategory(v: ExpenseCategory): String = v.name
    @TypeConverter fun toExpenseCategory(v: String): ExpenseCategory = ExpenseCategory.valueOf(v)
    @TypeConverter fun fromShiftStatus(v: ShiftStatus): String = v.name
    @TypeConverter fun toShiftStatus(v: String): ShiftStatus = ShiftStatus.valueOf(v)
    @TypeConverter fun fromPoStatus(v: PurchaseOrderStatus): String = v.name
    @TypeConverter fun toPoStatus(v: String): PurchaseOrderStatus = PurchaseOrderStatus.valueOf(v)
}

class DatabaseCallback @Inject constructor() : RoomDatabase.Callback() {
    /** Every time the database opens: make sure the stock-history triggers exist (a restored backup would not have them). */
    override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        if (!db.isReadOnly) { StockTriggers.install(db); LedgerTriggers.install(db) }
    }

    override fun onCreate(db: SupportSQLiteDatabase) {
        super.onCreate(db)
        // SHA-256("1234") — will auto-upgrade to Argon2id on first login
        val pinHash = "03ac674216f3e15c761ee1a5e255f067953623c8b388b4459e13f978d7c846f4"
        db.execSQL("""INSERT INTO users (username, pinHash, displayName, role, isActive, createdAt)
               VALUES ('admin', '$pinHash', 'Owner', 'OWNER', 1, ${System.currentTimeMillis()})""")
        val now = System.currentTimeMillis()
        db.execSQL("""INSERT INTO products (barcode, sku, name, description, price, costPrice, stock, lowStockThreshold, category, unit, taxRate, supplierName, supplierPhone, reorderQuantity, batchNumber, expiryDate, isActive, createdAt, updatedAt)
            VALUES
            ('6001007519173','DRK001','Coca-Cola 500ml','',50.0,35.0,48,10,'Drinks','pcs',0.16,'','',0,'',0,1,$now,$now),
            ('6009705182370','SNK001','Lays Chips 50g','',30.0,20.0,60,10,'Snacks','pcs',0.16,'','',0,'',0,1,$now,$now),
            ('6001255035069','SNK002','Mentos Roll','',15.0,9.0,100,20,'Snacks','pcs',0.0,'','',0,'',0,1,$now,$now),
            ('6003132024014','PCA001','Vaseline 250ml','',120.0,80.0,25,5,'Personal Care','pcs',0.16,'','',0,'',0,1,$now,$now),
            ('5000159484695','CIG001','Marlboro Red 20s','',350.0,280.0,40,5,'Cigarettes','pcs',0.0,'','',0,'',0,1,$now,$now)""")
    }
}

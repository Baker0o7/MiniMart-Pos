package com.minimart.pos.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A write-off of stock (expired, damaged, theft, wastage). Recording one takes the stock down at once; an owner or
 * manager reviews it afterwards. [costValue] is what the goods cost (oldest batches first), so the loss shows at cost.
 */
@Entity(tableName = "stock_losses", indices = [Index("productId"), Index("at")])
data class StockLoss(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val productName: String,
    val quantity: Double,
    /** A [com.minimart.pos.util.LossReason] code. */
    val reason: String,
    val note: String,
    val unitCost: Double,
    val costValue: Double,
    val at: Long,
    val recordedBy: String,
    val reviewed: Boolean,
    val reviewedBy: String,
    val reviewedAt: Long
)

/** A stock take: a counting session. Stock changes only when an owner or manager approves it. */
@Entity(tableName = "stock_counts")
data class StockCount(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** OPEN (counting), SUBMITTED (waiting for approval), APPROVED, REJECTED or CANCELLED. */
    val status: String,
    val createdAt: Long,
    val createdBy: String,
    val submittedAt: Long,
    val decidedAt: Long,
    val decidedBy: String,
    val note: String
) {
    object Status { const val OPEN = "OPEN"; const val SUBMITTED = "SUBMITTED"; const val APPROVED = "APPROVED"; const val REJECTED = "REJECTED"; const val CANCELLED = "CANCELLED" }
}

/** One product counted in a stock take. [expected] is what the books said when it was counted. */
@Entity(tableName = "stock_count_lines", indices = [Index(value = ["countId", "productId"], unique = true)])
data class StockCountLine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val countId: Long,
    val productId: Long,
    val productName: String,
    val expected: Double,
    val counted: Double,
    val unitCost: Double,
    val weighed: Boolean,
    val countedAt: Long
)

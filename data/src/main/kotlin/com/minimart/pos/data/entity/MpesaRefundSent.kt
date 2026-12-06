package com.minimart.pos.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** The M-Pesa part of a refunded or voided sale was sent back to the customer. One row per sale, so it cannot be paid twice. */
@Entity(tableName = "mpesa_refunds_sent", indices = [Index(value = ["saleId"], unique = true)])
data class MpesaRefundSent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val saleId: Long,
    val cents: Long,
    /** M-Pesa code of the refund, or a short note such as "paid in cash". */
    val note: String,
    val at: Long,
    val recordedBy: String
)

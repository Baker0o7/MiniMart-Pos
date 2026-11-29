package com.minimart.pos.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One dated payment to a supplier against a purchase order, in whole cents. Orders also keep a running
 * `amountPaid`; payments made before this table existed have no row, which the supplier statement shows as "earlier payments".
 */
@Entity(tableName = "supplier_payments", indices = [Index("supplierId"), Index("at")])
data class SupplierPaymentRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val supplierId: Long,
    val poId: Long,
    val cents: Long,
    val at: Long,
    val note: String,
    val recordedBy: String
)

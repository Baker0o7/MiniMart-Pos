package com.minimart.pos.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.minimart.pos.data.entity.SupplierPaymentRow

@Dao
interface SupplierPaymentDao {
    @Insert suspend fun insert(row: SupplierPaymentRow): Long

    @Query("SELECT * FROM supplier_payments WHERE supplierId = :supplierId ORDER BY at ASC, id ASC")
    suspend fun forSupplier(supplierId: Long): List<SupplierPaymentRow>

    @Query("SELECT COALESCE(SUM(cents), 0) FROM supplier_payments WHERE at >= :start AND at < :end")
    suspend fun totalBetween(start: Long, end: Long): Long
}

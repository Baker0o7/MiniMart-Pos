package com.minimart.pos.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.minimart.pos.data.entity.MpesaRefundSent

@Dao
interface MpesaRefundDao {
    /** Returns -1 when this sale's refund was already recorded. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(row: MpesaRefundSent): Long

    @Query("SELECT * FROM mpesa_refunds_sent") suspend fun all(): List<MpesaRefundSent>
}

package com.minimart.pos.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.minimart.pos.data.entity.MpesaSettlement
import kotlinx.coroutines.flow.Flow

@Dao
interface MpesaSettlementDao {
    @Insert suspend fun insert(row: MpesaSettlement): Long

    @Query("SELECT * FROM mpesa_settlements WHERE at >= :start ORDER BY at DESC, id DESC")
    fun since(start: Long): Flow<List<MpesaSettlement>>
}

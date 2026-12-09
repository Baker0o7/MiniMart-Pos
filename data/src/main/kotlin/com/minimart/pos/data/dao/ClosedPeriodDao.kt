package com.minimart.pos.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.minimart.pos.data.entity.ClosedPeriod

@Dao
interface ClosedPeriodDao {
    @Insert suspend fun insert(p: ClosedPeriod): Long

    @Query("SELECT * FROM closed_periods ORDER BY month DESC")
    suspend fun all(): List<ClosedPeriod>

    @Query("SELECT month FROM closed_periods")
    suspend fun months(): List<String>
}

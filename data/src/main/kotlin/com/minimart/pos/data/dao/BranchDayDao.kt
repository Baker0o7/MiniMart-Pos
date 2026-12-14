package com.minimart.pos.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.minimart.pos.data.entity.BranchDay

@Dao
interface BranchDayDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(rows: List<BranchDay>)

    @Query("SELECT * FROM branch_days WHERE day >= :from AND day <= :to")
    suspend fun between(from: String, to: String): List<BranchDay>

    @Query("SELECT * FROM branch_days WHERE day = (SELECT MAX(day) FROM branch_days b WHERE b.branchId = branch_days.branchId) ORDER BY branchName")
    suspend fun latestPerBranch(): List<BranchDay>

    @Query("DELETE FROM branch_days WHERE branchId = :branchId")
    suspend fun removeBranch(branchId: String)

    @Query("DELETE FROM branch_days WHERE day < :before")
    suspend fun pruneBefore(before: String)
}

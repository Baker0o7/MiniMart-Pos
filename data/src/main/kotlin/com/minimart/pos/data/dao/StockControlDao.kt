package com.minimart.pos.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.minimart.pos.data.entity.StockCount
import com.minimart.pos.data.entity.StockCountLine
import com.minimart.pos.data.entity.StockLoss
import kotlinx.coroutines.flow.Flow

@Dao
interface StockControlDao {
    // ---- losses ----
    @Insert suspend fun insertLoss(loss: StockLoss): Long

    @Query("SELECT * FROM stock_losses WHERE at >= :since ORDER BY at DESC, id DESC")
    fun lossesSince(since: Long): Flow<List<StockLoss>>

    @Query("SELECT COUNT(*) FROM stock_losses WHERE reviewed = 0")
    fun unreviewedLossCount(): Flow<Int>

    @Query("UPDATE stock_losses SET reviewed = 1, reviewedBy = :by, reviewedAt = :at WHERE id = :id AND reviewed = 0")
    suspend fun markLossReviewed(id: Long, by: String, at: Long): Int

    @Query("UPDATE stock_losses SET reviewed = 1, reviewedBy = :by, reviewedAt = :at WHERE reviewed = 0")
    suspend fun markAllLossesReviewed(by: String, at: Long): Int

    // ---- counts ----
    @Insert suspend fun insertCount(count: StockCount): Long

    @Query("SELECT * FROM stock_counts ORDER BY createdAt DESC, id DESC")
    fun counts(): Flow<List<StockCount>>

    @Query("SELECT * FROM stock_counts WHERE id = :id")
    suspend fun getCount(id: Long): StockCount?

    @Query("SELECT * FROM stock_counts WHERE id = :id")
    fun observeCount(id: Long): Flow<StockCount?>

    /** Moves a count to a new status only from the expected old one, so a double tap cannot approve twice. */
    @Query("UPDATE stock_counts SET status = :to, submittedAt = CASE WHEN :to = 'SUBMITTED' THEN :at ELSE submittedAt END, " +
        "decidedAt = CASE WHEN :to IN ('APPROVED','REJECTED','CANCELLED') THEN :at ELSE decidedAt END, " +
        "decidedBy = CASE WHEN :to IN ('APPROVED','REJECTED','CANCELLED') THEN :by ELSE decidedBy END, " +
        "note = CASE WHEN :note != '' THEN :note ELSE note END WHERE id = :id AND status = :from")
    suspend fun moveCount(id: Long, from: String, to: String, at: Long, by: String, note: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLine(line: StockCountLine): Long

    @Query("SELECT * FROM stock_count_lines WHERE countId = :countId ORDER BY productName COLLATE NOCASE")
    fun lines(countId: Long): Flow<List<StockCountLine>>

    @Query("SELECT * FROM stock_count_lines WHERE countId = :countId")
    suspend fun linesOnce(countId: Long): List<StockCountLine>

    @Query("SELECT * FROM stock_count_lines WHERE countId = :countId AND productId = :productId")
    suspend fun lineFor(countId: Long, productId: Long): StockCountLine?

    @Query("DELETE FROM stock_count_lines WHERE id = :id AND countId IN (SELECT id FROM stock_counts WHERE status = 'OPEN')")
    suspend fun deleteLine(id: Long): Int
}

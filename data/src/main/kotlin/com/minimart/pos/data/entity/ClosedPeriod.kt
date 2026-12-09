package com.minimart.pos.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A month the owner has closed. Closed months are final: database triggers refuse any change or removal, and the ledger
 * books late records on the first open day instead (see PeriodClose). [month] is "2026-11"; the two totals are what the
 * books showed at closing, kept so a later report can be checked against them.
 */
@Entity(tableName = "closed_periods", indices = [Index(value = ["month"], unique = true)])
data class ClosedPeriod(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val month: String,
    val closedAt: Long,
    val closedBy: String,
    val netProfitCents: Long,
    val debitsCents: Long
)

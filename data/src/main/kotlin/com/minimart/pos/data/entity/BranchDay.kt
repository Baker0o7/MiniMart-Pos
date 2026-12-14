package com.minimart.pos.data.entity

import androidx.room.Entity

/**
 * One day of another branch's figures, taken from a summary file the owner imported. It holds totals only (no customers,
 * products or staff). Importing the same day again replaces it, so re-sending a file is harmless.
 */
@Entity(tableName = "branch_days", primaryKeys = ["branchId", "day"])
data class BranchDay(
    val branchId: String,
    /** ISO day, "2026-12-14". */
    val day: String,
    val branchName: String,
    val sales: Int,
    val takingsCents: Long,
    val grossProfitCents: Long,
    val costKnown: Boolean,
    val expensesCents: Long,
    val vatCents: Long,
    val importedAt: Long
)

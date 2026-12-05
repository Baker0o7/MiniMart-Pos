package com.minimart.pos.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A payout Safaricom made to the owner, in whole cents. [grossCents] left the M-Pesa balance; [feeCents] was charges. */
@Entity(tableName = "mpesa_settlements", indices = [Index("at")])
data class MpesaSettlement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val grossCents: Long,
    val feeCents: Long,
    val note: String,
    val recordedBy: String
)

package com.minimart.pos.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One posted accounting entry. Entries are append-only: database triggers refuse any update or delete, so a mistake
 * is fixed with a reversing entry ([reversesId]), never by editing history. ([sourceType], [sourceId]) is unique, so
 * the same sale, expense or payment can never be posted twice.
 */
@Entity(tableName = "journal_entries", indices = [Index(value = ["sourceType", "sourceId"], unique = true), Index("at")])
data class JournalEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val sourceType: String,
    val sourceId: Long,
    val memo: String,
    /** The entry this one undoes, or 0. */
    val reversesId: Long = 0L,
    val postedAt: Long = System.currentTimeMillis()
)

/** One debit or credit of an entry, in whole cents. */
@Entity(
    tableName = "journal_lines",
    foreignKeys = [ForeignKey(entity = JournalEntry::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.NO_ACTION)],
    indices = [Index("entryId"), Index("account")]
)
data class JournalLineRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryId: Long,
    val account: String,
    val debit: Long,
    val credit: Long
)

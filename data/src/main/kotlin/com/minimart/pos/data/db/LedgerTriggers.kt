package com.minimart.pos.data.db

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Makes the journal append-only: no code path (a screen, a sync, a bug) can change or remove a posted entry. A correction
 * is a new reversing entry. Created every time the database opens, like [StockTriggers], so a restored backup keeps them.
 */
object LedgerTriggers {
    val STATEMENTS = listOf(
        "CREATE TRIGGER IF NOT EXISTS trg_journal_entries_no_update BEFORE UPDATE ON journal_entries BEGIN SELECT RAISE(ABORT, 'Posted accounting entries cannot be changed. Post a reversal instead.'); END",
        "CREATE TRIGGER IF NOT EXISTS trg_journal_entries_no_delete BEFORE DELETE ON journal_entries BEGIN SELECT RAISE(ABORT, 'Posted accounting entries cannot be deleted. Post a reversal instead.'); END",
        "CREATE TRIGGER IF NOT EXISTS trg_journal_lines_no_update BEFORE UPDATE ON journal_lines BEGIN SELECT RAISE(ABORT, 'Posted accounting entries cannot be changed. Post a reversal instead.'); END",
        "CREATE TRIGGER IF NOT EXISTS trg_journal_lines_no_delete BEFORE DELETE ON journal_lines BEGIN SELECT RAISE(ABORT, 'Posted accounting entries cannot be deleted. Post a reversal instead.'); END",
        "CREATE TRIGGER IF NOT EXISTS trg_closed_periods_no_update BEFORE UPDATE ON closed_periods BEGIN SELECT RAISE(ABORT, 'A closed month cannot be changed.'); END",
        "CREATE TRIGGER IF NOT EXISTS trg_closed_periods_no_delete BEFORE DELETE ON closed_periods BEGIN SELECT RAISE(ABORT, 'A closed month cannot be reopened.'); END"
    )

    fun install(db: SupportSQLiteDatabase) { STATEMENTS.forEach { db.execSQL(it) } }
}

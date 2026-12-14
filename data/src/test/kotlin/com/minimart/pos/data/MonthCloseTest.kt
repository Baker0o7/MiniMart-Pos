package com.minimart.pos.data

import com.minimart.pos.data.entity.Expense
import com.minimart.pos.data.entity.ExpenseCategory
import com.minimart.pos.data.repository.LedgerAction
import com.minimart.pos.data.repository.LedgerRepository
import com.minimart.pos.util.JournalBuilder
import com.minimart.pos.util.PeriodClose
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MonthCloseTest : DbTestBase() {
    private val z = ZoneId.systemDefault()
    private fun at(m: Int, d: Int) = ZonedDateTime.of(2026, m, d, 12, 0, 0, 0, z).toInstant().toEpochMilli()
    private val now get() = at(12, 5)
    private fun repo() = LedgerRepository(db)
    private suspend fun expense(title: String, cents: Double, on: Long) =
        db.expenseDao().insertExpense(Expense(title = title, amount = cents, category = ExpenseCategory.RENT, createdAt = on))

    @Test fun aFinishedMonthCanBeClosedAndStaysClosedForGood() = runBlocking {
        expense("Rent Oct", 500.0, at(10, 3)); expense("Rent Nov", 600.0, at(11, 3))
        val r = repo()
        assertEquals("2026-10", r.nextToClose(now, z))
        assertTrue(r.closeNextMonth("owner", now, z) is LedgerAction.Done)
        assertEquals("2026-11", r.nextToClose(now, z))
        assertTrue(r.closeNextMonth("owner", now, z) is LedgerAction.Done)
        assertNull(r.nextToClose(now, z))                                   // December is still running
        assertEquals(listOf("2026-11", "2026-10"), r.closedMonths().map { it.month })
        assertEquals(-50_000L, r.closedMonths().last().netProfitCents)
        try { db.openHelper.writableDatabase.execSQL("DELETE FROM closed_periods"); fail("a closed month must not be reopened") } catch (e: Exception) { assertTrue(e.message!!.contains("cannot be reopened")) }
    }

    @Test fun aLateRecordIsBookedOnTheFirstOpenDayWithItsRealDateInTheMemo() = runBlocking {
        expense("Rent Oct", 500.0, at(10, 3))
        val r = repo()
        r.closeNextMonth("owner", now, z)
        val late = expense("Forgotten October bill", 80.0, at(10, 20))
        r.post()
        val e = db.journalDao().entries(0, Long.MAX_VALUE, 50).first { it.sourceId == late }
        assertEquals(PeriodClose.endOf("2026-10", z), e.at)
        assertTrue(e.memo.contains("2026-10-20"))
        // October's own figures did not move.
        assertEquals(-50_000L, r.closedMonths().single().netProfitCents)
        // The late bill landed in November, the first open month.
        assertEquals(8_000L, r.trialBalance(PeriodClose.endOf("2026-10", z), PeriodClose.endOf("2026-11", z)).sumOf { it.debit })
    }

    @Test fun nothingToCloseBeforeAnyEntryExists() = runBlocking {
        val a = repo().closeNextMonth("owner", now, z)
        assertTrue(a is LedgerAction.Refused)
    }

    @Test fun anExpenseCanBeReversedOnceAndTheOriginalIsUntouched() = runBlocking {
        val id = expense("Rent typed twice", 500.0, at(12, 1))
        val r = repo(); r.post()
        val entry = db.journalDao().entries(0, Long.MAX_VALUE, 10).single { it.sourceId == id }
        val done = r.reverseEntry(entry.id, "Typed twice", now)
        assertTrue(done is LedgerAction.Done)
        assertTrue(r.reverseEntry(entry.id, "again", now) is LedgerAction.Refused)
        val journal = r.journal(0, Long.MAX_VALUE, 10)
        assertTrue(journal.first { it.entry.id == entry.id }.reversed)
        val rev = journal.first { it.entry.sourceType == JournalBuilder.MANUAL_REVERSAL }
        assertEquals(entry.id, rev.entry.reversesId); assertTrue(rev.entry.memo.contains("Typed twice"))
        // The rent account nets to zero after the reversal.
        assertTrue(r.trialBalance().filter { it.account.code == com.minimart.pos.util.Accounts.expense("RENT") }.all { it.balance == 0L })
        // The original entry is physically unchanged and cannot be edited.
        try { db.openHelper.writableDatabase.execSQL("UPDATE journal_entries SET memo = 'x' WHERE id = ${entry.id}"); fail() } catch (e: Exception) { assertTrue(e.message!!.contains("cannot be changed")) }
    }

    @Test fun aSaleCannotBeReversedByHand() = runBlocking {
        val r = repo()
        val id = db.journalDao().insertEntry(com.minimart.pos.data.entity.JournalEntry(at = 1, sourceType = JournalBuilder.SALE, sourceId = 1, memo = "Sale"))
        assertTrue(r.reverseEntry(id, "oops", now) is LedgerAction.Refused)
    }
}

class Migration32To33Test : DbTestBase() {
    @Test fun createsClosedPeriodsAndRunsTwice() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx).name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(32) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build())
        val sdb = helper.writableDatabase
        com.minimart.pos.data.db.AppMigrations.MIGRATION_32_33.migrate(sdb)
        com.minimart.pos.data.db.AppMigrations.MIGRATION_32_33.migrate(sdb)
        sdb.execSQL("INSERT INTO closed_periods (month, closedAt, closedBy, netProfitCents, debitsCents) VALUES ('2026-10', 1, 'owner', 5, 10)")
        try { sdb.execSQL("INSERT INTO closed_periods (month, closedAt, closedBy, netProfitCents, debitsCents) VALUES ('2026-10', 2, 'x', 0, 0)"); fail("month must be unique") } catch (e: Exception) {}
        helper.close()
    }
}

class Migration33To34Test : DbTestBase() {
    @Test fun addsTheKilosColumnAndRunsTwice() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx).name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(33) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE sale_items (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, weightKg REAL NOT NULL)")
                        db.execSQL("INSERT INTO sale_items (weightKg) VALUES (2.5)")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build())
        val sdb = helper.writableDatabase
        com.minimart.pos.data.db.AppMigrations.MIGRATION_33_34.migrate(sdb)
        com.minimart.pos.data.db.AppMigrations.MIGRATION_33_34.migrate(sdb)
        sdb.query("SELECT stockAppliedKg FROM sale_items").use { c -> c.moveToFirst(); assertEquals(-1.0, c.getDouble(0), 1e-9) }
        helper.close()
    }
}


class Migration34To35Test : DbTestBase() {
    @Test fun createsTheBranchTableAndRunsTwice() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx).name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(34) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build())
        val sdb = helper.writableDatabase
        com.minimart.pos.data.db.AppMigrations.MIGRATION_34_35.migrate(sdb)
        com.minimart.pos.data.db.AppMigrations.MIGRATION_34_35.migrate(sdb)
        sdb.execSQL("INSERT INTO branch_days VALUES ('b1','2026-12-14','Mombasa',3,1000,200,1,50,10,1)")
        sdb.execSQL("INSERT OR REPLACE INTO branch_days VALUES ('b1','2026-12-14','Mombasa',4,2000,300,1,60,20,2)")
        sdb.query("SELECT COUNT(*), MAX(takingsCents) FROM branch_days").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)); assertEquals(2000L, c.getLong(1)) }
        helper.close()
    }

    @Test fun importingTheSameDayAgainReplacesIt() = kotlinx.coroutines.runBlocking {
        val dao = db.branchDayDao()
        fun row(takings: Long) = com.minimart.pos.data.entity.BranchDay("b1", "2026-12-14", "Mombasa", 3, takings, 200, true, 50, 10, 1)
        dao.upsert(listOf(row(1000), com.minimart.pos.data.entity.BranchDay("b1", "2026-12-13", "Mombasa", 1, 500, 100, true, 0, 0, 1)))
        dao.upsert(listOf(row(1500)))
        val all = dao.between("2026-12-01", "2026-12-31")
        assertEquals(2, all.size)
        assertEquals(1500L, all.first { it.day == "2026-12-14" }.takingsCents)
        dao.pruneBefore("2026-12-14")
        assertEquals(1, dao.between("2026-12-01", "2026-12-31").size)
        dao.removeBranch("b1")
        assertEquals(0, dao.between("2026-12-01", "2026-12-31").size)
    }
}

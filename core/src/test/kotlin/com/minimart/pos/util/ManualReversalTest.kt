package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class ManualReversalTest {
    private val lines = listOf(PostingLine(Accounts.expense("RENT"), debit = 5_000), PostingLine(Accounts.CASH, credit = 5_000))

    @Test fun anExpenseCanBeReversedWithAReason() = assertNull(ManualReversal.refusal(JournalBuilder.EXPENSE, 0, false, "Wrong amount"))
    @Test fun aReasonIsRequired() = assertNotNull(ManualReversal.refusal(JournalBuilder.EXPENSE, 0, false, "  "))
    @Test fun anEntryCannotBeReversedTwice() = assertNotNull(ManualReversal.refusal(JournalBuilder.EXPENSE, 0, true, "again"))
    @Test fun aReversalCannotBeReversed() {
        assertNotNull(ManualReversal.refusal(JournalBuilder.MANUAL_REVERSAL, 7, false, "x"))
        assertNotNull(ManualReversal.refusal(JournalBuilder.SALE_REVERSAL, 7, false, "x"))
        assertNotNull(ManualReversal.refusal(JournalBuilder.EXPENSE, 7, false, "x"))
    }
    @Test fun entriesFromAppRecordsAreCorrectedThere() {
        for (t in listOf(JournalBuilder.SALE, JournalBuilder.STOCK_IN, JournalBuilder.SUPPLIER_PAYMENT, JournalBuilder.CUSTOMER_PAYMENT, JournalBuilder.STOCK_LOSS, JournalBuilder.ACCOUNT_ADJUSTMENT))
            assertTrue(t, ManualReversal.refusal(t, 0, false, "x")!!.contains("Correct it there"))
    }
    @Test fun theReversalSwapsEveryLineAndStaysBalanced() {
        val d = ManualReversal.draft(12, "Rent", lines, 99L, "Typed twice")
        assertTrue(d.isBalanced)
        assertEquals(JournalBuilder.MANUAL_REVERSAL, d.sourceType); assertEquals(12L, d.sourceId); assertEquals(99L, d.at)
        assertEquals(listOf(PostingLine(Accounts.expense("RENT"), credit = 5_000), PostingLine(Accounts.CASH, debit = 5_000)), d.lines)
        assertTrue(d.memo.contains("#12") && d.memo.contains("Typed twice"))
    }
    @Test fun aLongReasonIsCut() = assertTrue(ManualReversal.draft(1, "m", lines, 0, "x".repeat(900)).memo.length < 300)
}

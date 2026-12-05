package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class MpesaSettlementTest {
    @Test fun validationRejectsBadAmounts() {
        assertNotNull(SettlementRules.validate(0, 0))
        assertNotNull(SettlementRules.validate(-5, 0))
        assertNotNull(SettlementRules.validate(1000, -1))
        assertNotNull(SettlementRules.validate(1000, 1000))
        assertNull(SettlementRules.validate(1000, 0))
        assertNull(SettlementRules.validate(100_000, 1_500))
    }

    @Test fun summaryAddsGrossFeesAndNet() {
        val s = SettlementRules.summarize(250_00, listOf(SettlementRow(1, 1000_00, 10_00), SettlementRow(2, 500_00, 5_00)))
        assertEquals(2, s.count); assertEquals(1500_00L, s.grossCents); assertEquals(15_00L, s.feeCents)
        assertEquals(1485_00L, s.netCents); assertEquals(250_00L, s.waitingCents)
    }

    @Test fun settlementEntryBalancesAndMovesMoneyOutOfMpesa() {
        val d = JournalBuilder.mpesaSettlement(7, 1, "Payout", 1000_00, 12_00)!!
        assertTrue(d.isBalanced)
        assertEquals(1000_00L, d.lines.first { it.account == Accounts.MPESA }.credit)
        assertEquals(988_00L, d.lines.first { it.account == Accounts.OTHER_FUNDS }.debit)
        assertEquals(12_00L, d.lines.first { it.account == Accounts.MPESA_FEES }.debit)
    }

    @Test fun noFeeMeansNoFeeLine() {
        val d = JournalBuilder.mpesaSettlement(1, 1, "x", 500_00, 0)!!
        assertEquals(2, d.lines.size); assertTrue(d.isBalanced)
    }

    @Test fun invalidSettlementPostsNothing() {
        assertNull(JournalBuilder.mpesaSettlement(1, 1, "x", 0, 0))
        assertNull(JournalBuilder.mpesaSettlement(1, 1, "x", 100, 100))
    }
}

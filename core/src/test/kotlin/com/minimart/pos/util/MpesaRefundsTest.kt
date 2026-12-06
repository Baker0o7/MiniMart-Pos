package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class MpesaRefundsTest {
    private fun c(id: Long, cents: Long, at: Long = id) = RefundCandidate(id, "R$id", cents, at, false)

    @Test fun mpesaSaleIsAllMpesa() = assertEquals(500_00L, MpesaRefunds.mpesaPart(true, 500_00, 500_00, 0))
    @Test fun splitSaleIsTheNonCashPart() = assertEquals(300_00L, MpesaRefunds.mpesaPart(false, 500_00, 500_00, 200_00))
    @Test fun neverNegative() = assertEquals(0L, MpesaRefunds.mpesaPart(false, 500_00, 100_00, 200_00))

    @Test fun sentRefundsDropOutAndNewestFirst() {
        val p = MpesaRefunds.pending(listOf(c(1, 100), c(2, 200), c(3, 300)), listOf(RefundSent(2, 200)))
        assertEquals(listOf(3L, 1L), p.map { it.saleId })
        assertEquals(400L, MpesaRefunds.owedCents(p))
    }

    @Test fun zeroMpesaPartIsIgnored() = assertTrue(MpesaRefunds.pending(listOf(c(1, 0)), emptyList()).isEmpty())
}

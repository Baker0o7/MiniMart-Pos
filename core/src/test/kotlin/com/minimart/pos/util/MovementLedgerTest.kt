package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class MovementLedgerTest {
    private val rows = listOf(
        MovementRow(1, "Sugar", 24.0, "PURCHASE", 24.0), MovementRow(2, "Sugar", -3.0, "SALE", 21.0),
        MovementRow(3, "=Evil", -1.0, "LOSS_EXPIRED", 4.0), MovementRow(4, "Flour", -0.5, "SALE", 9.5, weighed = true)
    )

    @Test fun filtersByReasonAndNewestFirst() {
        val sales = MovementLedger.filter(rows, "SALE")
        assertEquals(listOf(4L, 2L), sales.map { it.at })
    }
    @Test fun searchIgnoresCase() = assertEquals(1, MovementLedger.filter(rows, null, " SUG ").count { it.reason == "PURCHASE" })
    @Test fun totalsSplitInAndOut() {
        val (inn, out) = MovementLedger.totals(rows)
        assertEquals(24.0, inn, 1e-9); assertEquals(4.5, out, 1e-9)
    }
    @Test fun csvKeepsMinusSignsAndDefusesNames() {
        val csv = MovementLedger.csv("Shop", "Last 7 days", rows) { "d$it" }
        assertTrue(csv.contains("d2,Sugar,SALE,-3,21"))
        assertTrue(csv.contains("'=Evil"))
        assertTrue(csv.contains("d4,Flour,SALE,-0.500,9.500"))
    }
}

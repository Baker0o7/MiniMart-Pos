package com.minimart.pos.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ExpenseSuggestionsTest {
    private fun e(t: String, a: Double, at: Long, c: String = "OTHER") = ExpenseLite(t, c, "", a, at)

    @Test fun `most repeated first then most recent, with the latest amount`() {
        val s = ExpenseSuggestions.from(listOf(
            e("Transport", 200.0, 1), e("transport ", 250.0, 5), e("Airtime", 100.0, 9), e("Rent", 8000.0, 2, "RENT"), e("Transport", 300.0, 3)))
        assertEquals(listOf("transport", "Airtime", "Rent").map { it.lowercase() }, s.map { it.title.lowercase() })
        assertEquals(250.0, s[0].amount, 0.0)
        assertEquals("RENT", s[2].category)
    }

    @Test fun `blank titles and zero amounts are ignored and the list is capped`() {
        val many = (1..10).map { e("Item $it", 10.0, it.toLong()) } + e("", 5.0, 99) + e("Free", 0.0, 99)
        val s = ExpenseSuggestions.from(many, 4)
        assertEquals(4, s.size)
        assertEquals("Item 10", s[0].title)
    }
}

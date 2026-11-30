package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class ReceiptLayoutTest {
    @Test fun blankFieldsAreLeftOutAndOrderIsFixed() {
        val lines = ReceiptLayout.headerLines(ReceiptProfile(address = "Mambrui, Malindi", phone = "0712 345 678", taxPin = "P051234567X", note = "Open daily 7am-9pm"))
        assertEquals(listOf("Mambrui, Malindi", "Tel: 0712 345 678", "PIN: P051234567X", "Open daily 7am-9pm"), lines)
        assertTrue(ReceiptLayout.headerLines(ReceiptProfile()).isEmpty())
        assertEquals(listOf("Tel: 0700"), ReceiptLayout.headerLines(ReceiptProfile(phone = " 0700 ")))
    }
    @Test fun longTextWrapsAtWordsAndNeverExceedsTheWidth() {
        val lines = ReceiptLayout.headerLines(ReceiptProfile(address = "Plot 12 Along the Malindi Mambrui Road Opposite the Sand Dunes"), 32)
        assertTrue(lines.size > 1); assertTrue(lines.all { it.length <= 32 })
        assertEquals("Plot 12 Along the Malindi Mambrui Road Opposite the Sand Dunes", lines.joinToString(" "))
    }
    @Test fun aSingleHugeWordIsCut() {
        assertTrue(ReceiptLayout.wrap("x".repeat(70), 32).all { it.length <= 32 })
    }
    @Test fun controlCharactersAreRemovedAndLengthIsCapped() {
        assertEquals("ab", ReceiptLayout.clean("a\u0007\nb"))
        assertEquals(ReceiptLayout.MAX_FIELD, ReceiptLayout.clean("y".repeat(500)).length)
    }
    @Test fun vatLabelFollowsTheRate() {
        assertEquals("VAT 16%", ReceiptLayout.vatLabel(16.0)); assertEquals("VAT 7.5%", ReceiptLayout.vatLabel(7.5)); assertEquals("VAT 0%", ReceiptLayout.vatLabel(-3.0))
    }
}

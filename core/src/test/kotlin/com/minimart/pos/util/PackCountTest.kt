package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class PackCountTest {
    private val packs = listOf(PackEntry("carton", 24, "3"), PackEntry("dozen", 12, "2"))

    @Test fun addsPacksAndLoose() = assertEquals(3 * 24 + 2 * 12 + 5, PackCount.toBase(packs, "5"))
    @Test fun blankFieldsCountAsZero() = assertEquals(72, PackCount.toBase(listOf(PackEntry("carton", 24, "3"), PackEntry("dozen", 12, "")), ""))
    @Test fun nothingTypedIsNotAZeroCount() = assertNull(PackCount.toBase(listOf(PackEntry("carton", 24, "")), " "))
    @Test fun explicitZeroIsACount() = assertEquals(0, PackCount.toBase(listOf(PackEntry("carton", 24, "0")), ""))
    @Test fun decimalsAndNegativesAreRefused() {
        assertNull(PackCount.toBase(packs, "2.5"))
        assertNull(PackCount.toBase(packs, "-1"))
        assertNull(PackCount.toBase(listOf(PackEntry("carton", 24, "abc")), ""))
    }
    @Test fun hugeTotalsAreRefused() = assertNull(PackCount.toBase(listOf(PackEntry("pallet", 1000, "99999999")), ""))
    @Test fun badFactorIsRefused() = assertNull(PackCount.toBase(listOf(PackEntry("x", 1, "3")), ""))
}

class StockTakeCsvTest {
    private val lines = listOf(CountLine("Sugar 1kg", 10.0, 7.0, 150.0), CountLine("=Evil", 5.0, 5.0, 10.0), CountLine("Flour, loose", 2.5, 2.0, 100.0, weighed = true))

    @Test fun showsBooksVarianceAndTotals() {
        val csv = StockTakeCsv.build("Shop", "Dec count", "APPROVED", lines, true, "KES")
        assertTrue(csv.contains("Sugar 1kg,7,10,-3,150.00,-450.00"))
        assertTrue(csv.contains("\"Flour, loose\",2.000,2.500,-0.500,100.00,-50.00"))
        assertTrue(csv.contains("Net value,-500.00"))
    }
    @Test fun formulaLookingNamesAreDefused() = assertTrue(StockTakeCsv.build("S", "c", "s", lines, true, "KES").contains("'=Evil"))
    @Test fun blindSheetLeaksNothingFromTheBooks() {
        val csv = StockTakeCsv.build("Shop", "Open", "OPEN", lines, false, "KES")
        assertFalse(csv.contains("Books")); assertFalse(csv.contains("10,")); assertFalse(csv.contains("Net value"))
        assertTrue(csv.contains("Sugar 1kg,7"))
    }
}

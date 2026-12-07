package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class ProductCsvTest {
    private val head = "barcode,name,price,cost,stock,category,unit,low_stock,supplier,reorder_qty,expiry,weighed\r\n"

    @Test fun readsQuotedCellsWithCommasQuotesAndLineBreaks() {
        val rows = ProductCsv.parseRows("a,\"b,c\",\"say \"\"hi\"\"\"\r\n\"x\ny\",2\r\n")
        assertEquals(listOf("a", "b,c", "say \"hi\""), rows[0]); assertEquals(listOf("x\ny", "2"), rows[1])
    }
    @Test fun aGoodRowBecomesAProductWithDefaults() {
        val r = ProductCsv.parse("name,price\nSugar,180\n")
        assertTrue(r.problems.isEmpty())
        val p = r.products.single()
        assertEquals("Sugar", p.name); assertEquals(180.0, p.price, 0.0); assertEquals("General", p.category); assertEquals("pcs", p.unit); assertEquals(5, p.lowStock); assertEquals("", p.barcode)
    }
    @Test fun headersAreMatchedLooselyAndBomIgnored() {
        val r = ProductCsv.parse("﻿Product Name, Selling Price ,Qty\nSoda,50,12\n")
        assertEquals(12.0, r.products.single().stock, 0.0)
    }
    @Test fun missingRequiredColumnsStopTheWholeFile() {
        val r = ProductCsv.parse("barcode,stock\n123456,1\n")
        assertTrue(r.products.isEmpty()); assertEquals(0, r.problems.single().row)
    }
    @Test fun eachBadRowIsReportedWithItsLineNumberAndGoodRowsStillLoad() {
        val r = ProductCsv.parse(head + "111111,Good,10,5,3,,,,,,,\r\n222222,Bad price,abc,,,,,,,,,\r\n333333,Negative stock,10,,-1,,,,,,,\r\n4,Short barcode,10,,,,,,,,,\r\n555555,Half unit,10,,1.5,,,,,,,\r\n")
        assertEquals(1, r.products.size)
        assertEquals(listOf(3, 4, 5, 6), r.problems.map { it.row })
    }
    @Test fun weighedProductsMayHaveFractionalStock() {
        val r = ProductCsv.parse(head + "777777,Tomatoes,120,80,25.5,Veg,kg,5,,0,,yes\r\n")
        assertTrue(r.problems.isEmpty()); assertTrue(r.products.single().weighed); assertEquals(25.5, r.products.single().stock, 0.0)
    }
    @Test fun aRepeatedBarcodeInTheFileIsFlaggedButBlankOnesAreAllowed() {
        val r = ProductCsv.parse("barcode,name,price\n111111,A,1\n111111,B,2\n,C,3\n,D,4\n")
        assertEquals(listOf("A", "C", "D"), r.products.map { it.name }); assertEquals(3, r.problems.single().row)
    }
    @Test fun thousandsSeparatorsAndBadDatesAreHandled() {
        val r = ProductCsv.parse("name,price,expiry\nFridge,\"12,500\",2026-12-31\nOld,5,31/12/2026\n")
        assertEquals(12500.0, r.products.single().price, 0.0); assertTrue(r.products.single().expiry > 0); assertEquals(3, r.problems.single().row)
    }
    @Test fun hugePricesAndEmptyFilesAreRefused() {
        assertEquals(1, ProductCsv.parse("name,price\nGold,99999999999\n").problems.size)
        assertEquals(1, ProductCsv.parse("").problems.size)
    }
    @Test fun tooManyRowsIsRefusedWholeFile() {
        val big = "name,price\n" + (1..ProductCsv.MAX_ROWS + 1).joinToString("\n") { "P$it,1" }
        assertTrue(ProductCsv.parse(big).products.isEmpty())
    }
    @Test fun exportThenImportRoundTrips() {
        val lines = listOf(ProductLine("123456", "Soda, 500ml", 50.0, 35.5, 12.0, "Drinks", "pcs", 6, "Bidco", 24, 0L, false), ProductLine("999999", "Rice", 150.0, 120.0, 7.25, "Dry", "kg", 3, "", 0, 0L, true))
        val back = ProductCsv.parse(ProductCsv.export(lines))
        assertTrue(back.problems.isEmpty())
        assertEquals(lines.map { it.name }, back.products.map { it.name }); assertEquals(35.5, back.products[0].cost, 0.0); assertEquals(7.25, back.products[1].stock, 0.0); assertTrue(back.products[1].weighed)
    }
    @Test fun exportNeutralisesFormulas() {
        val csv = ProductCsv.export(listOf(ProductLine("123456", "=HYPERLINK(\"x\")", 1.0, 0.0, 1.0, "G", "pcs", 5, "", 0, 0L, false)))
        assertFalse(csv.lines().drop(1).any { it.contains(",=") || it.startsWith("=") })
    }
    @Test fun theTemplateIsValid() {
        val r = ProductCsv.parse(ProductCsv.template())
        assertTrue(r.problems.isEmpty()); assertEquals(2, r.products.size)
    }

    @Test fun maxStockAndPinnedAreReadAndWritten() {
        val r = ProductCsv.parse("barcode,name,price,low_stock,max_stock,pinned\n111111,A,10,5,50,yes\n222222,B,10,5,,no\n333333,C,10,5,5,\n444444,D,10,5,abc,\n555555,E,10,5,20,maybe\n")
        assertEquals(listOf("A", "B"), r.products.map { it.name })
        assertEquals(50, r.products[0].maxStock); assertEquals(true, r.products[0].pinned)
        assertNull(r.products[1].maxStock); assertEquals(false, r.products[1].pinned)
        assertEquals(3, r.problems.size)                       // max not above low, not a number, bad pinned
        val out = ProductCsv.export(listOf(ProductLine("123456", "Soda", 50.0, 35.0, 12.0, "Drinks", "pcs", 6, "", 0, 0L, false, 40, true)))
        assertTrue(out.lines().first().endsWith("max_stock,pinned"))
        assertTrue(out.contains(",40,yes"))
    }

    @Test fun oldFilesWithoutTheNewColumnsStillWork() {
        val r = ProductCsv.parse(head + "111111,Good,10,5,3,,,,,,,\r\n")
        assertNull(r.products.single().maxStock); assertNull(r.products.single().pinned)
    }
}

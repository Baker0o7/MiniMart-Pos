package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class XlsxWriterTest {
    private fun parts(bytes: ByteArray): Map<String, String> {
        val m = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z -> generateSequence { z.nextEntry }.forEach { m[it.name] = z.readBytes().toString(Charsets.UTF_8) } }
        return m
    }
    private val sample = listOf(XlsxSheet("Trial balance", listOf(
        listOf(XlsxCell.Text("Account", bold = true), XlsxCell.Text("Debit", bold = true)),
        listOf(XlsxCell.Text("Cash & till <main>"), XlsxCell.Cents(123_450)),
        listOf(XlsxCell.Text("=1+1"), XlsxCell.Cents(-5_00)),
        listOf(XlsxCell.Text("Qty"), XlsxCell.Num(2.5))
    )))

    @Test fun everyPartIsWellFormedXml() {
        val p = parts(XlsxWriter.build(sample))
        assertTrue(p.keys.containsAll(listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml")))
        val f = DocumentBuilderFactory.newInstance()
        p.values.forEach { f.newDocumentBuilder().parse(it.byteInputStream()) }   // throws if malformed
    }
    @Test fun moneyIsARealNumberNotText() {
        val s = parts(XlsxWriter.build(sample))["xl/worksheets/sheet1.xml"]!!
        assertTrue(s.contains("<v>1234.50</v>")); assertTrue(s.contains("<v>-5.00</v>")); assertTrue(s.contains("<v>2.5</v>"))
    }
    @Test fun textIsEscapedAndNeverAFormula() {
        val s = parts(XlsxWriter.build(sample))["xl/worksheets/sheet1.xml"]!!
        assertTrue(s.contains("Cash &amp; till &lt;main&gt;"))
        assertTrue(s.contains("t=\"inlineStr\"") && s.contains(">=1+1<")); assertFalse(s.contains("<f>"))
    }
    @Test fun controlCharactersAreDropped() {
        val s = parts(XlsxWriter.build(listOf(XlsxSheet("a", listOf(listOf(XlsxCell.Text("x\u0000y\u0007z")))))))["xl/worksheets/sheet1.xml"]!!
        assertTrue(s.contains(">xyz<"))
    }
    @Test fun sheetNamesAreMadeValidAndUnique() {
        assertEquals(listOf("A B C", "a b c (2)", "Sheet"), XlsxWriter.uniqueNames(listOf("A:B/C", "a b c", "   ")))
        assertEquals(31, XlsxWriter.uniqueNames(listOf("x".repeat(60))).single().length)
    }
    @Test fun columnLetters() {
        assertEquals("A", XlsxWriter.column(0)); assertEquals("Z", XlsxWriter.column(25)); assertEquals("AA", XlsxWriter.column(26)); assertEquals("AB", XlsxWriter.column(27))
    }
    @Test fun aBrokenNumberIsLeftOut() {
        val s = parts(XlsxWriter.build(listOf(XlsxSheet("a", listOf(listOf(XlsxCell.Num(Double.NaN), XlsxCell.Num(1.0)))))))["xl/worksheets/sheet1.xml"]!!
        assertFalse(s.contains("NaN")); assertTrue(s.contains("<v>1.0</v>"))
    }
    @Test fun aWorkbookNeedsASheet() { try { XlsxWriter.build(emptyList()); fail() } catch (e: IllegalArgumentException) {} }
}

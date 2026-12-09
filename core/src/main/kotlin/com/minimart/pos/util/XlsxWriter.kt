package com.minimart.pos.util

import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A cell of an Excel sheet. Text is always stored as text, so a value like "=1+1" can never run as a formula. */
sealed class XlsxCell {
    data class Text(val value: String, val bold: Boolean = false) : XlsxCell()
    /** A plain number (counts, quantities). */
    data class Num(val value: Double) : XlsxCell()
    /** Money in cents, shown as 1,234.50 and stored as a real number so the accountant can add it up. */
    data class Cents(val value: Long, val bold: Boolean = false) : XlsxCell()
}

data class XlsxSheet(val name: String, val rows: List<List<XlsxCell>>)

/**
 * Writes a minimal, valid .xlsx workbook with no library: a zip of a few XML parts. Kept small on purpose; it only needs
 * text, numbers, money and bold headers for the accountant's workbook.
 */
object XlsxWriter {
    private const val MAX_ROWS = 100_000

    fun build(sheets: List<XlsxSheet>): ByteArray {
        require(sheets.isNotEmpty()) { "A workbook needs at least one sheet" }
        val names = uniqueNames(sheets.map { it.name })
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun part(path: String, xml: String) { zip.putNextEntry(ZipEntry(path)); zip.write(xml.toByteArray(Charsets.UTF_8)); zip.closeEntry() }
            part("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>${sheets.indices.joinToString("") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" }}</Types>""")
            part("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            part("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>${names.indices.joinToString("") { """<sheet name="${esc(names[it])}" sheetId="${it + 1}" r:id="rId${it + 1}"/>""" }}</sheets></workbook>""")
            part("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">${sheets.indices.joinToString("") { """<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""" }}<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            // Styles: 0 normal, 1 bold, 2 money (#,##0.00), 3 bold money.
            part("xl/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="4"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/><xf numFmtId="4" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="4" fontId="1" fillId="0" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1"/></cellXfs></styleSheet>""")
            sheets.forEachIndexed { i, s -> part("xl/worksheets/sheet${i + 1}.xml", sheetXml(s)) }
        }
        return out.toByteArray()
    }

    private fun sheetXml(s: XlsxSheet): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""").append("\n")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols><col min="1" max="1" width="34" customWidth="1"/><col min="2" max="12" width="18" customWidth="1"/></cols><sheetData>""")
        s.rows.take(MAX_ROWS).forEachIndexed { r, row ->
            append("""<row r="${r + 1}">""")
            row.forEachIndexed { c, cell ->
                val ref = "${column(c)}${r + 1}"
                when (cell) {
                    is XlsxCell.Text -> append("""<c r="$ref" t="inlineStr" s="${if (cell.bold) 1 else 0}"><is><t xml:space="preserve">${esc(cell.value)}</t></is></c>""")
                    is XlsxCell.Num -> if (cell.value.isFinite()) append("""<c r="$ref"><v>${BigDecimal.valueOf(cell.value).toPlainString()}</v></c>""")
                    is XlsxCell.Cents -> append("""<c r="$ref" s="${if (cell.bold) 3 else 2}"><v>${BigDecimal.valueOf(cell.value, 2).toPlainString()}</v></c>""")
                }
            }
            append("</row>")
        }
        append("</sheetData></worksheet>")
    }

    /** A, B, … Z, AA, AB … */
    fun column(index: Int): String { var n = index; val sb = StringBuilder(); do { sb.insert(0, 'A' + n % 26); n = n / 26 - 1 } while (n >= 0); return sb.toString() }

    /** Excel allows 31 characters and none of []:*?/\ in a sheet name, and names must differ (ignoring case). */
    fun uniqueNames(raw: List<String>): List<String> {
        val used = mutableSetOf<String>()
        return raw.map { r ->
            val base = r.replace(Regex("[\\[\\]:*?/\\\\]"), " ").trim().take(31).ifEmpty { "Sheet" }
            var name = base; var n = 2
            while (!used.add(name.lowercase())) { val suffix = " ($n)"; name = base.take(31 - suffix.length) + suffix; n++ }
            name
        }
    }

    /** XML-safe text: markup escaped, and characters XML cannot hold at all (most control codes) dropped. */
    private fun esc(s: String): String = buildString {
        for (ch in s) when {
            ch == '&' -> append("&amp;"); ch == '<' -> append("&lt;"); ch == '>' -> append("&gt;"); ch == '"' -> append("&quot;")
            ch == '\t' || ch == '\n' || ch == '\r' || ch >= ' ' && ch != '￾' && ch != '￿' -> append(ch)
        }
    }
}

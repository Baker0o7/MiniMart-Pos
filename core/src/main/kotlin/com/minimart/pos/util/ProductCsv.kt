package com.minimart.pos.util

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** One valid row from an import file. [barcode] may be blank: the app then makes one up. */
data class ImportedProduct(
    val row: Int, val barcode: String, val name: String, val price: Double, val cost: Double, val stock: Double,
    val category: String, val unit: String, val lowStock: Int, val supplier: String, val reorderQty: Int,
    val expiry: Long, val weighed: Boolean,
    /** Null when the file has no such column or the cell is blank: an update then leaves the product's own value alone. */
    val maxStock: Int? = null, val pinned: Boolean? = null
)

data class RowProblem(val row: Int, val message: String)

data class CsvParse(val products: List<ImportedProduct>, val problems: List<RowProblem>, val rows: Int)

/** A product as it goes out in the export. */
data class ProductLine(
    val barcode: String, val name: String, val price: Double, val cost: Double, val stock: Double, val category: String,
    val unit: String, val lowStock: Int, val supplier: String, val reorderQty: Int, val expiry: Long, val weighed: Boolean,
    val maxStock: Int = 0, val pinned: Boolean = false
)

/**
 * Reads and writes the product list as CSV so a shop can load hundreds of products from a spreadsheet. Every row is
 * checked on its own and a bad row is reported with its line number rather than stopping the whole file. Pure, so
 * the rules are tested without a phone.
 */
object ProductCsv {
    const val MAX_ROWS = 5000
    const val MAX_CHARS = 2_000_000
    private const val MAX_MONEY = 10_000_000.0
    private const val MAX_STOCK = 10_000_000.0
    val HEADER = listOf("barcode", "name", "price", "cost", "stock", "category", "unit", "low_stock", "supplier", "reorder_qty", "expiry", "weighed", "max_stock", "pinned")

    private val ALIASES = mapOf(
        "barcode" to "barcode", "code" to "barcode", "name" to "name", "productname" to "name", "item" to "name",
        "price" to "price", "sellingprice" to "price", "cost" to "cost", "costprice" to "cost", "buyingprice" to "cost",
        "stock" to "stock", "quantity" to "stock", "qty" to "stock", "category" to "category", "unit" to "unit",
        "lowstock" to "lowstock", "lowstockthreshold" to "lowstock", "reorderlevel" to "lowstock",
        "supplier" to "supplier", "suppliername" to "supplier", "reorderqty" to "reorderqty", "reorderquantity" to "reorderqty",
        "expiry" to "expiry", "expirydate" to "expiry", "weighed" to "weighed", "isweighed" to "weighed",
        "maxstock" to "maxstock", "maximumstock" to "maxstock", "pinned" to "pinned", "favourite" to "pinned", "favorite" to "pinned"
    )

    /** RFC 4180 style: quoted cells may hold commas, quotes ("") and line breaks. A leading byte-order mark is ignored. */
    fun parseRows(input: String): List<List<String>> {
        val text = input.removePrefix("﻿")
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { row.add(cell.toString()); cell.setLength(0) }
        fun endRow() { endCell(); if (row.any { it.isNotBlank() }) rows.add(row); row = mutableListOf() }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' -> if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                quoted -> cell.append(c)
                c == '"' && cell.isEmpty() -> quoted = true
                c == ',' -> endCell()
                c == '\r' -> {}
                c == '\n' -> endRow()
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    private fun problem(row: Int, en: String, ar: String) = RowProblem(row, Lang.t(en, ar))

    private fun number(raw: String): Double? {
        val t = raw.trim().replace(" ", "")
        if (t.isEmpty()) return null
        val clean = if (Regex("""\d{1,3}(,\d{3})+(\.\d+)?""").matches(t)) t.replace(",", "") else t
        val d = clean.toDoubleOrNull() ?: return null
        return if (d.isNaN() || d.isInfinite()) null else d
    }

    fun parse(text: String): CsvParse {
        if (text.length > MAX_CHARS) return CsvParse(emptyList(), listOf(problem(0, "The file is too big. Split it into files of at most $MAX_ROWS products.", "الملف كبير جدًا. قسّمه إلى ملفات بحد أقصى $MAX_ROWS منتج.")), 0)
        val table = parseRows(text)
        if (table.isEmpty()) return CsvParse(emptyList(), listOf(problem(0, "The file is empty.", "الملف فارغ.")), 0)
        val cols = table[0].map { ALIASES[it.lowercase().filter { c -> c.isLetter() }] }
        val index = cols.withIndex().filter { it.value != null }.associate { it.value!! to it.index }
        val missing = listOf("name", "price").filter { it !in index }
        if (missing.isNotEmpty()) return CsvParse(emptyList(), listOf(problem(0, "The first line must name the columns. Missing: ${missing.joinToString()}.", "يجب أن يحدد السطر الأول الأعمدة. ناقص: ${missing.joinToString()}.")), 0)
        val data = table.drop(1)
        if (data.size > MAX_ROWS) return CsvParse(emptyList(), listOf(problem(0, "Too many rows (${data.size}). The most in one file is $MAX_ROWS.", "عدد الصفوف كبير (${data.size}). الحد الأقصى $MAX_ROWS في الملف الواحد.")), data.size)

        val products = mutableListOf<ImportedProduct>()
        val problems = mutableListOf<RowProblem>()
        val seen = HashSet<String>()
        data.forEachIndexed { n, r ->
            val line = n + 2
            fun get(key: String) = index[key]?.let { r.getOrNull(it) }?.trim().orEmpty()
            val name = get("name").filter { !it.isISOControl() }
            if (name.isEmpty() || name.length > 100) { problems += problem(line, "Name must be 1 to 100 characters.", "يجب أن يكون الاسم من 1 إلى 100 حرف."); return@forEachIndexed }
            val weighed = get("weighed").lowercase() in setOf("yes", "y", "true", "1")
            val price = number(get("price"))
            if (price == null || price < 0.0 || price > MAX_MONEY) { problems += problem(line, "\"$name\": price must be a number from 0 to ${MAX_MONEY.toLong()}.", "\"$name\": يجب أن يكون السعر رقمًا من 0 إلى ${MAX_MONEY.toLong()}."); return@forEachIndexed }
            val costRaw = get("cost")
            val cost = if (costRaw.isEmpty()) 0.0 else number(costRaw)
            if (cost == null || cost < 0.0 || cost > MAX_MONEY) { problems += problem(line, "\"$name\": cost must be a number from 0 to ${MAX_MONEY.toLong()}.", "\"$name\": يجب أن تكون التكلفة رقمًا من 0 إلى ${MAX_MONEY.toLong()}."); return@forEachIndexed }
            val stockRaw = get("stock")
            val stock = if (stockRaw.isEmpty()) 0.0 else number(stockRaw)
            if (stock == null || stock < 0.0 || stock > MAX_STOCK || (!weighed && stock != Math.rint(stock))) {
                problems += problem(line, "\"$name\": stock must be zero or more, in whole numbers unless the product is weighed.", "\"$name\": يجب أن يكون المخزون صفرًا أو أكثر، بأعداد صحيحة ما لم يكن المنتج موزونًا."); return@forEachIndexed
            }
            val barcode = UnitMath.normalizeBarcode(get("barcode"))
            if (barcode == null) { problems += problem(line, "\"$name\": barcode must be 4 to 40 letters or digits.", "\"$name\": يجب أن يكون الباركود من 4 إلى 40 حرفًا أو رقمًا."); return@forEachIndexed }
            if (barcode.isNotEmpty() && !seen.add(barcode.lowercase())) { problems += problem(line, "\"$name\": barcode $barcode appears earlier in this file.", "\"$name\": الباركود $barcode مكرر في هذا الملف."); return@forEachIndexed }
            val lowRaw = get("lowstock")
            val low = if (lowRaw.isEmpty()) 5.0 else number(lowRaw)
            if (low == null || low < 0.0 || low > MAX_STOCK || low != Math.rint(low)) { problems += problem(line, "\"$name\": low stock level must be a whole number.", "\"$name\": يجب أن يكون حد المخزون المنخفض عددًا صحيحًا."); return@forEachIndexed }
            val reorderRaw = get("reorderqty")
            val reorder = if (reorderRaw.isEmpty()) 0.0 else number(reorderRaw)
            if (reorder == null || reorder < 0.0 || reorder > MAX_STOCK || reorder != Math.rint(reorder)) { problems += problem(line, "\"$name\": reorder quantity must be a whole number.", "\"$name\": يجب أن تكون كمية إعادة الطلب عددًا صحيحًا."); return@forEachIndexed }
            val expiryRaw = get("expiry")
            val expiry = if (expiryRaw.isEmpty()) 0L else try {
                LocalDate.parse(expiryRaw).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            } catch (e: Exception) { problems += problem(line, "\"$name\": expiry must look like 2026-12-31.", "\"$name\": يجب أن يكون تاريخ الانتهاء بصيغة 2026-12-31."); return@forEachIndexed }
            val maxRaw = get("maxstock")
            val max = if (maxRaw.isEmpty()) null else number(maxRaw)
            if (max != null && (max < 0.0 || max > MAX_STOCK || max != Math.rint(max) || !StockLimits.valid(low.toInt(), max.toInt()))) {
                problems += problem(line, "\"$name\": the most to keep in stock must be a whole number above the low stock level, or empty for no limit.", "\"$name\": يجب أن يكون أقصى مخزون عددًا صحيحًا أعلى من حد المخزون المنخفض، أو فارغًا بلا حد."); return@forEachIndexed
            }
            if (maxRaw.isNotEmpty() && max == null) { problems += problem(line, "\"$name\": the most to keep in stock must be a whole number.", "\"$name\": يجب أن يكون أقصى مخزون عددًا صحيحًا."); return@forEachIndexed }
            val pinRaw = get("pinned").lowercase()
            val pinned = when (pinRaw) { "" -> null; in setOf("yes", "y", "true", "1") -> true; in setOf("no", "n", "false", "0") -> false
                else -> { problems += problem(line, "\"$name\": pinned must be yes or no.", "\"$name\": يجب أن تكون القيمة نعم أو لا."); return@forEachIndexed } }
            products += ImportedProduct(
                line, barcode, name, price, cost, stock, get("category").ifBlank { "General" }.take(40), get("unit").ifBlank { if (weighed) "kg" else "pcs" }.take(12),
                low.toInt(), get("supplier").take(60), reorder.toInt(), expiry, weighed, max?.toInt(), pinned
            )
        }
        return CsvParse(products, problems, data.size)
    }

    private fun money(d: Double) = String.format(Locale.US, "%.2f", d)
    private fun qty(d: Double) = if (d == Math.rint(d)) String.format(Locale.US, "%.0f", d) else String.format(Locale.US, "%.3f", d)

    /** The product list as CSV. Cells that a spreadsheet could read as a formula are neutralised on the way out. */
    fun export(products: List<ProductLine>): String = buildString {
        fun row(vararg c: String) = append(c.joinToString(",") { AccountingExport.cell(it) }).append("\r\n")
        row(*HEADER.toTypedArray())
        for (p in products) row(
            p.barcode, p.name, money(p.price), money(p.cost), qty(p.stock), p.category, p.unit, p.lowStock.toString(), p.supplier,
            p.reorderQty.toString(), if (p.expiry > 0) java.time.Instant.ofEpochMilli(p.expiry).atZone(ZoneId.systemDefault()).toLocalDate().toString() else "",
            if (p.weighed) "yes" else "no", p.maxStock.toString(), if (p.pinned) "yes" else "no"
        )
    }

    /** A header and two example rows for people to copy. */
    fun template(): String = export(listOf(
        ProductLine("6001234567890", "Sugar 1kg", 180.0, 150.0, 40.0, "Groceries", "pcs", 10, "Mwana Wholesalers", 24, 0L, false),
        ProductLine("", "Tomatoes", 120.0, 80.0, 25.5, "Vegetables", "kg", 5, "", 0, 0L, true)
    ))
}

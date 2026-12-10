package com.minimart.pos.util

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One money-in line of a Safaricom statement. [at] is 0 when the date could not be read. */
data class StatementRow(val code: String, val at: Long, val details: String, val paidInCents: Long)

/** A payment the app recorded. */
data class RecordedPayment(val code: String, val cents: Long, val at: Long, val confirmed: Boolean)

data class StatementParse(val rows: List<StatementRow>, val skipped: Int, val error: String? = null)

/**
 * What the statement says against what the app recorded. [notOnStatement] are the dangerous ones: a payment the app
 * believes in (often from an SMS, which can be faked) that Safaricom never reported, inside the dates the statement covers.
 */
data class StatementComparison(
    val matched: Int, val matchedCents: Long,
    val missingFromApp: List<StatementRow>,
    val notOnStatement: List<RecordedPayment>,
    val amountDiffers: List<Pair<StatementRow, RecordedPayment>>,
    val coverageKnown: Boolean,
    /** Codes of payments that match the statement exactly but are still only an SMS: safe to mark as confirmed by Safaricom. */
    val toConfirm: List<String> = emptyList()
) {
    val clean: Boolean get() = missingFromApp.isEmpty() && notOnStatement.isEmpty() && amountDiffers.isEmpty()
}

/** Reads the M-Pesa statement a shop downloads from Safaricom (CSV) and checks the app's payment list against it. Pure and tested. */
object MpesaStatementCheck {
    private const val MAX_ROWS = 50_000
    private val FORMATS = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "dd-MM-yyyy HH:mm:ss", "dd/MM/yyyy HH:mm:ss", "yyyy-MM-dd HH:mm", "dd-MM-yyyy HH:mm", "dd/MM/yyyy HH:mm")
        .map { DateTimeFormatter.ofPattern(it) }

    fun splitCsv(line: String): List<String> {
        val out = mutableListOf<String>(); val sb = StringBuilder(); var q = false; var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                q && ch == '"' && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                ch == '"' -> q = !q
                ch == ',' && !q -> { out += sb.toString().trim(); sb.clear() }
                else -> sb.append(ch)
            }
            i++
        }
        out += sb.toString().trim()
        return out
    }

    private fun cents(raw: String): Long? {
        val t = raw.replace(",", "").replace(Regex("(?i)kes|ksh"), "").trim()
        if (t.isEmpty() || t == "-") return null
        return try { BigDecimal(t).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact() } catch (e: Exception) { null }
    }

    private fun time(raw: String, zone: ZoneId): Long {
        val t = raw.trim()
        for (f in FORMATS) try { return LocalDateTime.parse(t, f).atZone(zone).toInstant().toEpochMilli() } catch (e: Exception) {}
        return try { LocalDate.parse(t.take(10)).atStartOfDay(zone).toInstant().toEpochMilli() } catch (e: Exception) { 0L }
    }

    fun parse(text: String, zone: ZoneId = ZoneId.systemDefault()): StatementParse {
        val lines = text.removePrefix("﻿").lines()
        val headerAt = lines.indexOfFirst { l -> val x = l.lowercase(); x.contains("receipt") && (x.contains("paid in") || x.contains("paid-in") || x.contains("credit")) }
        if (headerAt < 0) return StatementParse(emptyList(), 0, "This does not look like an M-Pesa statement: no \"Receipt No.\" and \"Paid In\" columns were found.")
        val head = splitCsv(lines[headerAt]).map { it.lowercase() }
        fun col(vararg names: String) = head.indexOfFirst { h -> names.any { h.contains(it) } }
        val iCode = col("receipt"); val iTime = col("completion", "time", "date"); val iDetails = col("details", "description")
        val iIn = col("paid in", "paid-in", "credit"); val iStatus = col("status")
        val rows = mutableListOf<StatementRow>(); var skipped = 0
        for (l in lines.drop(headerAt + 1)) {
            if (l.isBlank()) continue
            if (rows.size >= MAX_ROWS) { skipped++; continue }
            val c = splitCsv(l)
            val code = c.getOrNull(iCode)?.uppercase().orEmpty()
            val paidIn = c.getOrNull(iIn)?.let { cents(it) }
            if (code.isEmpty() || paidIn == null || paidIn <= 0) continue          // money out and blank lines are not payments received
            if (iStatus >= 0 && c.getOrNull(iStatus)?.contains("complete", ignoreCase = true) == false) { skipped++; continue }
            if (!code.matches(Regex("[A-Z0-9]{8,12}"))) { skipped++; continue }
            rows += StatementRow(code, if (iTime >= 0) time(c.getOrNull(iTime).orEmpty(), zone) else 0L, c.getOrNull(iDetails).orEmpty().take(200), paidIn)
        }
        return StatementParse(rows, skipped, if (rows.isEmpty()) "No money-in lines were found in this statement." else null)
    }

    /** [recorded] should be every payment the app has for a window at least as wide as the statement. */
    fun compare(rows: List<StatementRow>, recorded: List<RecordedPayment>, zone: ZoneId = ZoneId.systemDefault()): StatementComparison {
        val byCode = recorded.associateBy { it.code.uppercase() }
        val onStatement = rows.map { it.code }.toSet()
        val matched = rows.filter { r -> byCode[r.code]?.cents == r.paidInCents }
        val differs = rows.mapNotNull { r -> byCode[r.code]?.takeIf { it.cents != r.paidInCents }?.let { r to it } }
        val missing = rows.filter { it.code !in byCode }
        val dated = rows.filter { it.at > 0 }
        val known = dated.isNotEmpty()
        val notOn = if (!known) emptyList() else {
            val from = java.time.Instant.ofEpochMilli(dated.minOf { it.at }).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
            val to = java.time.Instant.ofEpochMilli(dated.maxOf { it.at }).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            recorded.filter { it.at in from until to && it.code.uppercase() !in onStatement }
        }
        val toConfirm = matched.filter { byCode[it.code]?.confirmed == false }.map { it.code }
        return StatementComparison(matched.size, matched.sumOf { it.paidInCents }, missing, notOn, differs, known, toConfirm)
    }
}

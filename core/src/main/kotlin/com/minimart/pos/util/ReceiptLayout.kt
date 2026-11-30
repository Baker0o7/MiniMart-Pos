package com.minimart.pos.util

import java.util.Locale

/** The shop details printed at the top of every receipt, and the VAT rate used for its tax line. */
data class ReceiptProfile(
    val address: String = "", val phone: String = "", val taxPin: String = "", val note: String = "",
    val vatRatePercent: Double = 16.0
)

/**
 * Turns the receipt settings into text lines for the printer, the PDF and the on-screen receipt, so all three agree.
 * Pure so the wrapping and labels are tested without a printer.
 */
object ReceiptLayout {
    const val MAX_FIELD = 80
    const val THERMAL_WIDTH = 32

    /** Header lines in print order: address, phone, tax PIN, then the free note. Blank fields are left out. */
    fun headerLines(p: ReceiptProfile, width: Int = THERMAL_WIDTH): List<String> {
        val raw = listOf(
            clean(p.address),
            clean(p.phone).let { if (it.isEmpty()) "" else "Tel: $it" },
            clean(p.taxPin).let { if (it.isEmpty()) "" else "PIN: $it" },
            clean(p.note)
        )
        return raw.filter { it.isNotEmpty() }.flatMap { wrap(it, width) }
    }

    /** Names the tax line after the real rate: "VAT 16%", "VAT 7.5%". */
    fun vatLabel(ratePercent: Double): String {
        val r = if (ratePercent.isNaN() || ratePercent < 0) 0.0 else ratePercent
        val text = if (r == Math.rint(r)) String.format(Locale.US, "%.0f", r) else String.format(Locale.US, "%.1f", r).trimEnd('0').trimEnd('.')
        return "VAT $text%"
    }

    /** One line of text, with control characters removed and an upper length so a stray paste cannot flood the receipt. */
    fun clean(s: String): String = s.filter { !it.isISOControl() }.trim().take(MAX_FIELD)

    /** Breaks text at spaces so no line is longer than [width]; a word longer than that is cut. */
    fun wrap(text: String, width: Int): List<String> {
        if (width < 8 || text.length <= width) return listOf(text)
        val lines = mutableListOf<String>()
        var line = StringBuilder()
        for (word in text.split(' ').filter { it.isNotEmpty() }) {
            var w = word
            while (w.length > width) {
                if (line.isNotEmpty()) { lines.add(line.toString()); line = StringBuilder() }
                lines.add(w.take(width)); w = w.drop(width)
            }
            if (line.isEmpty()) line.append(w)
            else if (line.length + 1 + w.length <= width) line.append(' ').append(w)
            else { lines.add(line.toString()); line = StringBuilder(w) }
        }
        if (line.isNotEmpty()) lines.add(line.toString())
        return lines
    }
}

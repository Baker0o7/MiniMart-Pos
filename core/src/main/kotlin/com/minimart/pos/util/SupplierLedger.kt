package com.minimart.pos.util

/** Goods received on one purchase order, priced at what the supplier charged. [paid] is everything paid against it, dated or not. */
data class SupplierBill(val poId: Long, val label: String, val at: Long, val value: Money, val paid: Money)

/** One dated payment to a supplier. */
data class SupplierPayment(val poId: Long, val at: Long, val amount: Money, val note: String = "")

enum class LedgerKind { BILL, PAYMENT }

/** A statement line. [balance] is what the shop owes after this line. */
data class LedgerLine(val at: Long, val kind: LedgerKind, val label: String, val amount: Money, val balance: Money)

data class Ageing(val current: Money, val days31to60: Money, val days61to90: Money, val over90: Money) {
    val total: Money get() = current + days31to60 + days61to90 + over90
}

/**
 * The account with one supplier: what was received, what was paid and what is still owed. Payments recorded before
 * dates were kept show as one "earlier payments" line at the time of the bill they paid, so the balance is right even
 * for old orders. Pure so the arithmetic is tested without a database.
 */
object SupplierLedger {
    /** What is owed on one bill. Never below zero: an overpayment is not a negative bill. */
    fun owed(b: SupplierBill): Money = if (b.value > b.paid) b.value - b.paid else Money.ZERO

    fun outstanding(bills: List<SupplierBill>): Money = bills.map { owed(it) }.sum()

    /** Statement lines oldest first with a running balance. */
    fun statement(bills: List<SupplierBill>, payments: List<SupplierPayment>): List<LedgerLine> {
        data class Raw(val at: Long, val order: Int, val kind: LedgerKind, val label: String, val amount: Money)
        val raws = mutableListOf<Raw>()
        for (b in bills) {
            raws += Raw(b.at, 0, LedgerKind.BILL, b.label, b.value)
            val dated = payments.filter { it.poId == b.poId }.map { it.amount }.sum()
            val undated = b.paid - dated
            if (undated.isPositive()) raws += Raw(b.at, 1, LedgerKind.PAYMENT, "${b.label}: earlier payments", undated)
        }
        for (p in payments) {
            val label = bills.firstOrNull { it.poId == p.poId }?.label ?: "Payment"
            raws += Raw(p.at, 1, LedgerKind.PAYMENT, if (p.note.isBlank()) label else "$label: ${p.note}", p.amount)
        }
        var balance = Money.ZERO
        return raws.sortedWith(compareBy<Raw> { it.at }.thenBy { it.order }).map {
            balance = if (it.kind == LedgerKind.BILL) balance + it.amount else balance - it.amount
            LedgerLine(it.at, it.kind, it.label, it.amount, balance)
        }
    }

    /** How old the unpaid money is, by the age of the bill it belongs to. */
    fun ageing(bills: List<SupplierBill>, now: Long): Ageing {
        var a = Money.ZERO; var b = Money.ZERO; var c = Money.ZERO; var d = Money.ZERO
        for (bill in bills) {
            val o = owed(bill)
            if (!o.isPositive()) continue
            val days = ((now - bill.at) / 86_400_000L).toInt()
            when { days <= 30 -> a += o; days <= 60 -> b += o; days <= 90 -> c += o; else -> d += o }
        }
        return Ageing(a, b, c, d)
    }

    /** The statement as CSV for the supplier or the accountant, with the same formula-safe cells as the other exports. */
    fun statementCsv(supplier: String, lines: List<LedgerLine>, currency: String, dateText: (Long) -> String): String = buildString {
        fun row(vararg c: String) = append(c.joinToString(",") { AccountingExport.cell(it) }).append("\r\n")
        row("Supplier statement", supplier); row("All amounts in $currency"); row("")
        row("Date", "Type", "Description", "Bill", "Payment", "Balance")
        for (l in lines) row(
            dateText(l.at), if (l.kind == LedgerKind.BILL) "Bill" else "Payment", l.label,
            if (l.kind == LedgerKind.BILL) AccountingExport.amount(l.amount) else "",
            if (l.kind == LedgerKind.PAYMENT) AccountingExport.amount(l.amount) else "",
            AccountingExport.amount(l.balance)
        )
    }
}

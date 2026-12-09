package com.minimart.pos.util

/** The five kinds of account in a double-entry ledger. Assets and expenses grow with debits; the rest grow with credits. */
enum class AccountType(val debitNormal: Boolean) { ASSET(true), LIABILITY(false), EQUITY(false), INCOME(false), EXPENSE(true) }

/** One account in the shop's chart of accounts. */
data class Account(val code: String, val name: String, val type: AccountType)

/**
 * The shop's chart of accounts. Kept small and fixed on purpose: a shop owner should be able to read every line.
 * Sales revenue, VAT payable, cost of goods, expenses, stock losses and each kind of money are separate accounts.
 */
object Accounts {
    const val CASH = "1000"          // the till drawer
    const val MPESA = "1010"         // M-Pesa received, waiting to be settled to the owner
    const val CARD = "1020"
    const val OTHER_FUNDS = "1030"   // money paid from outside the drawer (owner, bank, M-Pesa)
    const val RECEIVABLE = "1100"    // customers who owe on account
    const val INVENTORY = "1200"
    const val PAYABLE = "2000"       // suppliers we owe
    const val VAT_PAYABLE = "2100"
    const val EQUITY_STOCK = "3000"  // stock added with no supplier order (opening stock, imports, manual stock-in)
    const val REVENUE = "4000"       // sales at list price, excluding VAT
    const val DISCOUNTS = "4010"     // discounts given (reduces revenue)
    const val COGS = "5000"
    const val STOCK_LOSS = "5100"    // wastage, expiry, damage, theft, count shortages
    const val MPESA_FEES = "6910"    // charges Safaricom keeps when it pays out
    const val ADJUSTMENTS = "6900"   // customer account write-offs and corrections
    private const val EXPENSE_BASE = 6000

    private val fixed = listOf(
        Account(CASH, "Cash in drawer", AccountType.ASSET), Account(MPESA, "M-Pesa received", AccountType.ASSET),
        Account(CARD, "Card payments", AccountType.ASSET), Account(OTHER_FUNDS, "Funds outside the drawer", AccountType.ASSET),
        Account(RECEIVABLE, "Customers owe us", AccountType.ASSET), Account(INVENTORY, "Stock on hand", AccountType.ASSET),
        Account(PAYABLE, "We owe suppliers", AccountType.LIABILITY), Account(VAT_PAYABLE, "VAT payable", AccountType.LIABILITY),
        Account(EQUITY_STOCK, "Owner's stock and capital", AccountType.EQUITY),
        Account(REVENUE, "Sales revenue", AccountType.INCOME), Account(DISCOUNTS, "Discounts given", AccountType.EXPENSE),
        Account(COGS, "Cost of goods sold", AccountType.EXPENSE), Account(STOCK_LOSS, "Stock losses and wastage", AccountType.EXPENSE),
        Account(ADJUSTMENTS, "Customer account write-offs", AccountType.EXPENSE),
        Account(MPESA_FEES, "M-Pesa charges", AccountType.EXPENSE)
    )

    /** Expense categories keep their own account so rent and electricity are never mixed. Codes 6000-6099. */
    private val expenseCategories = listOf("SUPPLIER", "ELECTRICITY", "WATER", "RENT", "SALARY", "TRANSPORT", "PACKAGING", "CLEANING", "MAINTENANCE", "TAXES", "OTHER")

    fun expense(category: String): String {
        val i = expenseCategories.indexOf(category.uppercase()).let { if (it < 0) expenseCategories.lastIndex else it }
        return (EXPENSE_BASE + i).toString()
    }

    val all: List<Account> = fixed + expenseCategories.mapIndexed { i, c ->
        Account((EXPENSE_BASE + i).toString(), "Expense: " + c.lowercase().replaceFirstChar { it.uppercase() }, AccountType.EXPENSE)
    }

    private val byCode = all.associateBy { it.code }
    fun find(code: String): Account? = byCode[code]
    fun name(code: String): String = byCode[code]?.name ?: code
}

/** One debit or credit, in whole cents. Exactly one side is non-zero. */
data class PostingLine(val account: String, val debit: Long = 0L, val credit: Long = 0L) {
    init { require(debit >= 0 && credit >= 0 && (debit == 0L || credit == 0L)) { "A line is either a debit or a credit" } }
}

/** A journal entry before it is saved. [sourceType] and [sourceId] say which record caused it, so it is posted once. */
data class JournalDraft(val sourceType: String, val sourceId: Long, val at: Long, val memo: String, val lines: List<PostingLine>) {
    val debits: Long get() = lines.sumOf { it.debit }
    val credits: Long get() = lines.sumOf { it.credit }
    val isBalanced: Boolean get() = debits == credits && debits > 0

    /** The entry that undoes this one: every debit becomes a credit and the other way round. The original is never edited. */
    fun reversed(sourceType: String, at: Long, memo: String): JournalDraft =
        JournalDraft(sourceType, sourceId, at, memo, lines.map { PostingLine(it.account, debit = it.credit, credit = it.debit) })
}

/** What a sale looked like when it was made, as whole cents. [cashCents] is the cash share; the rest is paid by [method]. */
data class SaleFacts(
    val id: Long, val receipt: String, val at: Long, val totalCents: Long, val taxCents: Long, val discountCents: Long,
    val cashCents: Long, val method: String, val costCents: Long
)

/** Turns business events into balanced journal entries. Pure, so every rule is tested without a database. */
object JournalBuilder {
    const val SALE = "SALE"; const val SALE_REVERSAL = "SALE_REVERSAL"; const val EXPENSE = "EXPENSE"; const val STOCK_IN = "STOCK_IN"
    const val SUPPLIER_PAYMENT = "SUPPLIER_PAYMENT"; const val CUSTOMER_PAYMENT = "CUSTOMER_PAYMENT"; const val STOCK_LOSS = "STOCK_LOSS"
    const val ACCOUNT_ADJUSTMENT = "ACCOUNT_ADJUSTMENT"; const val MPESA_SETTLEMENT = "MPESA_SETTLEMENT"
    const val MANUAL_REVERSAL = "MANUAL_REVERSAL"

    private fun d(a: String, c: Long) = if (c > 0) PostingLine(a, debit = c) else null
    private fun k(a: String, c: Long) = if (c > 0) PostingLine(a, credit = c) else null

    /**
     * A sale: the money received (split by how it was paid) is debited; revenue at list price, VAT payable and discounts
     * balance it. Cost of goods moves out of stock in the same entry. Returns null for a sale with nothing in it.
     */
    fun sale(s: SaleFacts): JournalDraft? {
        if (s.totalCents <= 0) return null
        val cash = s.cashCents.coerceIn(0, s.totalCents)
        val rest = s.totalCents - cash
        val restAccount = when (s.method.uppercase()) { "MPESA" -> Accounts.MPESA; "CARD" -> Accounts.CARD; "CASH" -> Accounts.CASH; else -> Accounts.RECEIVABLE }
        val vat = s.taxCents.coerceIn(0, s.totalCents)
        val revenue = s.totalCents - vat + s.discountCents.coerceAtLeast(0)
        val lines = listOfNotNull(
            d(Accounts.CASH, cash), d(restAccount, rest), d(Accounts.DISCOUNTS, s.discountCents.coerceAtLeast(0)),
            k(Accounts.REVENUE, revenue), k(Accounts.VAT_PAYABLE, vat),
            d(Accounts.COGS, s.costCents), k(Accounts.INVENTORY, s.costCents)
        )
        return JournalDraft(SALE, s.id, s.at, "Sale ${s.receipt}", lines).also { check(it.isBalanced) { "Sale ${s.receipt} does not balance" } }
    }

    fun expense(id: Long, at: Long, category: String, title: String, cents: Long, fromDrawer: Boolean): JournalDraft? {
        if (cents <= 0) return null
        return JournalDraft(EXPENSE, id, at, "Expense: $title", listOf(
            PostingLine(Accounts.expense(category), debit = cents),
            PostingLine(if (fromDrawer) Accounts.CASH else Accounts.OTHER_FUNDS, credit = cents)))
    }

    /** Stock coming in at cost: owed to the supplier when it came from an order, otherwise added by the owner. */
    fun stockIn(batchId: Long, at: Long, memo: String, cents: Long, fromSupplierOrder: Boolean): JournalDraft? {
        if (cents <= 0) return null
        return JournalDraft(STOCK_IN, batchId, at, memo, listOf(
            PostingLine(Accounts.INVENTORY, debit = cents),
            PostingLine(if (fromSupplierOrder) Accounts.PAYABLE else Accounts.EQUITY_STOCK, credit = cents)))
    }

    fun supplierPayment(id: Long, at: Long, memo: String, cents: Long): JournalDraft? {
        if (cents <= 0) return null
        return JournalDraft(SUPPLIER_PAYMENT, id, at, memo, listOf(PostingLine(Accounts.PAYABLE, debit = cents), PostingLine(Accounts.OTHER_FUNDS, credit = cents)))
    }

    /** Safaricom pays out [grossCents] from the M-Pesa balance: the owner receives the rest after [feeCents] of charges. */
    fun mpesaSettlement(id: Long, at: Long, memo: String, grossCents: Long, feeCents: Long): JournalDraft? {
        if (grossCents <= 0 || feeCents < 0 || feeCents >= grossCents) return null
        return JournalDraft(MPESA_SETTLEMENT, id, at, memo, listOfNotNull(
            d(Accounts.OTHER_FUNDS, grossCents - feeCents), d(Accounts.MPESA_FEES, feeCents), k(Accounts.MPESA, grossCents)))
    }

    fun customerPayment(id: Long, at: Long, memo: String, cents: Long): JournalDraft? {
        if (cents <= 0) return null
        return JournalDraft(CUSTOMER_PAYMENT, id, at, memo, listOf(PostingLine(Accounts.CASH, debit = cents), PostingLine(Accounts.RECEIVABLE, credit = cents)))
    }

    fun stockLoss(id: Long, at: Long, memo: String, costCents: Long): JournalDraft? {
        if (costCents <= 0) return null
        return JournalDraft(STOCK_LOSS, id, at, memo, listOf(PostingLine(Accounts.STOCK_LOSS, debit = costCents), PostingLine(Accounts.INVENTORY, credit = costCents)))
    }

    /** A correction to a customer's account: positive lowers what they owe (a write-off), negative raises it. */
    fun accountAdjustment(id: Long, at: Long, memo: String, signedCents: Long): JournalDraft? {
        if (signedCents == 0L) return null
        val c = kotlin.math.abs(signedCents)
        return JournalDraft(ACCOUNT_ADJUSTMENT, id, at, memo,
            if (signedCents > 0) listOf(PostingLine(Accounts.ADJUSTMENTS, debit = c), PostingLine(Accounts.RECEIVABLE, credit = c))
            else listOf(PostingLine(Accounts.RECEIVABLE, debit = c), PostingLine(Accounts.ADJUSTMENTS, credit = c)))
    }

    /** The reversal of a sale (refund or void): the original entry with every debit and credit swapped, dated when it happened. */
    fun saleReversal(original: JournalDraft, at: Long, status: String): JournalDraft =
        original.reversed(SALE_REVERSAL, at, "${status.lowercase().replaceFirstChar { it.uppercase() }}: ${original.memo}")
}

/** One account's totals and balance, shown the way an accountant reads it: on the account's normal side. */
data class AccountBalance(val account: Account, val debit: Long, val credit: Long) {
    /** Positive when the account has the balance its type normally has. */
    val balance: Long get() = if (account.type.debitNormal) debit - credit else credit - debit
}

object TrialBalance {
    /** Totals per account from raw lines (account, debit, credit), only accounts with activity, in chart order. */
    fun build(lines: List<PostingLine>): List<AccountBalance> {
        val sums = lines.groupBy { it.account }.mapValues { (_, v) -> v.sumOf { it.debit } to v.sumOf { it.credit } }
        val known = Accounts.all.filter { sums.containsKey(it.code) }.map { AccountBalance(it, sums.getValue(it.code).first, sums.getValue(it.code).second) }
        val unknown = sums.keys.filter { Accounts.find(it) == null }.sorted()
            .map { AccountBalance(Account(it, it, AccountType.ASSET), sums.getValue(it).first, sums.getValue(it).second) }
        return known + unknown
    }

    fun totalDebits(b: List<AccountBalance>) = b.sumOf { it.debit }
    fun totalCredits(b: List<AccountBalance>) = b.sumOf { it.credit }
    fun isBalanced(b: List<AccountBalance>) = totalDebits(b) == totalCredits(b)

    /** Profit from the ledger itself: income less expenses (discounts, cost of goods, losses, expenses). */
    fun profit(b: List<AccountBalance>): Long =
        b.filter { it.account.type == AccountType.INCOME }.sumOf { it.balance } - b.filter { it.account.type == AccountType.EXPENSE }.sumOf { it.balance }
}

/** A comparison of what the ledger says with what another part of the app says. */
data class LedgerCheck(val title: String, val ledgerCents: Long, val otherCents: Long, val explanation: String) {
    val differenceCents: Long get() = ledgerCents - otherCents
    val matches: Boolean get() = differenceCents == 0L
}

object LedgerChecks {
    /** Within this many cents counts as a match: batch costs are rounded per line while the ledger rounds per batch. */
    const val TOLERANCE_CENTS = 5L

    fun inventory(ledger: Long, batchValue: Long) = LedgerCheck(
        Lang.t("Stock value", "قيمة المخزون"), ledger, batchValue,
        Lang.t("Ledger stock account against the value of the stock batches. A difference usually means stock was changed without a cost.", "حساب المخزون في الدفتر مقابل قيمة دفعات المخزون."))

    fun customers(ledger: Long, owed: Long) = LedgerCheck(
        Lang.t("Customers owe", "مستحقات العملاء"), ledger, owed,
        Lang.t("Ledger against the customer account balances.", "الدفتر مقابل أرصدة حسابات العملاء."))

    fun suppliers(ledger: Long, owed: Long) = LedgerCheck(
        Lang.t("We owe suppliers", "مستحقات الموردين"), ledger, owed,
        Lang.t("Ledger against supplier balances. Payments made before dated payments were kept show here.", "الدفتر مقابل أرصدة الموردين."))

    fun withinTolerance(c: LedgerCheck) = kotlin.math.abs(c.differenceCents) <= TOLERANCE_CENTS
}

/** The ledger as CSV for an accountant. Text cells are defused against spreadsheet formulas; numbers keep their real minus sign. */
object LedgerCsv {
    private fun a(cents: Long) = AccountingExport.amount(Money.fromCents(cents))

    fun trialBalance(b: List<AccountBalance>, store: String, period: String, currency: String): String = buildString {
        fun text(vararg c: String) = append(c.joinToString(",") { AccountingExport.cell(it) }).append("\r\n")
        text(store); text("Trial balance", period); text("All amounts in $currency"); text("")
        text("Code", "Account", "Type", "Debit", "Credit", "Balance")
        for (x in b) append(AccountingExport.cell(x.account.code)).append(',').append(AccountingExport.cell(x.account.name)).append(',')
            .append(x.account.type.name.lowercase()).append(',').append(a(x.debit)).append(',').append(a(x.credit)).append(',').append(a(x.balance)).append("\r\n")
        append("Total,,,").append(a(TrialBalance.totalDebits(b))).append(',').append(a(TrialBalance.totalCredits(b))).append(",\r\n")
        append("Profit from the ledger,,,,,").append(a(TrialBalance.profit(b))).append("\r\n")
    }

    /** One row per line so it opens as a normal table: date, entry, account, debit, credit. */
    fun journal(entries: List<JournalDraft>, store: String, period: String, currency: String, zone: java.time.ZoneId): String = buildString {
        fun text(vararg c: String) = append(c.joinToString(",") { AccountingExport.cell(it) }).append("\r\n")
        text(store); text("Journal", period); text("All amounts in $currency"); text("")
        text("Date", "Source", "Memo", "Account code", "Account", "Debit", "Credit")
        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).withZone(zone)
        for (e in entries) for (l in e.lines)
            append(fmt.format(java.time.Instant.ofEpochMilli(e.at))).append(',').append(AccountingExport.cell("${e.sourceType} #${e.sourceId}")).append(',')
                .append(AccountingExport.cell(e.memo)).append(',').append(AccountingExport.cell(l.account)).append(',').append(AccountingExport.cell(Accounts.name(l.account))).append(',')
                .append(if (l.debit > 0) a(l.debit) else "").append(',').append(if (l.credit > 0) a(l.credit) else "").append("\r\n")
    }
}

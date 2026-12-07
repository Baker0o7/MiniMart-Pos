package com.minimart.pos.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.entity.Product
import com.minimart.pos.data.entity.StockCount
import com.minimart.pos.data.entity.StockCountLine
import com.minimart.pos.data.entity.StockLoss
import com.minimart.pos.data.repository.CountError
import com.minimart.pos.data.repository.CountResult
import com.minimart.pos.data.repository.ExpiredStock
import com.minimart.pos.data.repository.LossResult
import com.minimart.pos.data.repository.ProductRepository
import com.minimart.pos.data.repository.SettingsRepository
import com.minimart.pos.data.repository.StockInsightsRepository
import com.minimart.pos.data.repository.StockLossRepository
import com.minimart.pos.data.repository.StockTakeRepository
import com.minimart.pos.util.AuditEvent
import com.minimart.pos.util.AuditLogger
import com.minimart.pos.util.ErrorAdvice
import com.minimart.pos.util.IntelligenceSummary
import com.minimart.pos.util.Lang
import com.minimart.pos.util.LossReason
import com.minimart.pos.util.PriceChange
import com.minimart.pos.util.PricePoint
import com.minimart.pos.util.ProductRecon
import com.minimart.pos.util.ReconSummary
import com.minimart.pos.util.StockInsight
import com.minimart.pos.util.StockIntelligence
import com.minimart.pos.util.StockLossRules
import com.minimart.pos.util.StockReconciliation
import com.minimart.pos.util.SupplierPrices
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the insight tabs (dashboard, reconciliation, supplier prices) show. Loaded on demand, not live. */
data class StockInsightsState(
    val loading: Boolean = true,
    val currency: String = "KES",
    val insights: List<StockInsight> = emptyList(),
    val summary: IntelligenceSummary? = null,
    val recon: List<ProductRecon> = emptyList(),
    val reconSummary: ReconSummary? = null,
    val prices: List<PricePoint> = emptyList(),
    val priceChanges: List<PriceChange> = emptyList()
)

/** A short result for the screen to show: [error] picks the colour. */
data class StockMessage(val text: String, val error: Boolean)

/**
 * One view model for the stock control screens: counting and approval, losses, and the three read-only views.
 * Counting and recording losses are open to every signed-in user; reviewing, approving, rejecting and recounting
 * need [canReview], which the screen sets from the signed-in user's role and which is checked again here.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StockControlViewModel @Inject constructor(
    private val insightsRepo: StockInsightsRepository,
    private val lossRepo: StockLossRepository,
    private val takeRepo: StockTakeRepository,
    private val productRepo: ProductRepository,
    private val uom: com.minimart.pos.data.repository.UomRepository,
    private val settings: SettingsRepository,
    private val audit: AuditLogger
) : ViewModel() {
    private companion object { const val DAY = 24L * 60 * 60 * 1000 }

    private var actor = ""
    private var canReview = false
    fun setActor(name: String, canReview: Boolean) { actor = name; this.canReview = canReview }

    private val _message = MutableStateFlow<StockMessage?>(null)
    val message: StateFlow<StockMessage?> = _message.asStateFlow()
    fun clearMessage() { _message.value = null }
    private fun ok(en: String, ar: String) { _message.value = StockMessage(Lang.t(en, ar), false) }
    private fun bad(en: String, ar: String) { _message.value = StockMessage(Lang.t(en, ar), true) }
    private fun failed(doing: String, e: Throwable) { _message.value = StockMessage(ErrorAdvice.explain(e, doing), true) }
    private fun needReview(): Boolean {
        if (canReview) return false
        bad("Only an owner or manager can do this.", "هذا الإجراء للمالك أو المدير فقط.")
        return true
    }

    // ── insight tabs ────────────────────────────────────────────────────────
    private val _insights = MutableStateFlow(StockInsightsState())
    val insights: StateFlow<StockInsightsState> = _insights.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _insights.value = _insights.value.copy(loading = true)
            try {
                val list = insightsRepo.intelligence()
                val recon = insightsRepo.reconcile()
                val prices = insightsRepo.pricePoints()
                _insights.value = StockInsightsState(
                    loading = false, currency = settings.currency.first(),
                    insights = list, summary = StockIntelligence.summarize(list),
                    recon = recon, reconSummary = StockReconciliation.summarize(recon),
                    prices = prices, priceChanges = SupplierPrices.changes(prices)
                )
            } catch (e: Exception) {
                _insights.value = _insights.value.copy(loading = false)
                failed(Lang.t("loading stock figures", "تحميل أرقام المخزون"), e)
            }
        }
    }

    // ── movement ledger ─────────────────────────────────────────────────────
    private val _movementDays = MutableStateFlow(7)
    val movementDays: StateFlow<Int> = _movementDays.asStateFlow()
    private val _movementReason = MutableStateFlow<String?>(null)
    val movementReason: StateFlow<String?> = _movementReason.asStateFlow()
    private val _movementRows = MutableStateFlow<List<com.minimart.pos.util.MovementRow>>(emptyList())
    val movementRows: StateFlow<List<com.minimart.pos.util.MovementRow>> = _movementRows.asStateFlow()

    fun setMovementReason(reason: String?) { _movementReason.value = reason }
    fun loadMovements(days: Int = _movementDays.value) {
        _movementDays.value = days
        viewModelScope.launch {
            try { _movementRows.value = insightsRepo.movements(System.currentTimeMillis() - days * 24L * 60 * 60 * 1000) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { failed(Lang.t("loading stock movements", "تحميل حركة المخزون"), e) }
        }
    }

    fun exportMovements(context: android.content.Context, onReady: (java.io.File) -> Unit) {
        viewModelScope.launch {
            try {
                val rows = com.minimart.pos.util.MovementLedger.filter(_movementRows.value, _movementReason.value)
                val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                val csv = com.minimart.pos.util.MovementLedger.csv(settings.storeName.first(),
                    "Last ${_movementDays.value} days", rows) { fmt.format(java.util.Date(it)) }
                onReady(com.minimart.pos.util.AccountingFiles.writeCsv(context, "stock_movements", csv))
            } catch (e: Exception) { failed(Lang.t("exporting stock movements", "تصدير حركة المخزون"), e) }
        }
    }

    init { refresh(); loadMovements() }

    // ── products to pick from ───────────────────────────────────────────────
    private val query = MutableStateFlow("")
    fun search(q: String) { query.value = q }
    val products: StateFlow<List<Product>> = combine(productRepo.getAllProducts(), query) { all, q ->
        val t = q.trim()
        if (t.isEmpty()) all.take(40) else all.filter { it.name.contains(t, true) || it.barcode.contains(t, true) }.take(40)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ── losses ──────────────────────────────────────────────────────────────
    val losses: StateFlow<List<StockLoss>> = lossRepo.lossesSince(System.currentTimeMillis() - 30 * DAY)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _expired = MutableStateFlow<List<ExpiredStock>>(emptyList())
    val expired: StateFlow<List<ExpiredStock>> = _expired.asStateFlow()
    fun loadExpired() { viewModelScope.launch { runCatching { _expired.value = lossRepo.expiredStock() } } }

    fun recordLoss(productId: Long, quantityText: String, reason: LossReason, note: String, done: () -> Unit) {
        viewModelScope.launch {
            val q = quantityText.trim().toDoubleOrNull()
            if (q == null) { bad("Type how much was lost.", "اكتب الكمية المفقودة."); return@launch }
            try {
                when (val r = lossRepo.record(productId, q, reason, note, actor)) {
                    is LossResult.Ok -> {
                        runCatching { audit.log(AuditEvent.STOCK_ADJUSTED, actor, "Loss ${reason.code} product=$productId qty=$q") }
                        ok("Loss recorded.", "تم تسجيل الخسارة."); loadExpired(); refresh(); done()
                    }
                    is LossResult.Refused -> when (r.problem) {
                        StockLossRules.Problem.BAD_QUANTITY -> bad("Enter a quantity above zero.", "أدخل كمية أكبر من صفر.")
                        StockLossRules.Problem.NOT_WHOLE -> bad("This product is counted in whole units.", "هذا المنتج يُعدّ بالوحدات الكاملة.")
                        StockLossRules.Problem.MORE_THAN_STOCK -> bad("That is more than is in stock.", "هذه الكمية أكبر من المخزون.")
                        StockLossRules.Problem.NOTE_NEEDED -> bad("Add a short note saying what happened.", "أضف ملاحظة قصيرة تشرح ما حدث.")
                    }
                    LossResult.NotFound -> bad("That product no longer exists.", "هذا المنتج لم يعد موجودًا.")
                }
            } catch (e: Exception) { failed(Lang.t("recording the loss", "تسجيل الخسارة"), e) }
        }
    }

    fun writeOffExpired() {
        viewModelScope.launch {
            try {
                val n = lossRepo.writeOffExpired(actor)
                runCatching { audit.log(AuditEvent.STOCK_ADJUSTED, actor, "Expired stock written off: $n products") }
                if (n == 0) ok("Nothing expired to write off.", "لا يوجد مخزون منتهي الصلاحية.")
                else ok("Wrote off $n expired products.", "تم شطب $n منتجات منتهية الصلاحية.")
                loadExpired(); refresh()
            } catch (e: Exception) { failed(Lang.t("writing off expired stock", "شطب المخزون المنتهي"), e) }
        }
    }

    fun reviewLoss(id: Long) { if (needReview()) return; viewModelScope.launch { runCatching { lossRepo.review(id, actor) }.onFailure { failed(Lang.t("reviewing the loss", "مراجعة الخسارة"), it) } } }
    fun reviewAllLosses() { if (needReview()) return; viewModelScope.launch { runCatching { lossRepo.reviewAll(actor) }.onFailure { failed(Lang.t("reviewing the losses", "مراجعة الخسائر"), it) } } }

    // ── stock takes ─────────────────────────────────────────────────────────
    val counts: StateFlow<List<StockCount>> = takeRepo.counts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val selected = MutableStateFlow<Long?>(null)
    val selectedId: StateFlow<Long?> = selected.asStateFlow()
    fun open(id: Long?) { selected.value = id }
    val selectedCount: StateFlow<StockCount?> = selected.flatMapLatest { id -> if (id == null) flowOf(null) else takeRepo.observeCount(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val lines: StateFlow<List<StockCountLine>> = selected.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else takeRepo.lines(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun countProblem(e: CountError) = when (e) {
        CountError.NOT_FOUND -> bad("That count or product no longer exists.", "هذا الجرد أو المنتج لم يعد موجودًا.")
        CountError.NOT_OPEN -> bad("This count is no longer open for counting.", "هذا الجرد لم يعد مفتوحًا للعدّ.")
        CountError.NOT_WAITING -> bad("This count is not waiting for a decision.", "هذا الجرد لا ينتظر قرارًا.")
        CountError.BAD_COUNT -> bad("Enter zero or more; whole numbers unless the product is weighed.", "أدخل صفرًا أو أكثر؛ أعدادًا صحيحة إلا للمنتجات الموزونة.")
        CountError.NO_LINES -> bad("Count at least one product first.", "اعدّ منتجًا واحدًا على الأقل أولًا.")
        CountError.NAME_NEEDED -> bad("Give the count a name, like \"Shelf A\".", "أعطِ الجرد اسمًا، مثل \"الرف أ\".")
    }

    fun startCount(name: String) {
        viewModelScope.launch {
            try {
                when (val r = takeRepo.start(name, actor)) {
                    is CountResult.Ok -> selected.value = r.id
                    is CountResult.Refused -> countProblem(r.error)
                }
            } catch (e: Exception) { failed(Lang.t("starting the count", "بدء الجرد"), e) }
        }
    }

    fun countProduct(productId: Long, text: String, done: () -> Unit) {
        val id = selected.value ?: return
        val v = text.trim().toDoubleOrNull()
        if (v == null) { bad("Type the number you counted.", "اكتب العدد الذي عددته."); return }
        viewModelScope.launch {
            try {
                when (val r = takeRepo.countProduct(id, productId, v)) {
                    is CountResult.Ok -> done()
                    is CountResult.Refused -> countProblem(r.error)
                }
            } catch (e: Exception) { failed(Lang.t("saving the count", "حفظ العدّ"), e) }
        }
    }

    /** Pack sizes to count in for a product, biggest first. Weighed products are counted in kilograms only. */
    suspend fun packsFor(productId: Long, weighed: Boolean): List<com.minimart.pos.util.PackSize> =
        if (weighed) emptyList() else runCatching {
            uom.packsFor(productId).filter { com.minimart.pos.util.UnitMath.validFactor(it.factor) }
                .map { com.minimart.pos.util.PackSize(it.unitCode, it.factor) }.distinctBy { it.factor }.sortedByDescending { it.factor }
        }.getOrDefault(emptyList())

    /** Writes the open count as a CSV and hands it to [onReady]. A blind count that is still open leaves the books out. */
    fun exportCount(context: android.content.Context, onReady: (java.io.File) -> Unit) {
        val id = selected.value ?: return
        viewModelScope.launch {
            try {
                val c = selectedCount.value ?: return@launch
                val rows = lines.value.map { com.minimart.pos.util.CountLine(it.productName, it.expected, it.counted, it.unitCost, it.weighed) }
                val show = c.status != StockCount.Status.OPEN
                val csv = com.minimart.pos.util.StockTakeCsv.build(settings.storeName.first(), c.name, c.status, rows, show, settings.currency.first())
                onReady(com.minimart.pos.util.AccountingFiles.writeCsv(context, "stock_count_${c.name}", csv))
            } catch (e: Exception) { failed(Lang.t("exporting the count", "تصدير الجرد"), e) }
        }
    }

    fun removeLine(lineId: Long) { viewModelScope.launch { runCatching { takeRepo.removeLine(lineId) } } }

    private fun decide(doing: String, after: String, afterAr: String, action: suspend (Long) -> CountResult) {
        val id = selected.value ?: return
        viewModelScope.launch {
            try {
                when (val r = action(id)) {
                    is CountResult.Ok -> ok(after, afterAr)
                    is CountResult.Refused -> countProblem(r.error)
                }
            } catch (e: Exception) { failed(doing, e) }
        }
    }

    fun submit() = decide(Lang.t("sending the count", "إرسال الجرد"), "Sent for approval.", "أُرسل للموافقة.") { takeRepo.submit(it, actor) }
    fun cancel() = decide(Lang.t("cancelling the count", "إلغاء الجرد"), "Count cancelled.", "أُلغي الجرد.") { takeRepo.cancel(it, actor) }
    fun reopen(note: String) { if (needReview()) return; decide(Lang.t("asking for a recount", "طلب إعادة العدّ"), "Sent back for a recount.", "أُعيد للعدّ مجددًا.") { takeRepo.reopen(it, actor, note) } }
    fun reject(note: String) { if (needReview()) return; decide(Lang.t("rejecting the count", "رفض الجرد"), "Count rejected. Stock was not changed.", "رُفض الجرد. لم يتغير المخزون.") { takeRepo.reject(it, actor, note) } }

    fun approve() {
        if (needReview()) return
        val id = selected.value ?: return
        viewModelScope.launch {
            try {
                val n = takeRepo.approve(id, actor)
                if (n < 0) bad("This count is not waiting for approval.", "هذا الجرد لا ينتظر الموافقة.")
                else {
                    runCatching { audit.log(AuditEvent.STOCK_ADJUSTED, actor, "Stock take #$id approved: $n products changed") }
                    ok("Approved. $n products updated.", "تمت الموافقة. حُدّث $n منتجات.")
                    refresh()
                }
            } catch (e: Exception) { failed(Lang.t("approving the count", "اعتماد الجرد"), e) }
        }
    }
}

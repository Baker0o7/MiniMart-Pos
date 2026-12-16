package com.minimart.pos.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.minimart.pos.util.Lang
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.entity.*
import com.minimart.pos.data.repository.ProductRepository
import com.minimart.pos.data.repository.SaleRepository
import com.minimart.pos.data.repository.SettingsRepository
import com.minimart.pos.scanner.KeyboardScanner
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject

data class CartUiState(
    val items: List<CartItem> = emptyList(),
    val discount: Double = 0.0,
    val isLoading: Boolean = false,
    val lastScannedProduct: Product? = null,
    val error: String? = null,
    val completedSaleId: Long? = null,
    // A weighed product was added by plain barcode / search (no scale ticket): the screen asks the
    // cashier for the weight instead of adding it as "1 unit" at a meaningless price.
    val pendingWeighProduct: Product? = null,
    // A scanned barcode matched no product: the screen offers to add it.
    val unknownBarcode: String? = null,
    // The line the cashier just removed, so the screen can offer Undo for a few seconds.
    val removedItem: CartItem? = null,
    val removedIndex: Int = 0
) {
    // Bug fix: these aggregate properties used Double's sumOf{} — repeated floating-
    // point addition across every cart line, which is exactly where IEEE-754 rounding
    // error compounds (0.1 + 0.2 != 0.3 in binary floating point). On a cart with many
    // lines this can produce a subtotal/total that's off by a fraction of a cent from
    // what summing the same prices on paper would give. Rewritten to sum via Money
    // (exact Long cents) internally, converting back to Double only at the public API
    // boundary — so state.total (the number that decides how much cash to collect) is
    // now cent-exact, with zero changes needed anywhere else that reads these
    // properties (CheckoutScreen, ScannerCartScreen, ReceiptScreen all keep working
    // exactly as before).
    val subtotal: Double get() = items.fold(com.minimart.pos.util.Money.ZERO) { acc, item ->
        acc + com.minimart.pos.util.Money.fromDouble(item.lineSubtotal) }.toDouble()
    val totalTax: Double get() = items.fold(com.minimart.pos.util.Money.ZERO) { acc, item ->
        acc + com.minimart.pos.util.Money.fromDouble(item.lineTax) }.toDouble()          // extracted VAT (display only)
    // The global discount is re-capped on every read: items can be removed or reduced after it
    // was applied, and a stale oversized discount used to floor the total at 0 (goods given
    // away) while recording a discountAmount larger than the cart itself.
    private val effectiveGlobalDiscount: com.minimart.pos.util.Money get() {
        val lineDiscounts = items.fold(com.minimart.pos.util.Money.ZERO) { acc, item ->
            acc + com.minimart.pos.util.Money.fromDouble(item.lineDiscount) }
        val room = (com.minimart.pos.util.Money.fromDouble(subtotal) - lineDiscounts)
            .coerceAtLeast(com.minimart.pos.util.Money.ZERO)
        return com.minimart.pos.util.Money.fromDouble(discount)
            .coerceIn(com.minimart.pos.util.Money.ZERO, room)
    }
    val totalDiscount: Double get() = items.fold(effectiveGlobalDiscount) { acc, item ->
        acc + com.minimart.pos.util.Money.fromDouble(item.lineDiscount) }.toDouble()
    // Bug fix: total had no floor — if a discount (global or per-item) ever exceeded the
    // subtotal, total went negative. This broke checkout validation downstream: `cashAmount
    // >= total` became trivially true for ANY amount (even KES 0) since any number is >= a
    // negative number, and `change` could show a large bogus amount owed back to the
    // customer. The setters above now clamp discounts at the source, but this floor is kept
    // as a second line of defense in case any future code path mutates discount/lineDiscount
    // directly without going through setItemDiscount/setGlobalDiscount.
    val total: Double get() = (com.minimart.pos.util.Money.fromDouble(subtotal) -
        com.minimart.pos.util.Money.fromDouble(totalDiscount)).coerceAtLeast(com.minimart.pos.util.Money.ZERO).toDouble()
    val itemCount: Int get() = items.sumOf { it.quantity }
    val isEmpty: Boolean get() = items.isEmpty()
}

sealed class CheckoutResult {
    data class Success(val saleId: Long, val change: Double) : CheckoutResult()
    data class Error(val message: String) : CheckoutResult()
}

@HiltViewModel
class CartViewModel @Inject constructor(
    private val productRepo: ProductRepository,
    private val saleRepo: SaleRepository,
    private val settingsRepo: SettingsRepository,
    private val cashDrawer: com.minimart.pos.printer.CashDrawerManager,
    private val customerRepo: com.minimart.pos.data.repository.CustomerRepository,
    private val uomRepo: com.minimart.pos.data.repository.UomRepository,
    private val auditLogger: com.minimart.pos.util.AuditLogger,
    private val completeSale: com.minimart.pos.domain.usecase.CompleteSaleUseCase,
    private val customerDisplay: com.minimart.pos.display.CustomerDisplayHub,
    private val batches: com.minimart.pos.data.repository.BatchRepository,
    keyboardScanner: KeyboardScanner
) : ViewModel() {

    private val _uiState = MutableStateFlow(CartUiState())
    val uiState: StateFlow<CartUiState> = _uiState.asStateFlow()

    private val _checkoutResult = MutableSharedFlow<CheckoutResult>(extraBufferCapacity = 1)
    val checkoutResult: SharedFlow<CheckoutResult> = _checkoutResult.asSharedFlow()

    val currency = settingsRepo.currency.stateIn(viewModelScope, SharingStarted.Eagerly, "KES")
    val loggedInUserId = settingsRepo.loggedInUserId.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The shop's carton deals by product. Read when a line is created; refreshed on lines already in the cart. */
    @Volatile private var packDeals: Map<Long, List<com.minimart.pos.util.PackDeal>> = emptyMap()
    private fun dealsFor(productId: Long) = packDeals[productId].orEmpty()

    init {
        // Keep carton deals current, including on lines already in the cart (a price edited mid-sale applies at once).
        viewModelScope.launch {
            uomRepo.observePackDeals()
                .catch { /* deals are an extra: a failure leaves normal prices */ }
                .collect { map ->
                    packDeals = map
                    _uiState.update { st -> st.copy(items = st.items.map { it.copy(deals = map[it.product.id].orEmpty()) }) }
                }
        }
        // Mirror the cart on the customer-facing display.
        viewModelScope.launch {
            _uiState.collect { st ->
                customerDisplay.showCart(
                    lines = st.items.map { ci ->
                        com.minimart.pos.display.DisplayLine(
                            name = ci.product.name,
                            qty = if (ci.product.isWeighed && ci.weightKg > 0) ci.displayWeight
                                  else "${ci.quantity} × ${String.format(java.util.Locale.US, "%,.2f", ci.product.price)}",
                            total = ci.lineTotal
                        )
                    },
                    subtotal = st.subtotal, discount = st.totalDiscount, total = st.total
                )
            }
        }
        // Rescue a sale that was in progress when the phone died: put it on hold, then keep saving the live cart.
        viewModelScope.launch {
            try {
                val draft = com.minimart.pos.util.HeldCarts.decode(settingsRepo.cartDraftJson.first()).firstOrNull()
                if (draft != null) {
                    if (com.minimart.pos.util.CartRecovery.shouldRecover(draft.createdAt, draft.lines.size, System.currentTimeMillis())) {
                        heldMutex.withLock {
                            val current = com.minimart.pos.util.HeldCarts.decode(settingsRepo.heldCartsJson.first())
                            if (current.none { it.id == draft.id })
                                settingsRepo.setHeldCartsJson(com.minimart.pos.util.HeldCarts.encode(com.minimart.pos.util.HeldCarts.add(current, draft)))
                        }
                    }
                    settingsRepo.setCartDraftJson("")
                }
                _uiState.map { st -> st.items.map { Triple(it.product.id, it.quantity, it.weightKg) } to st.discount }
                    .distinctUntilChanged()
                    .collectLatest { (lines, _) ->
                        if (lines.isEmpty()) { settingsRepo.setCartDraftJson(""); return@collectLatest }
                        kotlinx.coroutines.delay(com.minimart.pos.util.CartRecovery.SAVE_DELAY_MS)
                        val st = _uiState.value
                        if (st.items.isEmpty()) return@collectLatest
                        val now = System.currentTimeMillis()
                        settingsRepo.setCartDraftJson(com.minimart.pos.util.HeldCarts.encode(listOf(com.minimart.pos.util.HeldCart(
                            id = now, createdAt = now, discount = st.discount, total = st.total, itemCount = st.itemCount,
                            lines = st.items.map { com.minimart.pos.util.HeldLine(it.product.id, it.quantity, it.weightKg, it.discount) }))))
                    }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { /* recovery is a safety net: never let it break selling */ }
        }
        // Listen to keyboard/HID scanner events
        viewModelScope.launch {
            keyboardScanner.barcodeFlow
                .catch { /* keyboard scanner error — ignore, flow auto-resumes */ }
                .collect { barcode -> processBarcode(barcode) }
        }
    }

    // ── Barcode handling ──────────────────────────────────────────────────────

    fun processBarcode(rawBarcode: String) {
        // Blank, oversized or control-character input is dropped before it reaches a lookup or banner.
        val barcode = com.minimart.pos.scanner.BarcodeNormalizer.normalize(rawBarcode) ?: return
        viewModelScope.launch {
            // A lookup that threw used to leave isLoading stuck at true, and checkout() refuses to
            // run while isLoading is set — the till then looked frozen until the app was restarted.
            try { lookupBarcode(barcode) } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { _uiState.update { it.copy(isLoading = false, error = com.minimart.pos.util.ErrorAdvice.explain(e, "Scan")) } }
        }
    }

    private suspend fun lookupBarcode(barcode: String) {
        run {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val clean = barcode.trim()

            // ── PLU / variable-weight barcode (scale-printed, prefix "2", 13 digits) ──
            val pluResult = com.minimart.pos.util.PluDecoder.decode(clean)
            if (pluResult != null) {
                val weighedProduct = productRepo.getProductByPlu(pluResult.pluCode)
                if (weighedProduct != null && weighedProduct.isWeighed) {
                    val price = com.minimart.pos.util.PluDecoder.calculatePrice(
                        weighedProduct.pricePerKg, pluResult.weightKg)
                    addWeighedItem(weighedProduct, pluResult.weightKg, price)
                    com.minimart.pos.util.ScanFeedback.ok()
                    _uiState.update { it.copy(isLoading = false, lastScannedProduct = weighedProduct, error = null) }
                    return@run
                }
                // Not a recognized PLU product — fall through and try as a regular barcode
            }

            // ── Regular fixed-price barcode ──────────────────────────────────
            val product = productRepo.getByBarcode(clean)
            if (product == null) {
                // Not a product barcode: it may be the barcode on a carton, which adds the whole pack.
                val pack = uomRepo.packForBarcode(clean)
                if (pack != null) {
                    val (unit, packProduct) = pack
                    if (packProduct.stock < unit.factor) {
                        com.minimart.pos.util.ScanFeedback.problem()
                        _uiState.update { it.copy(isLoading = false, error = Lang.t("Only ${packProduct.stock} ${packProduct.name} in stock, not a full ${unit.unitCode} of ${unit.factor}", "المتاح ${packProduct.stock} من ${packProduct.name} فقط، أقل من ${unit.unitCode} كاملة (${unit.factor})")) }
                        return@run
                    }
                    addUnits(packProduct, unit.factor)
                    com.minimart.pos.util.ScanFeedback.ok()
                    _uiState.update { it.copy(isLoading = false, lastScannedProduct = packProduct) }
                    return@run
                }
                com.minimart.pos.util.ScanFeedback.problem()
                _uiState.update { it.copy(isLoading = false, error = Lang.t("Product not found: $clean", "المنتج غير موجود: $clean"), unknownBarcode = clean) }
                return@run
            }
            if (product.isWeighed) {
                // Also avoids the integer-stock check below, which wrongly blocked e.g. 0.5 kg in stock.
                com.minimart.pos.util.ScanFeedback.ok()
                _uiState.update { it.copy(isLoading = false, pendingWeighProduct = product, error = null) }
                return@run
            }
            if (product.stock <= 0) {
                com.minimart.pos.util.ScanFeedback.problem()
                _uiState.update { it.copy(isLoading = false, error = "${product.name} is out of stock") }
                return@run
            }
            addToCart(product)
            com.minimart.pos.util.ScanFeedback.ok()
            _uiState.update { it.copy(isLoading = false, lastScannedProduct = product, error = null) }
        }
    }

    fun clearUnknownBarcode() { _uiState.update { it.copy(unknownBarcode = null) } }

    /** Saves a product created from an unknown scan and puts it straight into the cart. */
    fun createAndAdd(product: Product) {
        viewModelScope.launch {
            try {
                if (productRepo.getByBarcode(product.barcode) != null) {
                    _uiState.update { it.copy(unknownBarcode = null, error = Lang.t("Barcode already used by another product", "الباركود مستخدم لمنتج آخر")) }
                    return@launch
                }
                productRepo.releaseDeletedBarcode(product.barcode)
                productRepo.insert(product)
                val saved = productRepo.getByBarcode(product.barcode)
                _uiState.update { it.copy(unknownBarcode = null, error = null) }
                if (saved != null) {
                    if (saved.isWeighed) _uiState.update { it.copy(pendingWeighProduct = saved) }
                    else if (saved.stock > 0) { addToCart(saved); _uiState.update { it.copy(lastScannedProduct = saved) } }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(unknownBarcode = null, error = Lang.t("Could not save product. ", "تعذّر حفظ المنتج. ") + com.minimart.pos.util.ErrorAdvice.reason(e)) }
            }
        }
    }

    /** Adds or updates a weighed item in the cart. Weight comes from a scale-printed PLU barcode. */
    fun addWeighedItem(product: Product, weightKg: Double, price: Double) {
        _uiState.update { state ->
            val existingIdx = state.items.indexOfFirst { it.product.id == product.id }
            val newItems = if (existingIdx >= 0) {
                // Re-scanning the same weighed product replaces its weight (doesn't stack — a
                // second scale ticket means a fresh weighing, not "add another").
                state.items.toMutableList().also {
                    it[existingIdx] = it[existingIdx].copy(weightKg = weightKg, product = product.copy(price = price))
                }
            } else {
                state.items + CartItem(product = product.copy(price = price), quantity = 1, weightKg = weightKg)
            }
            state.copy(items = newItems, error = null, pendingWeighProduct = null)
        }
    }

    fun clearWeightRequest() { _uiState.update { it.copy(pendingWeighProduct = null) } }

    // ── Cart mutations ────────────────────────────────────────────────────────

    fun addToCart(product: Product) {
        if (product.isWeighed) {
            _uiState.update { it.copy(pendingWeighProduct = product, error = null) }
            return
        }
        val state = _uiState.value
        val existing = state.items.indexOfFirst { it.product.id == product.id }
        if (existing >= 0) {
            val item = state.items[existing]
            if (item.quantity >= product.stock) {
                _uiState.update { it.copy(error = Lang.t("Max stock reached for ${product.name}", "بلغت الكمية المتاحة من ${product.name}")) }
                return
            }
            val updated = state.items.toMutableList().also {
                it[existing] = item.copy(quantity = item.quantity + 1)
            }
            _uiState.update { it.copy(items = updated, error = null) }
            warnIfExpiring(product, item.quantity + 1)
        } else {
            // Bug fix: previously a brand-new item skipped the stock check entirely,
            // allowing out-of-stock products to be added with quantity = 1.
            if (product.stock <= 0 && !product.isWeighed) {
                _uiState.update { it.copy(error = "${product.name} is out of stock") }
                return
            }
            _uiState.update { it.copy(items = it.items + CartItem(product = product, quantity = 1, deals = dealsFor(product.id)), error = null) }
            warnIfExpiring(product, 1)
        }
    }

    /**
     * Stock is sold earliest-expiry first, so the batch the cashier is about to hand over may be past its date.
     * The item is still added (a date can be typed wrongly), but the cashier is told before the customer leaves.
     */
    private fun warnIfExpiring(product: Product, qty: Int) {
        viewModelScope.launch {
            val check = try { batches.expiryCheck(product.id, qty.toDouble()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return@launch }
            val day = SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(check.expiry))
            val msg = when (check.status) {
                com.minimart.pos.util.ExpiryStatus.EXPIRED ->
                    Lang.t("${product.name} expired on $day. Check the date on the pack before selling.", "انتهت صلاحية ${product.name} في $day. تحقق من التاريخ قبل البيع.")
                com.minimart.pos.util.ExpiryStatus.SOON ->
                    Lang.t("${product.name} expires on $day.", "تنتهي صلاحية ${product.name} في $day.")
                com.minimart.pos.util.ExpiryStatus.OK -> return@launch
            }
            _uiState.update { it.copy(error = msg) }
        }
    }

    /**
     * Adds [units] of the product's main unit in one tap, for a pack (1 carton = 24 pcs adds 24). The line stays in the
     * main unit, so stock, cost, refunds and receipts work exactly as for single items; stock is checked for the whole amount.
     */
    fun addUnits(product: Product, units: Int) {
        if (units < 1 || product.isWeighed) return
        val state = _uiState.value
        val existing = state.items.indexOfFirst { it.product.id == product.id }
        val current = if (existing >= 0) state.items[existing].quantity else 0
        val wanted = current.toLong() + units
        if (wanted > product.stock) {
            val left = (product.stock - current).coerceAtLeast(0)
            _uiState.update { it.copy(error = Lang.t("Only $left more of ${product.name} in stock", "المتاح فقط $left إضافية من ${product.name}")) }
            return
        }
        val updated = if (existing >= 0) state.items.toMutableList().also { it[existing] = it[existing].copy(quantity = wanted.toInt()) }
                      else state.items + CartItem(product = product, quantity = wanted.toInt(), deals = dealsFor(product.id))
        _uiState.update { it.copy(items = updated, error = null) }
    }

    fun updateQuantity(productId: Long, quantity: Int) {
        _uiState.update { state ->
            if (quantity <= 0) {
                withoutLine(state, productId)
            } else {
                // Bug fix: coerceAtMost(stock) could silently produce 0 when stock == 0,
                // leaving a ghost cart line (KES 0.00) that the stepper couldn't remove.
                // Now: if the coerced result is 0, remove the line instead of keeping it.
                val newItems = state.items.mapNotNull {
                    if (it.product.id != productId) return@mapNotNull it
                    if (it.product.isWeighed) return@mapNotNull it // weighed items aren't unit-tracked
                    val coerced = quantity.coerceAtMost(it.product.stock)
                    if (coerced <= 0) null else it.copy(quantity = coerced)
                }
                state.copy(items = newItems)
            }
        }
    }

    fun removeFromCart(productId: Long) {
        _uiState.update { withoutLine(it, productId) }
    }

    /** Removes a cart line and remembers it (and its position) for [undoRemove]. */
    private fun withoutLine(state: CartUiState, productId: Long): CartUiState {
        val index = state.items.indexOfFirst { it.product.id == productId }
        if (index < 0) return state
        return state.copy(
            items = state.items.filterIndexed { i, _ -> i != index },
            removedItem = state.items[index], removedIndex = index
        )
    }

    /** Puts the last removed line back where it was (unless the same product was added again meanwhile). */
    fun undoRemove() {
        _uiState.update { s ->
            val gone = s.removedItem ?: return@update s
            if (s.items.any { it.product.id == gone.product.id }) s.copy(removedItem = null)
            else s.copy(
                items = s.items.toMutableList().apply { add(s.removedIndex.coerceIn(0, size), gone) },
                removedItem = null
            )
        }
    }

    fun dismissUndo() {
        _uiState.update { if (it.removedItem == null) it else it.copy(removedItem = null) }
    }

    fun setItemDiscount(productId: Long, discount: Double) {
        _uiState.update { state ->
            state.copy(items = state.items.map {
                if (it.product.id == productId) {
                    // Bug fix: discount was only floored at 0, never capped — a discount
                    // larger than the line's own subtotal made that line's total negative,
                    // which then let `total` (cart-wide) go negative too (see below).
                    val maxAllowed = (it.lineSubtotal - it.dealDiscount).coerceAtLeast(0.0)
                    it.copy(discount = discount.coerceIn(0.0, maxAllowed))
                } else it
            })
        }
    }

    private var discountAuditJob: kotlinx.coroutines.Job? = null

    fun setGlobalDiscount(discount: Double) {
        val state = _uiState.value
        val remainingAfterLineDiscounts = (state.subtotal - state.items.sumOf { it.lineDiscount }).coerceAtLeast(0.0)
        val clamped = discount.coerceIn(0.0, remainingAfterLineDiscounts)
        _uiState.update { it.copy(discount = clamped) }
        // The amount is typed digit by digit; log the settled value once, not every keystroke.
        discountAuditJob?.cancel()
        if (clamped > 0.0) {
            discountAuditJob = viewModelScope.launch {
                kotlinx.coroutines.delay(1500)
                auditLogger.log(com.minimart.pos.util.AuditEvent.DISCOUNT_APPLIED,
                    detail = "Global discount KES ${String.format(java.util.Locale.US, "%.2f", clamped)} on cart of KES ${String.format(java.util.Locale.US, "%.2f", state.subtotal)}")
            }
        }
    }

    /** Forget the autosaved copy of the cart (best effort: it is only a safety net). */
    private suspend fun dropDraft() { try { settingsRepo.setCartDraftJson("") } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {} }

    fun clearCart() {
        _uiState.update { CartUiState() }
    }

    // ── Held (parked) sales ───────────────────────────────────────────────────
    // A sale can be set aside while the next customer is served. Parked sales are saved, so they
    // survive the app closing. Stock is NOT reserved; prices and stock are re-read when resumed.
    private val heldMutex = kotlinx.coroutines.sync.Mutex()
    val heldCarts: StateFlow<List<com.minimart.pos.util.HeldCart>> = settingsRepo.heldCartsJson
        .map { com.minimart.pos.util.HeldCarts.decode(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun holdCurrentSale() {
        val st = _uiState.value
        if (st.items.isEmpty()) return
        val now = System.currentTimeMillis()
        val held = com.minimart.pos.util.HeldCart(
            id = now, createdAt = now, discount = st.discount, total = st.total, itemCount = st.itemCount,
            lines = st.items.map { com.minimart.pos.util.HeldLine(it.product.id, it.quantity, it.weightKg, it.discount) }
        )
        viewModelScope.launch {
            try {
                heldMutex.withLock {
                    val current = com.minimart.pos.util.HeldCarts.decode(settingsRepo.heldCartsJson.first())
                    settingsRepo.setHeldCartsJson(com.minimart.pos.util.HeldCarts.encode(
                        com.minimart.pos.util.HeldCarts.add(current, held)))
                }
                // Cleared only after it is safely saved.
                _uiState.update { CartUiState() }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                _uiState.update { it.copy(error = Lang.t("Couldn't hold the sale. ", "تعذّر تعليق عملية البيع. ") + com.minimart.pos.util.ErrorAdvice.reason(e)) }
            }
        }
    }

    fun resumeHeld(id: Long) {
        if (_uiState.value.items.isNotEmpty()) {
            _uiState.update { it.copy(error = Lang.t("Hold or finish the current sale first", "علّق عملية البيع الحالية أو أنهِها أولًا")) }
            return
        }
        viewModelScope.launch {
            try {
                heldMutex.withLock {
                    val current = com.minimart.pos.util.HeldCarts.decode(settingsRepo.heldCartsJson.first())
                    val held = current.firstOrNull { it.id == id } ?: return@withLock
                    var left = 0
                    val items = held.lines.mapNotNull { line ->
                        val p = productRepo.getById(line.productId)
                        if (p == null || !p.isActive) { left++; return@mapNotNull null }
                        if (p.isWeighed) {
                            if (line.weightKg <= 0.0) { left++; return@mapNotNull null }
                            CartItem(
                                product = p.copy(price = com.minimart.pos.util.PluDecoder.calculatePrice(p.pricePerKg, line.weightKg)),
                                quantity = 1, weightKg = line.weightKg, discount = line.discount)
                        } else {
                            val qty = line.quantity.coerceAtMost(p.stock)
                            if (qty <= 0) { left++; return@mapNotNull null }
                            CartItem(product = p, quantity = qty, discount = line.discount, deals = dealsFor(p.id))
                        }
                    }
                    settingsRepo.setHeldCartsJson(com.minimart.pos.util.HeldCarts.encode(
                        com.minimart.pos.util.HeldCarts.remove(current, id)))
                    _uiState.update {
                        CartUiState(
                            items = items, discount = held.discount,
                            error = if (left > 0) "$left item(s) are no longer available and were left out" else null
                        )
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                _uiState.update { it.copy(error = Lang.t("Couldn't resume the sale. ", "تعذّر استئناف عملية البيع. ") + com.minimart.pos.util.ErrorAdvice.reason(e)) }
            }
        }
    }

    fun discardHeld(id: Long) {
        viewModelScope.launch {
            try {
                heldMutex.withLock {
                    val current = com.minimart.pos.util.HeldCarts.decode(settingsRepo.heldCartsJson.first())
                    settingsRepo.setHeldCartsJson(com.minimart.pos.util.HeldCarts.encode(
                        com.minimart.pos.util.HeldCarts.remove(current, id)))
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null, lastScannedProduct = null) }
    }

    // ── Checkout ──────────────────────────────────────────────────────────────

    /** True from the moment a checkout starts until its coroutine ends, so a second tap on Pay stays silent. */
    @Volatile private var checkoutRunning = false

    private suspend fun markCheckoutRunning() {
        checkoutRunning = true
        kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion { checkoutRunning = false }
    }

    /**
     * Pay was tapped while a scanned item was still being looked up. Before, that tap did nothing at all and the
     * till looked frozen; now it says why. A double tap on Pay itself (a checkout already running) stays silent.
     */
    private fun tellScanIsBusy() {
        if (checkoutRunning) return
        _uiState.update {
            it.copy(error = com.minimart.pos.util.Lang.t(
                "Still adding the scanned item. Tap Pay again in a moment.",
                "ما زال يجري إضافة الصنف الممسوح. اضغط دفع مرة أخرى بعد لحظة."))
        }
    }

    fun checkout(
        paymentMethod: PaymentMethod,
        amountPaid: Double,
        mpesaRef: String? = null,
        customerId: Long? = null
    ) {
        viewModelScope.launch {
            // Bug fix: no guard existed against calling checkout() twice in quick
            // succession — a fast double-tap on "Complete Sale" (before Compose
            // recomposes the button to enabled=false, which only happens on the NEXT
            // frame after _uiState.update completes) could launch two concurrent
            // coroutines that both read the same cart state, both insert a sale, and
            // both decrement stock — producing two receipts for one physical
            // transaction. This check must run synchronously as the very first line,
            // before any suspension point, so the second call sees isLoading=true
            // immediately rather than racing to read a stale false value.
            if (_uiState.value.isLoading) { tellScanIsBusy(); return@launch }
            val state = _uiState.value
            if (state.isEmpty) return@launch
            _uiState.update { it.copy(isLoading = true) }
            markCheckoutRunning()

            try {
                val counter = settingsRepo.incrementReceiptCounter()
                val receiptNum = buildReceiptNumber(counter)
                val userId = loggedInUserId.value ?: 1L

                val sale = Sale(
                    receiptNumber = receiptNum,
                    subtotal = state.subtotal,
                    taxAmount = state.totalTax,
                    discountAmount = state.totalDiscount,
                    totalAmount = state.total,
                    amountPaid = amountPaid,
                    changeGiven = (amountPaid - state.total).coerceAtLeast(0.0),
                    // Only CASH payments put physical cash in the till; everything else
                    // (MPESA, CARD, CREDIT) is 0 for till-reconciliation purposes.
                    // Cash kept in the till = the bill, not the (larger) note handed over — change goes back out.
                    cashPortion = if (paymentMethod == PaymentMethod.CASH) minOf(amountPaid, state.total) else 0.0,
                    paymentMethod = paymentMethod,
                    mpesaRef = mpesaRef,
                    cashierId = userId
                )

                val saleItems = state.items.map { cartItem ->
                    SaleItem(
                        saleId = 0L, // set by DAO
                        productId = cartItem.product.id,
                        productBarcode = cartItem.product.barcode,
                        productName = cartItem.product.name,
                        unitPrice = cartItem.product.price,
                        quantity = cartItem.quantity,
                        discountAmount = cartItem.lineDiscount,
                        taxAmount = cartItem.lineTax,
                        lineTotal = cartItem.lineTotal,
                        weightKg = cartItem.weightKg  // 0.0 for non-weighed items
                    )
                }

                val isCredit = sale.paymentMethod == PaymentMethod.CREDIT
                val saleId = completeSale(
                    sale, saleItems,
                    customerId = customerId,
                    creditAmount = if (isCredit) sale.totalAmount else 0.0,
                    purchaseAmount = if (isCredit) 0.0 else sale.totalAmount
                )
                // Auto-open cash drawer on cash payment if enabled
                if (sale.paymentMethod == PaymentMethod.CASH) {
                    try {
                        val autoOpen = settingsRepo.cashDrawerOnSale.first()
                        if (autoOpen) cashDrawer.openDrawer()
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e
                    } catch (e: Exception) { com.minimart.pos.util.ErrorAdvice.explainDevice(e, "Opening the cash drawer", "cash drawer") }
                }
                customerDisplay.showThanks(sale.totalAmount, sale.changeGiven)
                dropDraft() // the sale is saved: a restart must not offer it back as a held sale
                _uiState.update { CartUiState() } // clear cart after sale
                // The sale is already saved: a failing audit write must not report "Checkout failed".
                runCatching { auditLogger.log(com.minimart.pos.util.AuditEvent.SALE_COMPLETED,
                    detail = "Receipt #${sale.receiptNumber} • KES ${String.format(java.util.Locale.US, "%.2f", sale.totalAmount)} • ${sale.paymentMethod.name}") }
                _checkoutResult.emit(CheckoutResult.Success(saleId, sale.changeGiven))
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = com.minimart.pos.util.ErrorAdvice.explain(e, "Checkout")) }
                _checkoutResult.emit(CheckoutResult.Error(com.minimart.pos.util.ErrorAdvice.reason(e)))
            }
        }
    }

    private fun buildReceiptNumber(counter: Int): String {
        val date = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        return "RCP-$date-${counter.toString().padStart(4, '0')}"
    }

    /** Split payment: credit portion + cash portion */
    fun checkoutSplit(creditAmount: Double, cashAmount: Double, customerId: Long, mpesaRef: String? = null) {
        viewModelScope.launch {
            // Bug fix: same double-checkout race as checkout() above — checkoutSplit()
            // had no guard at all (not even the isEmpty check checkout() has).
            if (_uiState.value.isLoading) { tellScanIsBusy(); return@launch }
            if (_uiState.value.isEmpty) return@launch
            _uiState.update { it.copy(isLoading = true) }
            markCheckoutRunning()
            try {
                val state = _uiState.value
                // Never take more customer credit than the sale is worth (UI also caps this).
                val creditAmount = creditAmount.coerceIn(0.0, state.total)
                val userId = settingsRepo.loggedInUserId.first()
                // Bug fix: was using (System.currentTimeMillis() % 9999) which is NOT unique —
                // two split-payment sales whose timestamps land on the same value mod 9999
                // (recurs roughly every ~10 seconds) would silently get the same receipt
                // number on the same day. Use the real persisted, atomically-incremented
                // counter — the same one the regular checkout() path uses — instead.
                val counter = settingsRepo.incrementReceiptCounter()
                val receiptNum = buildReceiptNumber(counter)
                val sale = Sale(
                    receiptNumber = receiptNum,
                    subtotal = state.subtotal, taxAmount = state.totalTax,
                    discountAmount = state.totalDiscount, totalAmount = state.total,
                    amountPaid = creditAmount + cashAmount,
                    changeGiven = ((creditAmount + cashAmount) - state.total).coerceAtLeast(0.0),
                    // (cashPortion below = cash tendered minus the change handed back)
                    // Bug fix: only the cash portion of a split payment is physical money
                    // in the till. Previously this was never recorded anywhere, so
                    // ShiftRepository's end-of-shift cash count silently dropped it
                    // entirely (its `when` had no MIXED branch) — cashiers using split
                    // payment would show a false "shortage" at shift close.
                    cashPortion = (cashAmount - ((creditAmount + cashAmount) - state.total).coerceAtLeast(0.0)).coerceAtLeast(0.0),
                    paymentMethod = PaymentMethod.MIXED, mpesaRef = mpesaRef, cashierId = userId ?: 1L
                )
                val saleItems = state.items.map { ci ->
                    SaleItem(saleId = 0L, productId = ci.product.id, productName = ci.product.name,
                        productBarcode = ci.product.barcode, unitPrice = ci.product.price,
                        quantity = ci.quantity, discountAmount = ci.lineDiscount,
                        taxAmount = ci.lineTax, lineTotal = ci.lineTotal,
                        weightKg = ci.weightKg  // 0.0 for non-weighed items
                    )
                }
                val saleId = completeSale(sale, saleItems,
                    customerId = customerId, creditAmount = creditAmount)
                if (cashAmount > 0) {
                    try { val ao = settingsRepo.cashDrawerOnSale.first(); if (ao) cashDrawer.openDrawer() }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { com.minimart.pos.util.ErrorAdvice.explainDevice(e, "Opening the cash drawer", "cash drawer") }
                }
                customerDisplay.showThanks(sale.totalAmount, sale.changeGiven)
                dropDraft()
                _uiState.update { CartUiState() }
                runCatching {
                    auditLogger.log(com.minimart.pos.util.AuditEvent.SALE_COMPLETED,
                        detail = "Receipt #${sale.receiptNumber} • KES ${String.format(java.util.Locale.US, "%.2f", sale.totalAmount)} • SPLIT (credit=${String.format(java.util.Locale.US, "%.2f", creditAmount)} cash=${String.format(java.util.Locale.US, "%.2f", cashAmount)})")
                    if (creditAmount > 0)
                        auditLogger.log(com.minimart.pos.util.AuditEvent.CREDIT_USED,
                            detail = "KES ${String.format(java.util.Locale.US, "%.2f", creditAmount)} from customer #$customerId • Sale #$saleId")
                }
                _checkoutResult.emit(CheckoutResult.Success(saleId, sale.changeGiven))
            } catch (e: Exception) {
                // Bug fix: this catch block updated uiState.error but never emitted a
                // CheckoutResult.Error to the shared flow, unlike the regular checkout()
                // path's catch block. A failed split-payment checkout (e.g. a DB error,
                // an invalid customer ID) would silently reset isLoading with zero
                // feedback to the cashier — the screen just sat there looking like
                // nothing happened.
                _uiState.update { it.copy(isLoading = false, error = com.minimart.pos.util.ErrorAdvice.reason(e)) }
                _checkoutResult.emit(CheckoutResult.Error(com.minimart.pos.util.ErrorAdvice.reason(e)))
            }
        }
    }
}

package com.minimart.pos.ui.screen

import com.minimart.pos.util.Lang
import com.minimart.pos.ui.components.Text
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.minimart.pos.data.entity.CartItem
import com.minimart.pos.data.entity.Product
import com.minimart.pos.scanner.BarcodeScannerView
import com.minimart.pos.scanner.ScannerOverlay
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.util.vibrateShort
import com.minimart.pos.ui.viewmodel.CartViewModel
import com.minimart.pos.ui.viewmodel.ProductSearchViewModel
import com.minimart.pos.util.PluDecoder

private val PanelBg: Color get() = androidx.compose.ui.graphics.lerp(DT.Surface, DT.Bg, 0.25f)
private val PanelBg2: Color get() = androidx.compose.ui.graphics.lerp(DT.Surface, DT.Bg, 0.5f)
private val TopGrad1: Color get() = DT.Teal
private val TopGrad2: Color get() = DT.HeaderMid
private val TopGrad3: Color get() = DT.HeaderEnd

@OptIn(ExperimentalPermissionsApi::class, ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ScannerCartScreen(
    onNavigateToCheckout: () -> Unit,
    onBack: () -> Unit,
    canAddProducts: Boolean = false,
    vm: CartViewModel = hiltViewModel(),
    searchVm: ProductSearchViewModel = hiltViewModel()
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var showClearConfirm by remember { mutableStateOf(false) }
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = DT.Surface,
            title = { Text(tr(com.minimart.pos.R.string.clear_cart_q), color = DT.Ink, fontWeight = FontWeight.Bold) },
            text = { Text(tr(com.minimart.pos.R.string.all_items_removed, state.items.size), color = DT.SubText) },
            confirmButton = {
                Button(onClick = { showClearConfirm = false; vm.clearCart() },
                    colors = ButtonDefaults.buttonColors(containerColor = DT.Red, contentColor = Color.White)) { Text(tr(com.minimart.pos.R.string.clear)) }
            },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text(tr(com.minimart.pos.R.string.keep_items), color = DT.SubText) } }
        )
    }
    val currency by vm.currency.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val cameraPermission = rememberPermissionState(android.Manifest.permission.CAMERA)
    var showScanner by remember { mutableStateOf(false) }
    var continuousScan by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    LaunchedEffect(showScanner) { if (!showScanner) torchOn = false }
    var searchText by remember { mutableStateOf("") }
    var scanCount by remember { mutableIntStateOf(0) }
    var showScanFlash by remember { mutableStateOf(false) }
    val flashAlpha by animateFloatAsState(if (showScanFlash) 0.35f else 0f, animationSpec = tween(150), label = "flash")
    LaunchedEffect(scanCount) {
        if (showScanFlash) { kotlinx.coroutines.delay(150); showScanFlash = false }
    }

    val scanScope = rememberCoroutineScope()
    val searchResults: List<Product> by searchVm.results.collectAsStateWithLifecycle()
    val frequentItems: List<Product> by searchVm.frequent.collectAsStateWithLifecycle()
    val uomVm: com.minimart.pos.ui.viewmodel.UomViewModel = hiltViewModel()
    val packsByProduct by uomVm.packs.collectAsStateWithLifecycle()

    // Dialogs: tap a quantity to type it; weighed products need a weight (no scale ticket).
    var qtyEditItem by remember { mutableStateOf<CartItem?>(null) }
    var weightEdit by remember { mutableStateOf<Pair<Product, Double>?>(null) }
    val weightRequest: Pair<Product, Double>? = weightEdit ?: state.pendingWeighProduct?.let { p ->
        p to (state.items.firstOrNull { it.product.id == p.id }?.weightKg ?: 0.0)
    }

    // Scan / add feedback: errors (unknown barcode, out of stock, max stock) used to be dropped
    // silently, so a failed scan looked like nothing had happened.
    val bannerText: String? = state.error ?: state.lastScannedProduct?.let { "Added ${it.name}" }
    val bannerIsError = state.error != null
    // Undo for a removed line: shown for a few seconds, then it is gone for good.
    var shownRemoved by remember { mutableStateOf("") }
    LaunchedEffect(state.removedItem) {
        val gone = state.removedItem ?: return@LaunchedEffect
        shownRemoved = gone.product.name
        kotlinx.coroutines.delay(5000)
        vm.dismissUndo()
    }
    var shownBanner by remember { mutableStateOf("") }
    var shownIsError by remember { mutableStateOf(false) }
    LaunchedEffect(bannerText) { if (bannerText != null) { shownBanner = bannerText; shownIsError = bannerIsError } }
    LaunchedEffect(state.error, state.lastScannedProduct) {
        when {
            state.error != null -> { kotlinx.coroutines.delay(3500); vm.clearError() }
            state.lastScannedProduct != null -> { kotlinx.coroutines.delay(1500); vm.clearError() }
        }
    }

    // Enter / search key: exact barcode -> look it up, otherwise take the top match.
    val submitSearch: () -> Unit = submit@{
        val q = searchText.trim()
        if (q.isEmpty()) return@submit
        val first = searchResults.firstOrNull()
        val looksLikeBarcode = q.length >= 6 && q.all { it.isDigit() }
        if (!looksLikeBarcode && first != null) { context.vibrateShort(); vm.addToCart(first) } else vm.processBarcode(q)
        searchText = ""; searchVm.clear()
    }

    Box(modifier = Modifier.fillMaxSize().background(DT.Bg)) {
        Column(modifier = Modifier.fillMaxSize()) {

            // ── Teal top bar ──────────────────────────────────────────────────
            Box(
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                    .background(Brush.verticalGradient(listOf(TopGrad1, TopGrad2, TopGrad3)))
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 22.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(48.dp).clip(CircleShape)
                            .background(Color.White.copy(0.18f))
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                                onClick = onBack),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back",
                                tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(tr(com.minimart.pos.R.string.new_sale), color = Color.White,
                                fontWeight = FontWeight.Bold, fontSize = 20.sp)
                            AnimatedContent(
                                targetState = if (state.itemCount > 0)
                                    "${state.itemCount} item${if (state.itemCount != 1) "s" else ""}  •  $currency ${String.format(java.util.Locale.US, "%,.2f", state.total)}"
                                else Lang.t("Scan or search items", "امسح أو ابحث عن الأصناف"),
                                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
                                label = "sub"
                            ) { subtitle ->
                                Text(subtitle, color = Color.White.copy(0.78f), fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Box(modifier = Modifier.size(42.dp).clip(CircleShape)
                            .background(
                                if (state.items.isNotEmpty()) Color.White.copy(0.18f)
                                else Color.Transparent
                            )
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, 
                                enabled = state.items.isNotEmpty(),
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() }
                            ) { showClearConfirm = true },
                            contentAlignment = Alignment.Center) {
                            if (state.items.isNotEmpty())
                                Icon(Icons.Default.Delete, null,
                                    tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            AnimatedVisibility(visible = bannerText != null,
                enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                FeedbackBanner(shownBanner, shownIsError,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp))
            }

            AnimatedVisibility(visible = state.removedItem != null,
                enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                UndoBar("Removed $shownRemoved", onUndo = { vm.undoRemove() },
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp))
            }

            // ── Hold / resume parked sales ────────────────────────────────────
            val held by vm.heldCarts.collectAsStateWithLifecycle()
            var showHeld by remember { mutableStateOf(false) }
            LaunchedEffect(held.isEmpty()) { if (held.isEmpty()) showHeld = false }
            if (showHeld) {
                AlertDialog(
                    onDismissRequest = { showHeld = false },
                    containerColor = DT.Surface,
                    title = { Text(tr(com.minimart.pos.R.string.held_sales), color = DT.Ink, fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (state.items.isNotEmpty())
                                Text(tr(com.minimart.pos.R.string.hold_first), color = DT.Amber, fontSize = 12.sp)
                            held.reversed().forEach { h ->
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DT.Surface2)
                                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(h.createdAt)) +
                                            "  •  ${h.itemCount} item${if (h.itemCount != 1) "s" else ""}",
                                            color = DT.OnSurface, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Text("$currency ${String.format(java.util.Locale.US, "%,.2f", h.total)}", color = DT.SubText, fontSize = 12.sp)
                                    }
                                    IconButton(onClick = { vm.discardHeld(h.id) }) {
                                        Icon(Icons.Default.Delete, Lang.t("Discard held sale", "تجاهل عملية البيع المعلّقة"), tint = DT.SubText)
                                    }
                                    Button(
                                        enabled = state.items.isEmpty(),
                                        onClick = { vm.resumeHeld(h.id); showHeld = false },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = DT.Teal, contentColor = Color.White)
                                    ) { Text(tr(com.minimart.pos.R.string.resume)) }
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showHeld = false }) { Text(tr(com.minimart.pos.R.string.close), color = DT.SubText) } }
                )
            }

            // Two-pane layout on a tablet or a phone held sideways: items and search on the left, the sale on the right.
            val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 720
            val searchPane: @Composable ColumnScope.() -> Unit = {
            // ── Search bar ────────────────────────────────────────────────────
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it; searchVm.setQuery(it) },
                placeholder = { Text(tr(com.minimart.pos.R.string.barcode_or_name), color = DT.SubText) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = DT.SubText.copy(0.6f), modifier = Modifier.size(20.dp)) },
                trailingIcon = {
                    if (searchText.isNotEmpty())
                        IconButton(onClick = { submitSearch() }) {
                            Icon(Icons.AutoMirrored.Filled.Send, Lang.t("Search", "بحث"), tint = DT.Teal, modifier = Modifier.size(20.dp))
                        }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Teal.copy(0.4f),
                    focusedTextColor = DT.OnSurface, unfocusedTextColor = DT.OnSurface,
                    cursorColor = DT.Teal,
                    focusedContainerColor = DT.Surface, unfocusedContainerColor = DT.Surface
                ),
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 6.dp)
            )

            // ── Usual items: one tap adds the shop's best sellers, so common sales need no scanning or typing ──
            if (searchText.isBlank() && frequentItems.isNotEmpty()) {
                val label: @Composable () -> Unit = { Text(Lang.t("Usual", "المعتادة"), color = DT.SubText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                if (wide) {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                    frequentItems.forEach { p ->
                            Box(
                                Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(DT.Surface2)
                                    .border(1.dp, DT.Border, RoundedCornerShape(24.dp))
                                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = Lang.t("Add ${p.name}", "أضف ${p.name}")) { context.vibrateShort(); vm.addToCart(p) }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) { Text(p.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                        }
                    }
                } else Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    label()
                    frequentItems.forEach { p ->
                        Box(
                            Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(DT.Surface2)
                                .border(1.dp, DT.Border, RoundedCornerShape(24.dp))
                                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = Lang.t("Add ${p.name}", "أضف ${p.name}")) { context.vibrateShort(); vm.addToCart(p) }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) { Text(p.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                    }
                }
            }

            // ── Search results dropdown ───────────────────────────────────────
            AnimatedVisibility(visible = searchResults.isNotEmpty() && searchText.isNotBlank()) {
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)
                    .clip(RoundedCornerShape(16.dp)).background(DT.Surface2)
                    .border(1.dp, DT.Border, RoundedCornerShape(16.dp))) {
                    Column {
                        searchResults.take(5).forEachIndexed { i, product ->
                            // Weighed products can still be sold at 0 stock (the weight is what counts).
                            val soldOut = !product.isWeighed && product.stock <= 0
                            Row(modifier = Modifier.fillMaxWidth()
                                
                                .clickable(role = androidx.compose.ui.semantics.Role.Button, enabled = !soldOut) { context.vibrateShort(); vm.addToCart(product); searchText = ""; searchVm.clear() }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp))
                                    .background(DT.TealDim), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Inventory2, null, tint = DT.Teal, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(product.name, color = if (soldOut) DT.SubText else DT.OnSurface, fontWeight = FontWeight.SemiBold,
                                        style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val priceText = if (product.isWeighed) "$currency ${formatPrice(product.pricePerKg)}/kg"
                                                    else "$currency ${formatPrice(product.price)}"
                                    if (soldOut) Text("$priceText  •  Out of stock", color = DT.Red,
                                        style = MaterialTheme.typography.labelSmall)
                                    else Text("$priceText  •  ${product.stockLabel} in stock", color = DT.SubText,
                                        style = MaterialTheme.typography.labelSmall)
                                }
                                if (!soldOut) Icon(Icons.Default.Add, null, tint = DT.Teal, modifier = Modifier.size(20.dp))
                            }
                            // Sell a whole pack in one tap (1 carton = 24 pcs adds 24 pcs); only packs that stock can cover are offered.
                            val packs = if (product.isWeighed) emptyList()
                                        else packsByProduct[product.id].orEmpty().filter { it.sellable && it.factor <= product.stock }
                            if (packs.isNotEmpty()) {
                                androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(start = 62.dp, end = 14.dp, bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(packs, key = { it.unitCode }) { pk ->
                                        val shown = com.minimart.pos.util.UnitMath.packPrice(product.price, pk.factor, pk.price)
                                        val label = "+ ${pk.unitCode} (${pk.factor})  " + String.format(java.util.Locale.US, "%,.0f", shown) +
                                            (if (com.minimart.pos.util.UnitMath.deal(product.price, pk.factor, pk.price) != null) " ✓" else "")
                                        Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(20.dp)).background(DT.TealDim)
                                            .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                                                context.vibrateShort(); vm.addUnits(product, pk.factor); searchText = ""; searchVm.clear()
                                            }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                                            Text(label, color = DT.TealLight, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                            if (i < minOf(searchResults.size, 5) - 1)
                                HorizontalDivider(color = DT.Border, thickness = 0.5.dp)
                        }
                    }
                }
            }

            // ── Camera scanner ────────────────────────────────────────────────
            AnimatedVisibility(
                visible = showScanner && cameraPermission.status.isGranted,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)
                    .height(200.dp).clip(RoundedCornerShape(20.dp))) {
                    BarcodeScannerView(modifier = Modifier.fillMaxSize(),
                        torchOn = torchOn, onTorchAvailable = { hasTorch = it },
                        onBarcodeDetected = {
                            context.vibrateShort(); vm.processBarcode(it)
                            searchText = ""; searchVm.clear()
                            scanCount++
                            showScanFlash = true
                            if (!continuousScan) showScanner = false
                        })
                    ScannerOverlay(modifier = Modifier.fillMaxSize())
                    // Green flash overlay on scan
                    if (flashAlpha > 0f)
                        Box(Modifier.fillMaxSize().background(DT.Green.copy(flashAlpha)))
                    // Scan count badge
                    if (scanCount > 0)
                        Box(modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(DT.Teal.copy(0.85f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)) {
                            Text("$scanCount scanned", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    // Close button
                    Row(Modifier.align(Alignment.TopEnd).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Flash: only offered when the camera has a torch.
                        if (hasTorch) {
                            IconButton(onClick = { torchOn = !torchOn }) {
                                Box(Modifier.size(32.dp).clip(CircleShape)
                                    .background(if (torchOn) Color(0xFFFFC107) else Color.Black.copy(0.6f)),
                                    contentAlignment = Alignment.Center) {
                                    Icon(if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                        if (torchOn) Lang.t("Turn flash off", "إيقاف الفلاش") else Lang.t("Turn flash on", "تشغيل الفلاش"),
                                        tint = if (torchOn) Color.Black else Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        IconButton(onClick = { showScanner = false }) {
                            Box(Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(0.6f)),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Close, Lang.t("Close scanner", "إغلاق الماسح"), tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
            }

            val cartPane: @Composable ColumnScope.() -> Unit = {
            // ── Cart label + hold / held ──────────────────────────────────────
            if (state.items.isNotEmpty() || held.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth()
                    .padding(start = 18.dp, end = 14.dp, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (state.items.isNotEmpty()) "Cart" else "", color = DT.Ink,
                        fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    if (held.isNotEmpty()) {
                        CartChip(Lang.t("Held (${held.size})", "معلّقة (${held.size})"), Icons.Default.PlayCircle, DT.Amber) { showHeld = true }
                    }
                    if (state.items.isNotEmpty()) {
                        CartChip(Lang.t("Hold", "تعليق"), Icons.Default.PauseCircle, DT.Teal) { vm.holdCurrentSale() }
                        Box(modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .background(DT.Surface2).border(1.dp, DT.Border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text("${state.itemCount} item${if (state.itemCount != 1) "s" else ""}",
                                color = DT.Teal, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // ── Cart items ────────────────────────────────────────────────────
            if (state.items.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.items, key = { it.product.id }) { item ->
                        CartItemCard(item, currency,
                            onQtyChange = { vm.updateQuantity(item.product.id, it) },
                            onEditQty   = { qtyEditItem = item },
                            onEditWeight = { weightEdit = item.product to item.weightKg },
                            onRemove    = { vm.removeFromCart(item.product.id) })
                    }
                }
            } else {
                // Empty state
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.ShoppingCart, null,
                            modifier = Modifier.size(64.dp), tint = DT.SubText.copy(0.25f))
                        Text(tr(com.minimart.pos.R.string.cart_empty), color = DT.SubText,
                            fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(tr(com.minimart.pos.R.string.scan_or_search),
                            color = DT.SubText.copy(0.9f), fontSize = 13.sp, textAlign = TextAlign.Center)
                        Text(tr(com.minimart.pos.R.string.tap_qty_help),
                            color = DT.SubText.copy(0.8f), fontSize = 12.sp, textAlign = TextAlign.Center)
                    }
                }
            }

            // ── Bottom panel: total + checkout + scan FABs ────────────────────
            Box(modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(Brush.verticalGradient(listOf(PanelBg, PanelBg2)))
                .navigationBarsPadding()
                .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Total + checkout
                    Row(modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            val units = state.items.sumOf { if (it.product.isWeighed && it.weightKg > 0) 1 else it.quantity }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(tr(com.minimart.pos.R.string.total_caps), color = DT.SubText, fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                                if (units > 0) Text("  •  " + Lang.t(if (units == 1) "1 item" else "$units items", if (units == 1) "صنف واحد" else "$units أصناف"),
                                    color = DT.SubText, fontSize = 11.sp)
                            }
                            Text("$currency ${String.format(java.util.Locale.US, "%,.2f", state.total)}",
                                color = DT.Ink, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp)
                        }
                        // Checkout pill button
                        Button(
                            onClick = onNavigateToCheckout,
                            modifier = Modifier.height(52.dp),
                            enabled = state.items.isNotEmpty(),
                            shape = RoundedCornerShape(50.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = DT.Teal),
                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp)
                        ) {
                            Icon(Icons.Default.ShoppingCart, null, tint = DT.Ink, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(tr(com.minimart.pos.R.string.checkout), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = DT.Ink)
                        }
                    }
                    // ∞ + Scan row
                    Row(modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // Keep-scanning switch: labelled, because an infinity sign alone does not say what it does.
                        Box(modifier = Modifier.width(76.dp).height(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (continuousScan) DT.Teal else DT.Surface2)
                            .border(1.dp, if (continuousScan) DT.Teal else DT.Border, RoundedCornerShape(16.dp))
                            .semantics(mergeDescendants = true) {
                                contentDescription = Lang.t("Keep scanning after each item", "متابعة المسح بعد كل صنف")
                                stateDescription = if (continuousScan) "On" else "Off"
                            }
                            .clickable(role = androidx.compose.ui.semantics.Role.Switch, indication = null,
                                interactionSource = remember { MutableInteractionSource() }) { continuousScan = !continuousScan },
                            contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.AllInclusive, null,
                                    tint = if (continuousScan) Color.White else DT.SubText,
                                    modifier = Modifier.size(22.dp))
                                Text(tr(com.minimart.pos.R.string.multi_scan), fontSize = 11.sp, maxLines = 1, softWrap = false,
                                    color = if (continuousScan) Color.White else DT.SubText)
                            }
                        }
                        // Scan pill
                        Box(modifier = Modifier.weight(1f).height(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (showScanner) DT.Red else DT.Teal)
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null,
                                interactionSource = remember { MutableInteractionSource() }) {
                                if (!cameraPermission.status.isGranted) cameraPermission.launchPermissionRequest()
                                else showScanner = !showScanner
                            },
                            contentAlignment = Alignment.Center) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(
                                    if (showScanner) Icons.Default.Close else Icons.Default.QrCode, null,
                                    tint = DT.Ink, modifier = Modifier.size(22.dp))
                                Text(
                                    if (showScanner) Lang.t("Close Scanner", "إغلاق الماسح") else Lang.t("Scan Barcode", "مسح الباركود"),
                                    color = DT.Ink, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }
            }
            if (wide) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState())) { searchPane() }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(DT.Border))
                    Column(Modifier.weight(0.9f).fillMaxHeight()) { cartPane() }
                }
            } else {
                searchPane()
                cartPane()
            }
        }
    }

    // Unknown barcode: offer to add the product (managers/owners only), then add it to the cart.
    val unknown = state.unknownBarcode
    var addingUnknown by remember { mutableStateOf(false) }
    if (unknown != null && canAddProducts) {
        LaunchedEffect(unknown) { showScanner = false }
        if (!addingUnknown) {
            AlertDialog(
                onDismissRequest = { vm.clearUnknownBarcode() },
                containerColor = DT.Surface,
                title = { Text(tr(com.minimart.pos.R.string.product_not_found), color = DT.Ink, fontWeight = FontWeight.Bold) },
                text = { Text(tr(com.minimart.pos.R.string.unknown_barcode, unknown), color = DT.SubText) },
                confirmButton = {
                    Button(onClick = { addingUnknown = true }, shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DT.Teal, contentColor = Color.White)) {
                        Text(tr(com.minimart.pos.R.string.add_product), fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = { TextButton(onClick = { vm.clearUnknownBarcode() }) { Text(tr(com.minimart.pos.R.string.not_now), color = DT.SubText) } }
            )
        } else {
            AddEditProductDialog(
                product = null, currency = currency, initialBarcode = unknown,
                onDismiss = { addingUnknown = false; vm.clearUnknownBarcode() },
                onSave = { addingUnknown = false; vm.createAndAdd(it) }
            )
        }
    }

    qtyEditItem?.let { item ->
        QuantityDialog(
            name = item.product.name, current = item.quantity, inStock = item.product.stock,
            onDismiss = { qtyEditItem = null },
            onSet = { vm.updateQuantity(item.product.id, it); qtyEditItem = null }
        )
    }
    weightRequest?.let { (product, existingKg) ->
        WeightDialog(
            product = product, initialKg = existingKg, currency = currency,
            onDismiss = { weightEdit = null; vm.clearWeightRequest() },
            onConfirm = { kg ->
                vm.addWeighedItem(product, kg, PluDecoder.calculatePrice(product.pricePerKg, kg))
                weightEdit = null
            }
        )
    }
}

// ─── Cart Item Card ────────────────────────────────────────────────────────────

@Composable
private fun CartItemCard(
    item: CartItem, currency: String,
    onQtyChange: (Int) -> Unit, onEditQty: () -> Unit, onEditWeight: () -> Unit, onRemove: () -> Unit
) {
    val byWeight = item.product.isWeighed && item.weightKg > 0
    Box(modifier = Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(16.dp))
        .background(DT.Surface)
        .border(1.dp, DT.Border, RoundedCornerShape(16.dp))
        .padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Product badge: first letter reads faster than a generic box icon
            Box(modifier = Modifier.size(50.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Brush.linearGradient(listOf(DT.Teal.copy(0.3f), DT.TealDim))),
                contentAlignment = Alignment.Center) {
                Text(item.product.name.firstOrNull()?.uppercase() ?: "?",
                    color = DT.TealLight, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Name + line total
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.product.name, color = DT.Ink, fontWeight = FontWeight.Bold,
                        fontSize = 15.sp, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(8.dp))
                    Text("$currency ${String.format(java.util.Locale.US, "%,.2f", item.lineTotal)}",
                        color = DT.Ink, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                }
                // Unit price line
                Text(if (byWeight)
                    "${String.format(java.util.Locale.US, "%.3f", item.weightKg)} kg @ $currency ${formatPrice(item.product.pricePerKg)}/kg"
                else "$currency ${formatPrice(item.product.price)} each",
                    color = DT.SubText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Controls
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (item.product.isWeighed) {
                        // Weighed items have no unit count; tapping lets the cashier type a new weight.
                        Row(modifier = Modifier.clip(RoundedCornerShape(50.dp))
                            .background(DT.Teal.copy(0.15f))
                            .border(1.dp, DT.Teal.copy(0.35f), RoundedCornerShape(50.dp))
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onEditWeight)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Edit, null, tint = DT.Teal, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr(com.minimart.pos.R.string.edit_weight), color = DT.Teal, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Box(modifier = Modifier.clip(RoundedCornerShape(50.dp))
                            .background(DT.tone(Color(0xFF0A1410), DT.Teal, .08f))
                            .border(1.dp, DT.Border, RoundedCornerShape(50.dp))) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { onQtyChange(item.quantity - 1) },
                                    modifier = Modifier.size(38.dp)) {
                                    Icon(Icons.Default.Remove, Lang.t("Decrease", "إنقاص"), tint = DT.Ink, modifier = Modifier.size(15.dp))
                                }
                                // Tap the number to type a quantity (24 cans = one tap instead of 24)
                                Text(item.quantity.toString(), color = DT.Ink,
                                    fontWeight = FontWeight.ExtraBold, fontSize = 16.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.widthIn(min = 32.dp)
                                        .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null,
                                            interactionSource = remember { MutableInteractionSource() },
                                            onClick = onEditQty)
                                        .padding(vertical = 8.dp))
                                IconButton(onClick = { onQtyChange(item.quantity + 1) },
                                    modifier = Modifier.size(38.dp)) {
                                    Icon(Icons.Default.Add, Lang.t("Increase", "زيادة"), tint = DT.Ink, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    // Quiet remove button — a solid red disc on every row was the loudest thing on screen
                    Box(modifier = Modifier.size(48.dp).clip(CircleShape)
                        .background(DT.Red.copy(0.14f))
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                            onClick = onRemove),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Delete, Lang.t("Remove item", "إزالة الصنف"), tint = DT.Red, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

// ─── Dialogs ───────────────────────────────────────────────────────────────────

@Composable
private fun QuantityDialog(name: String, current: Int, inStock: Int, onDismiss: () -> Unit, onSet: (Int) -> Unit) {
    var field by remember { mutableStateOf(TextFieldValue(current.toString(), TextRange(0, current.toString().length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val value = field.text.toIntOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DT.Surface,
        title = { Text(name, color = DT.Ink, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = field,
                    onValueChange = { field = it.copy(text = it.text.filter(Char::isDigit).take(5)) },
                    label = { Text(tr(com.minimart.pos.R.string.quantity), color = DT.SubText) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (value != null && value > 0) onSet(value) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                        focusedTextColor = DT.Ink, unfocusedTextColor = DT.Ink,
                        cursorColor = DT.Teal, focusedContainerColor = DT.Bg, unfocusedContainerColor = DT.Bg))
                val over = value != null && value > inStock
                Text(if (over) "Only $inStock in stock — it will be set to $inStock" else "$inStock in stock",
                    color = if (over) DT.Amber else DT.SubText, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(onClick = { value?.let(onSet) }, enabled = value != null && value > 0,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = DT.Green, contentColor = Color.White,
                    disabledContainerColor = DT.Green.copy(0.45f), disabledContentColor = Color.White.copy(0.7f))) {
                Text(tr(com.minimart.pos.R.string.set), fontWeight = FontWeight.ExtraBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(com.minimart.pos.R.string.cancel), color = DT.SubText) } }
    )
}

@Composable
private fun WeightDialog(product: Product, initialKg: Double, currency: String,
    onDismiss: () -> Unit, onConfirm: (Double) -> Unit) {
    var text by remember {
        mutableStateOf(if (initialKg > 0) String.format(java.util.Locale.US, "%.3f", initialKg).trimEnd('0').trimEnd('.') else "")
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val kg = text.toDoubleOrNull()?.takeIf { it > 0.0 }
    val price = kg?.let { PluDecoder.calculatePrice(product.pricePerKg, it) } ?: 0.0
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DT.Surface,
        title = { Text(product.name, color = DT.Ink, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$currency ${formatPrice(product.pricePerKg)} per kg", color = DT.SubText, fontSize = 13.sp)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = sanitizeDecimalInput(it, maxDecimals = 3, maxWhole = 4) },
                    label = { Text(tr(com.minimart.pos.R.string.weight_kg), color = DT.SubText) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { kg?.let(onConfirm) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                        focusedTextColor = DT.Ink, unfocusedTextColor = DT.Ink,
                        cursorColor = DT.Teal, focusedContainerColor = DT.Bg, unfocusedContainerColor = DT.Bg))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(tr(com.minimart.pos.R.string.price), color = DT.SubText, fontSize = 13.sp)
                    Text("$currency ${String.format(java.util.Locale.US, "%,.2f", price)}", color = DT.Teal, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                }
                // Informational only — selling is never blocked on weighed stock.
                if (kg != null && kg > product.stockKg)
                    Text(tr(com.minimart.pos.R.string.only_on_record, product.stockLabel), color = DT.Amber, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(onClick = { kg?.let(onConfirm) }, enabled = kg != null,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = DT.Green, contentColor = Color.White,
                    disabledContainerColor = DT.Green.copy(0.45f), disabledContentColor = Color.White.copy(0.7f))) {
                Text(tr(com.minimart.pos.R.string.add_to_cart), fontWeight = FontWeight.ExtraBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(com.minimart.pos.R.string.cancel), color = DT.SubText) } }
    )
}

/** Small outlined action chip used in the cart header row. */
@Composable
private fun CartChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier.clip(RoundedCornerShape(12.dp))
            .border(1.dp, tint.copy(0.55f), RoundedCornerShape(12.dp))
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

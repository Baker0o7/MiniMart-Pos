package com.minimart.pos.ui.screen

import com.minimart.pos.util.Lang
import com.minimart.pos.ui.components.Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.minimart.pos.data.entity.Customer
import com.minimart.pos.data.entity.PaymentMethod
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.CartViewModel
import com.minimart.pos.ui.viewmodel.CheckoutResult
import com.minimart.pos.ui.viewmodel.CustomerViewModel
import com.minimart.pos.ui.viewmodel.DarajaViewModel
import com.minimart.pos.ui.viewmodel.StkPushPhase
import com.minimart.pos.util.vibrateShort

@Composable
fun CheckoutScreen(
    onSaleComplete: (Long) -> Unit,
    onBack: () -> Unit,
    vm: CartViewModel,
    // Bug fix: defaulted to true (allow), which is a fail-open footgun — any future call
    // site that forgets to explicitly wire this would silently grant discount access to
    // every role, including Cashier. The current call site in NavGraph already passes
    // RoleManager.canApplyDiscounts(...) explicitly, so flipping this to fail-closed is
    // zero-risk today and only protects against future call sites.
    canApplyDiscounts: Boolean = false,
    /** A cashier may ask an owner or manager to approve a discount by typing their PIN. */
    discountNeedsApproval: Boolean = false,
    customerVm: CustomerViewModel = hiltViewModel(),
    darajaVm: DarajaViewModel = hiltViewModel(),
    mpesaCheckVm: com.minimart.pos.ui.viewmodel.MpesaCheckoutViewModel = hiltViewModel()
) {
    val state       by vm.uiState.collectAsStateWithLifecycle()
    val currency    by vm.currency.collectAsStateWithLifecycle()
    val custState   by customerVm.uiState.collectAsStateWithLifecycle()
    val stkState    by darajaVm.uiState.collectAsStateWithLifecycle()

    var selectedMethod          by remember { mutableStateOf(PaymentMethod.CASH) }
    var cashInput               by remember { mutableStateOf("") }
    var mpesaRef                by remember { mutableStateOf("") }
    var globalDiscount          by remember { mutableStateOf(if (state.discount > 0) plainNumber(state.discount) else "") }
    var showDiscountDialog      by remember { mutableStateOf(false) }
    var askDiscountApproval     by remember { mutableStateOf(false) }
    var discountApproved        by remember { mutableStateOf(false) }
    var selectedCustomer        by remember { mutableStateOf<Customer?>(null) }
    var showCustomerSearch      by remember { mutableStateOf(false) }
    var customerQuery           by remember { mutableStateOf("") }
    var showConfirmCredit       by remember { mutableStateOf(false) }
    // Split payment: use partial credit + cash for remainder
    var splitCreditInput        by remember { mutableStateOf("") }
    var useSplitPayment         by remember { mutableStateOf(false) }

    val cashAmount      = cashInput.toDoubleOrNull() ?: 0.0
    val change          = (cashAmount - state.total).coerceAtLeast(0.0)
    val creditBalance   = selectedCustomer?.creditBalance ?: 0.0
    // Bug fix: coerceIn(0.0, creditBalance) crashes with IllegalArgumentException when
    // creditBalance is negative — which is now possible since "buy on account" allows
    // customers to carry a negative balance. Clamp the upper bound to 0.0 first so the
    // range is never inverted; a customer who already owes money simply can't use more credit.
    val splitCredit     = splitCreditInput.toDoubleOrNull()
        ?.coerceIn(0.0, minOf(creditBalance.coerceAtLeast(0.0), state.total)) ?: 0.0
    val splitCashNeeded = (state.total - splitCredit).coerceAtLeast(0.0)

    // While an STK push is out, completing the sale would let the customer's prompt still go
    // through afterwards (double charge) — wait for it to resolve or be cancelled.
    val stkInFlight = selectedMethod == PaymentMethod.MPESA &&
        (stkState.phase == StkPushPhase.SENDING || stkState.phase == StkPushPhase.AWAITING_CUSTOMER)

    // The split-payment controls only exist under Credit. Switching to Cash/M-Pesa (or clearing the
    // customer) used to leave split mode silently active: the button then demanded a credit amount
    // that could not be entered, or paid via the hidden split path.
    LaunchedEffect(selectedMethod, selectedCustomer) {
        if (useSplitPayment && (selectedMethod != PaymentMethod.CREDIT || selectedCustomer == null)) {
            useSplitPayment = false; splitCreditInput = ""
        }
    }

    val mpesaAssessment by mpesaCheckVm.assessment.collectAsStateWithLifecycle()
    val mpesaStrict by mpesaCheckVm.strict.collectAsStateWithLifecycle()
    val safaricomOnly by mpesaCheckVm.safaricomOnly.collectAsStateWithLifecycle()
    LaunchedEffect(mpesaRef, state.total) { mpesaCheckVm.check(mpesaRef, state.total) }
    val stkConfirmed = stkState.phase == StkPushPhase.SUCCESS && mpesaRef.isNotBlank() && mpesaRef == stkState.mpesaReceiptNumber

    val canComplete = com.minimart.pos.util.CheckoutRules.canComplete(
        total = state.total,
        kind = when (selectedMethod) {
            PaymentMethod.CASH -> com.minimart.pos.util.CheckoutRules.Kind.CASH
            PaymentMethod.MPESA -> com.minimart.pos.util.CheckoutRules.Kind.MPESA
            PaymentMethod.CREDIT -> com.minimart.pos.util.CheckoutRules.Kind.CREDIT
            else -> com.minimart.pos.util.CheckoutRules.Kind.OTHER
        },
        cashGiven = cashAmount,
        hasCustomer = selectedCustomer != null,
        mpesaAccepted = !stkInFlight && (stkConfirmed || (!mpesaAssessment.isBlocking && (!mpesaStrict || mpesaAssessment.passesStrict) && (!safaricomOnly || mpesaAssessment.passesSafaricomOnly))),
        split = if (useSplitPayment) splitCredit else null
    )

    val checkoutContext = androidx.compose.ui.platform.LocalContext.current
    // Bug fix: this collector only ever branched on `is CheckoutResult.Success` — a
    // CheckoutResult.Error (emitted by the regular checkout() path, and now also by
    // checkoutSplit() per the fix above) was silently dropped. The cashier would see
    // isLoading flip back to false with zero indication anything went wrong.
    var checkoutError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        vm.checkoutResult.collect { result ->
            when (result) {
                is CheckoutResult.Success -> {
                    checkoutContext.vibrateShort()
                    onSaleComplete(result.saleId)
                }
                is CheckoutResult.Error -> {
                    checkoutError = result.message
                }
            }
        }
    }
    LaunchedEffect(checkoutError) {
        if (checkoutError != null) { kotlinx.coroutines.delay(3500); checkoutError = null }
    }

    // Customer search side effect
    LaunchedEffect(customerQuery) { customerVm.setQuery(customerQuery) }

    if (askDiscountApproval) {
        SupervisorApprovalDialog(
            action = com.minimart.pos.util.SensitiveAction.DISCOUNT,
            detail = "Discount at checkout",
            onApproved = { askDiscountApproval = false; discountApproved = true; showDiscountDialog = true },
            onDismiss = { askDiscountApproval = false }
        )
    }

    if (showDiscountDialog) {
        AlertDialog(
            onDismissRequest = { showDiscountDialog = false },
            containerColor = DT.Surface,
            title = { Text(tr(com.minimart.pos.R.string.discount), color = DT.Ink, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(value = globalDiscount,
                    onValueChange = { globalDiscount = sanitizeMoneyInput(it); vm.setGlobalDiscount(globalDiscount.toDoubleOrNull() ?: 0.0) },
                    label = { Text(tr(com.minimart.pos.R.string.amount_cur, currency), color = DT.SubText) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true, shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                        focusedTextColor = DT.Ink, unfocusedTextColor = DT.Ink,
                        cursorColor = DT.Teal))
            },
            confirmButton = { TextButton(onClick = { showDiscountDialog = false }) { Text(tr(com.minimart.pos.R.string.done), color = DT.Teal) } },
            dismissButton = {
                if (globalDiscount.isNotEmpty()) TextButton(onClick = {
                    globalDiscount = ""; vm.setGlobalDiscount(0.0); showDiscountDialog = false
                }) { Text(tr(com.minimart.pos.R.string.clear), color = DT.Red) }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize().background(DT.Bg)) {
        Column(modifier = Modifier.fillMaxSize().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState())) {

            // ── Top bar ───────────────────────────────────────────────────────
            GradientHeader(
                title = tr(com.minimart.pos.R.string.checkout),
                subtitle = "${itemsText(state.itemCount)}  •  $currency ${String.format(java.util.Locale.US, "%,.2f", state.total)}",
                onBack = onBack
            )

            Spacer(Modifier.height(16.dp))

            // ── Order Summary ─────────────────────────────────────────────────
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.verticalGradient(listOf(DT.Surface, DT.Surface2)))
                .border(1.dp, DT.Border, RoundedCornerShape(20.dp)).padding(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Receipt, null, tint = DT.Teal, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr(com.minimart.pos.R.string.order_summary), color = DT.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = DT.Border)
                    Spacer(Modifier.height(10.dp))
                    // Items
                    state.items.forEach { item ->
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                                .background(Brush.linearGradient(listOf(DT.Teal.copy(0.2f), DT.TealDim))),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Inventory2, null, tint = DT.Teal, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.product.name, color = DT.Ink, fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("$currency ${String.format(java.util.Locale.US, "%,.2f", item.product.price)} × ${item.quantity}",
                                    color = DT.SubText, style = MaterialTheme.typography.labelSmall)
                            }
                            Box(Modifier.clip(RoundedCornerShape(12.dp)).background(DT.Teal.copy(0.12f))
                                .border(1.dp, DT.Teal.copy(0.3f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp)) {
                                Text("$currency ${String.format(java.util.Locale.US, "%,.2f", item.lineTotal)}",
                                    color = DT.TealLight, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = DT.Border)
                    Spacer(Modifier.height(10.dp))
                    if (state.totalTax > 0) {
                        SummaryLine(tr(com.minimart.pos.R.string.vat_incl), "$currency ${String.format(java.util.Locale.US, "%,.2f", state.totalTax)}", DT.SubText)
                    }
                    if (state.totalDiscount > 0) {
                        SummaryLine(tr(com.minimart.pos.R.string.discount), "- $currency ${String.format(java.util.Locale.US, "%,.2f", state.totalDiscount)}", DT.Amber, bold = true)
                    }
                    // Change pill (cash only)
                    AnimatedVisibility(visible = selectedMethod == PaymentMethod.CASH && cashAmount >= state.total && state.total > 0) {
                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(DT.Green.copy(0.1f)).border(1.dp, DT.Green.copy(0.3f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Money, null, tint = DT.Green, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr(com.minimart.pos.R.string.change), color = DT.Green, fontWeight = FontWeight.Bold)
                                }
                                AnimatedContent(targetState = change, transitionSpec = {
                                    slideInVertically { -it } togetherWith slideOutVertically { it }
                                }, label = "change") { ch ->
                                    Text("$currency ${String.format(java.util.Locale.US, "%,.2f", ch)}", color = DT.Green,
                                        fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = DT.Border)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(com.minimart.pos.R.string.total_caps), color = DT.Ink, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, letterSpacing = 1.sp)
                        Text("$currency ${String.format(java.util.Locale.US, "%,.2f", state.total)}", color = DT.Teal,
                            fontWeight = FontWeight.ExtraBold, fontSize = 24.sp)
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // ── Payment Method ────────────────────────────────────────────────
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp))
                    .background(Brush.linearGradient(listOf(DT.Teal, androidx.compose.ui.graphics.lerp(DT.Teal, DT.Bg, 0.4f)))),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.CreditCard, null, tint = DT.Bg, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.width(1.5.dp).height(26.dp).background(DT.Teal.copy(0.6f)))
                Spacer(Modifier.width(12.dp))
                Text(tr(com.minimart.pos.R.string.payment_method), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PaymentCard(Modifier.weight(1f), Lang.t("Cash", "نقدًا"), Icons.Default.Money, PaymentMethod.CASH, selectedMethod) {
                    selectedMethod = it; if (it != PaymentMethod.CASH) cashInput = ""
                }
                PaymentCard(Modifier.weight(1f), "M-Pesa", Icons.Default.PhoneAndroid, PaymentMethod.MPESA, selectedMethod) { selectedMethod = it }
                if (canApplyDiscounts || discountNeedsApproval) {
                    val disc = state.discount
                    val has = disc > 0
                    PayTile(Modifier.weight(1f), if (has) "-${plainNumber(disc)}" else Lang.t("Discount", "الخصم"), Icons.Default.Discount,
                        active = false, accent = if (has) DT.Amber else null) {
                        if (canApplyDiscounts || discountApproved) showDiscountDialog = true else askDiscountApproval = true
                    }
                }
                // Customer (optional) — picks / changes the customer; clear it from the strip below.
                run {
                    val has = selectedCustomer != null
                    PayTile(Modifier.weight(1f),
                        selectedCustomer?.name?.trim()?.substringBefore(' ')?.ifBlank { null } ?: Lang.t("Customer", "العميل"),
                        if (has) Icons.Default.Person else Icons.Default.PersonSearch,
                        active = false, accent = if (has) DT.Teal else null) { showCustomerSearch = true }
                }
                // Credit only shown when customer selected
                AnimatedVisibility(visible = selectedCustomer != null, modifier = Modifier.weight(1f)) {
                    PaymentCard(Modifier.fillMaxWidth(), Lang.t("Credit", "آجل"), Icons.Default.AccountBalanceWallet,
                        PaymentMethod.CREDIT, selectedMethod,
                        enabled = true) { selectedMethod = it }
                }
            }

            // Selected customer: compact strip with credit balance and a clear button.
            AnimatedVisibility(visible = selectedCustomer != null) {
                Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)
                    .clip(RoundedCornerShape(12.dp)).background(DT.Surface)
                    .border(1.dp, DT.Teal.copy(0.3f), RoundedCornerShape(12.dp))
                    .padding(start = 12.dp, top = 2.dp, bottom = 2.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(selectedCustomer?.name ?: "", color = DT.Ink, fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(selectedCustomer?.phone?.takeIf { it.isNotBlank() },
                            "Credit: $currency ${String.format(java.util.Locale.US, "%,.2f", creditBalance)}").joinToString("  •  "),
                            color = DT.SubText, fontSize = 11.sp)
                    }
                    IconButton(onClick = {
                        selectedCustomer = null
                        if (selectedMethod == PaymentMethod.CREDIT) selectedMethod = PaymentMethod.CASH
                    }) {
                        Icon(Icons.Default.Close, Lang.t("Remove customer", "إزالة العميل"), tint = DT.SubText, modifier = Modifier.size(18.dp))
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // ── Payment inputs ────────────────────────────────────────────────
            AnimatedContent(targetState = selectedMethod,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
                label = "payInput") { method ->
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (method) {
                        PaymentMethod.CASH -> {
                            OutlinedTextField(value = cashInput, onValueChange = { cashInput = sanitizeMoneyInput(it) },
                                label = { Text(tr(com.minimart.pos.R.string.cash_received_cur, currency), color = DT.SubText) },
                                leadingIcon = { Icon(Icons.Default.Money, null, tint = DT.SubText) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true, modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                                    focusedTextColor = DT.Ink, unfocusedTextColor = DT.Ink,
                                    cursorColor = DT.Teal, focusedContainerColor = DT.Surface, unfocusedContainerColor = DT.Surface))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                // "Exact" is by far the most common tender — one tap instead of typing the total.
                                val quickCash = buildList {
                                    if (state.total > 0) add(Lang.t("Exact", "المبلغ بالضبط") to com.minimart.pos.util.CashSuggestions.exactText(state.total))
                                    // Round-up notes that actually cover the bill (see CashSuggestions).
                                    com.minimart.pos.util.CashSuggestions.roundUps(state.total)
                                        .forEach { add(com.minimart.pos.util.CashSuggestions.label(it) to it.toString()) }
                                }
                                quickCash.forEach { (label, value) ->
                                    val picked = cashInput == value
                                    Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                        .background(if (picked) DT.Teal else DT.Surface)
                                        .border(1.dp, if (picked) DT.Teal else DT.Border, RoundedCornerShape(12.dp))
                                        .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }) { cashInput = value }
                                        .heightIn(min = 48.dp).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                                        Text(label,
                                            color = if (picked) Color.White else DT.SubText,
                                            fontWeight = if (picked) FontWeight.Bold else FontWeight.Normal,
                                            fontSize = 14.sp, maxLines = 1)
                                    }
                                }
                            }
                            if (cashInput.isNotEmpty() && cashAmount < state.total && state.total > 0) {
                                Text(tr(com.minimart.pos.R.string.short_by, currency, String.format(java.util.Locale.US, "%,.2f", state.total - cashAmount)),
                                    color = DT.Amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                        PaymentMethod.MPESA -> {
                            // Auto-fill mpesaRef when STK Push succeeds
                            LaunchedEffect(stkState.phase) {
                                if (stkState.phase == StkPushPhase.SUCCESS) {
                                    mpesaRef = stkState.mpesaReceiptNumber ?: ""
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // ── STK Push section (only when Daraja is configured) ─────
                                if (darajaVm.isConfigured) {
                                    when (stkState.phase) {
                                        StkPushPhase.IDLE -> {
                                            val customerPhone = selectedCustomer?.phone?.takeIf { it.isNotBlank() }
                                            if (customerPhone != null) {
                                                Button(
                                                    onClick = {
                                                        darajaVm.sendPushAndAwaitResult(
                                                            phone      = customerPhone,
                                                            amountKes  = kotlin.math.ceil(state.total).toInt(),
                                                            accountRef = "MiniMart"
                                                        )
                                                    },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    shape = RoundedCornerShape(12.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = DT.Teal)
                                                ) {
                                                    Icon(Icons.Default.PhoneAndroid, null, tint = DT.Ink, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(tr(com.minimart.pos.R.string.send_stk), color = DT.Ink, fontWeight = FontWeight.Bold)
                                                }
                                            } else {
                                                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                                    .background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(12.dp))
                                                    .padding(12.dp)) {
                                                    Text(tr(com.minimart.pos.R.string.stk_select_cust),
                                                        color = DT.SubText, fontSize = 13.sp)
                                                }
                                            }
                                        }
                                        StkPushPhase.SENDING, StkPushPhase.AWAITING_CUSTOMER -> {
                                            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                                .background(DT.Surface).border(1.dp, DT.Teal.copy(0.4f), RoundedCornerShape(12.dp))
                                                .padding(12.dp)) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally,
                                                    modifier = Modifier.fillMaxWidth()) {
                                                    CircularProgressIndicator(color = DT.Teal,
                                                        modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                                                    Spacer(Modifier.height(8.dp))
                                                    Text(stkState.statusMessage, color = DT.OnSurface,
                                                        fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                                    if (stkState.secondsRemaining > 0) {
                                                        Text(Lang.t("${stkState.secondsRemaining}s remaining", "متبقي ${stkState.secondsRemaining} ث"),
                                                            color = DT.SubText, fontSize = 12.sp)
                                                    }
                                                    Spacer(Modifier.height(8.dp))
                                                    TextButton(onClick = { darajaVm.cancel() }) {
                                                        Text(tr(com.minimart.pos.R.string.cancel), color = DT.SubText)
                                                    }
                                                }
                                            }
                                        }
                                        StkPushPhase.SUCCESS -> {
                                            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                                .background(DT.tone(Color(0xFF1B5E20).copy(0.3f), DT.Green))
                                                .border(1.dp, DT.Green.copy(0.5f), RoundedCornerShape(12.dp))
                                                .padding(12.dp)) {
                                                Column {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(Icons.Default.CheckCircle, null, tint = DT.Green, modifier = Modifier.size(20.dp))
                                                        Spacer(Modifier.width(8.dp))
                                                        Text(tr(com.minimart.pos.R.string.payment_confirmed), color = DT.Green, fontWeight = FontWeight.Bold)
                                                    }
                                                    Text(tr(com.minimart.pos.R.string.ref_fmt, stkState.mpesaReceiptNumber ?: ""), color = DT.OnSurface, fontSize = 13.sp)
                                                    // Safaricom's status query doesn't return the receipt code, so a short code
                                                    // is made for this payment. Typing the SMS code instead links the sale to the
                                                    // tracked payment.
                                                    Text(tr(com.minimart.pos.R.string.stk_confirmed_note),
                                                        color = DT.SubText, fontSize = 12.sp)
                                                }
                                            }
                                        }
                                        StkPushPhase.FAILED, StkPushPhase.TIMED_OUT -> {
                                            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                                .background(DT.tone(Color(0xFF5E1B1B).copy(0.3f), DT.Red))
                                                .border(1.dp, DT.Red.copy(0.5f), RoundedCornerShape(12.dp))
                                                .padding(12.dp)) {
                                                Column {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(Icons.Default.Error, null, tint = DT.Red, modifier = Modifier.size(20.dp))
                                                        Spacer(Modifier.width(8.dp))
                                                        Text(stkState.statusMessage, color = DT.Red, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                                    }
                                                    Spacer(Modifier.height(6.dp))
                                                    TextButton(onClick = { darajaVm.reset() }) {
                                                        Text(tr(com.minimart.pos.R.string.try_again), color = DT.Teal)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // ── Manual ref field (always visible as fallback) ──────────
                                OutlinedTextField(value = mpesaRef, onValueChange = { mpesaRef = it.uppercase() },
                                    label = { Text(tr(com.minimart.pos.R.string.mpesa_ref_opt), color = DT.SubText) },
                                    leadingIcon = { Icon(Icons.Default.ConfirmationNumber, null, tint = DT.SubText) },
                                    singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = androidx.compose.ui.text.input.ImeAction.Done), modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                                        focusedTextColor = DT.Ink, unfocusedTextColor = DT.Ink,
                                        cursorColor = DT.Teal, focusedContainerColor = DT.Surface, unfocusedContainerColor = DT.Surface))

                                if (!stkConfirmed) {
                                    val a = mpesaAssessment
                                    val (msg, col) = when (a.verdict) {
                                        com.minimart.pos.data.repository.MpesaVerdict.VERIFIED -> Lang.t("Verified: $currency ${String.format(java.util.Locale.US, "%,.2f", a.receivedAmount ?: 0.0)} received with this code", "تم التحقق: استُلم $currency ${String.format(java.util.Locale.US, "%,.2f", a.receivedAmount ?: 0.0)} بهذا الرمز") to DT.Green
                                        com.minimart.pos.data.repository.MpesaVerdict.STALE -> Lang.t(
                                            "This payment arrived hours ago. Check it belongs to this customer, not an earlier one",
                                            "وصلت هذه الدفعة قبل ساعات. تأكد أنها لهذا العميل وليست لعميل سابق") to DT.Amber
                                        com.minimart.pos.data.repository.MpesaVerdict.UNDERPAID -> Lang.t("This payment was only $currency ${String.format(java.util.Locale.US, "%,.2f", a.receivedAmount ?: 0.0)}, less than the amount due", "هذه الدفعة $currency ${String.format(java.util.Locale.US, "%,.2f", a.receivedAmount ?: 0.0)} فقط، وهي أقل من المبلغ المطلوب") to DT.Red
                                        com.minimart.pos.data.repository.MpesaVerdict.ALREADY_USED -> Lang.t("This code was already used for another sale", "هذا الرمز مستخدم بالفعل في عملية بيع أخرى") to DT.Red
                                        com.minimart.pos.data.repository.MpesaVerdict.BAD_FORMAT -> Lang.t("Code looks wrong: letters and digits only, 6–20 characters", "الرمز يبدو خاطئًا: أحرف وأرقام فقط، من 6 إلى 20 خانة") to DT.Red
                                        com.minimart.pos.data.repository.MpesaVerdict.NOT_RECEIVED -> Lang.t("No payment with this code has arrived on this phone yet", "لم تصل بعد أي دفعة بهذا الرمز إلى هذا الهاتف") to DT.Amber
                                        com.minimart.pos.data.repository.MpesaVerdict.UNCHECKED -> (if (mpesaStrict) Lang.t("Turn on payment tracking to verify codes", "شغّل تتبع الدفعات للتحقق من الرموز") else Lang.t("Not checked (payment tracking is off)", "لم يتم التحقق (تتبع الدفعات متوقف)")) to DT.SubText
                                        com.minimart.pos.data.repository.MpesaVerdict.EMPTY -> (if (mpesaStrict) Lang.t("Enter the M-Pesa code to complete this sale", "أدخل رمز M-Pesa لإتمام هذه العملية") else "") to DT.Amber
                                    }
                                    if (msg.isNotEmpty()) Text(msg, color = col, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
                                    if (a.passesStrict && !a.confirmed) Text(
                                        if (safaricomOnly) Lang.t("Only an SMS has seen this payment. Safaricom has not confirmed it, so it cannot be accepted.", "هذه الدفعة ظهرت في رسالة نصية فقط ولم تؤكدها سفاري كوم، لذا لا يمكن قبولها.")
                                        else Lang.t("Seen in an SMS only. Safaricom has not confirmed it yet.", "ظهرت في رسالة نصية فقط ولم تؤكدها سفاري كوم بعد."),
                                        color = DT.Amber, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
                                }

                                // ── Amount due ────────────────────────────────────────────
                                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                    .background(DT.Teal.copy(0.1f)).border(1.dp, DT.Teal.copy(0.25f), RoundedCornerShape(16.dp))
                                    .padding(horizontal = 16.dp, vertical = 14.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.PhoneAndroid, null, tint = DT.Teal, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(tr(com.minimart.pos.R.string.amount_due), color = DT.SubText, fontSize = 14.sp)
                                        }
                                        Text("$currency ${String.format(java.util.Locale.US, "%,.2f", state.total)}",
                                            color = DT.Teal, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                                    }
                                }
                            }
                        }
                        PaymentMethod.CREDIT -> {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                // Credit summary card
                                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                    .background(Brush.linearGradient(listOf(DT.Surface2, DT.Surface)))
                                    .border(1.dp, DT.Teal.copy(0.3f), RoundedCornerShape(16.dp))
                                    .padding(16.dp)) {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(Modifier.size(42.dp).clip(CircleShape).background(DT.Teal), contentAlignment = Alignment.Center) {
                                                Text(selectedCustomer?.name?.firstOrNull()?.uppercase() ?: "?",
                                                    color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(selectedCustomer?.name ?: "", color = DT.Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                                if (selectedCustomer?.phone?.isNotBlank() == true)
                                                    Text(selectedCustomer?.phone ?: "", color = DT.SubText, fontSize = 12.sp)
                                            }
                                            // Visit count badge
                                            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(DT.Surface2).padding(horizontal = 8.dp, vertical = 4.dp)) {
                                                Text(Lang.t("${selectedCustomer?.visitCount ?: 0} visits", "${selectedCustomer?.visitCount ?: 0} زيارة"), color = DT.SubText, fontSize = 11.sp)
                                            }
                                        }
                                        HorizontalDivider(color = DT.Border.copy(0.5f))
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            CreditStat("Available", "$currency ${String.format(java.util.Locale.US, "%,.2f", creditBalance)}", DT.Teal)
                                            CreditStat("Order", "$currency ${String.format(java.util.Locale.US, "%,.2f", state.total)}", Color.White)
                                            val remaining = creditBalance - state.total
                                            CreditStat("After", "$currency ${String.format(java.util.Locale.US, "%,.2f", remaining)}", if (remaining >= 0) DT.Green else DT.Red)
                                        }
                                        // Insufficient warning
                                        if (creditBalance < state.total && !useSplitPayment) {
                                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                                .background(DT.Amber.copy(0.1f)).border(1.dp, DT.Amber.copy(0.3f), RoundedCornerShape(12.dp))
                                                .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.Warning, null, tint = DT.Amber, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(Lang.t("${selectedCustomer?.name ?: "Customer"} will owe $currency ${String.format(java.util.Locale.US, "%,.2f", state.total - creditBalance)}", "${selectedCustomer?.name ?: "العميل"} سيدين بمبلغ $currency ${String.format(java.util.Locale.US, "%,.2f", state.total - creditBalance)}"), color = DT.Amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                    Text(tr(com.minimart.pos.R.string.credit_note, currency, String.format(java.util.Locale.US, "%,.2f", state.total - creditBalance)), color = DT.SubText, fontSize = 11.sp)
                                                }
                                            }
                                        }
                                    }
                                }

                                // Split payment toggle
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                    .background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(16.dp))
                                    .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }) { useSplitPayment = !useSplitPayment; splitCreditInput = "" }
                                    .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(if (useSplitPayment) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                        null, tint = if (useSplitPayment) DT.Teal else DT.SubText, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(tr(com.minimart.pos.R.string.split_pay), color = DT.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                        Text(tr(com.minimart.pos.R.string.split_pay_help), color = DT.SubText, fontSize = 11.sp)
                                    }
                                }

                                // Split inputs
                                AnimatedVisibility(visible = useSplitPayment) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(value = splitCreditInput, onValueChange = { splitCreditInput = sanitizeMoneyInput(it) },
                                            label = { Text(tr(com.minimart.pos.R.string.credit_amount_max, currency, String.format(java.util.Locale.US, "%,.2f", creditBalance)), color = DT.SubText) },
                                            leadingIcon = { Icon(Icons.Default.AccountBalanceWallet, null, tint = DT.Teal) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(16.dp),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                                                focusedTextColor = DT.Ink, unfocusedTextColor = DT.Ink,
                                                cursorColor = DT.Teal, focusedContainerColor = DT.Surface, unfocusedContainerColor = DT.Surface))
                                        if (splitCredit > 0) {
                                            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                                .background(DT.Teal.copy(0.08f)).border(1.dp, DT.Teal.copy(0.25f), RoundedCornerShape(12.dp))
                                                .padding(12.dp)) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    CreditStat("Credit used", "$currency ${String.format(java.util.Locale.US, "%,.2f", splitCredit)}", DT.Teal)
                                                    CreditStat("Cash needed", "$currency ${String.format(java.util.Locale.US, "%,.2f", splitCashNeeded)}", Color.White)
                                                    val balAfter = creditBalance - splitCredit
                                                    CreditStat("Credit left", "$currency ${String.format(java.util.Locale.US, "%,.2f", balAfter)}", DT.Green)
                                                }
                                            }
                                        }
                                        // Cash input for split
                                        OutlinedTextField(value = cashInput, onValueChange = { cashInput = sanitizeMoneyInput(it) },
                                            label = { Text(tr(com.minimart.pos.R.string.cash_remaining, currency, String.format(java.util.Locale.US, "%,.2f", splitCashNeeded)), color = DT.SubText) },
                                            leadingIcon = { Icon(Icons.Default.Money, null, tint = DT.SubText) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(16.dp),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                                                focusedTextColor = DT.Ink, unfocusedTextColor = DT.Ink,
                                                cursorColor = DT.Teal, focusedContainerColor = DT.Surface, unfocusedContainerColor = DT.Surface))
                                    }
                                }
                            }
                        }
                        else -> {}
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // ── Complete button ───────────────────────────────────────────────
            Button(
                onClick = {
                    if (useSplitPayment && selectedCustomer != null) {
                        // Split: deduct credit portion first, then record cash portion
                        vm.checkoutSplit(
                            creditAmount  = splitCredit,
                            cashAmount    = cashAmount,
                            customerId    = selectedCustomer?.id ?: 0L,
                            mpesaRef      = null
                        )
                    } else {
                        vm.checkout(
                            paymentMethod = selectedMethod,
                            amountPaid    = if (selectedMethod == PaymentMethod.CASH) cashAmount else state.total,
                            mpesaRef      = mpesaRef.takeIf { it.isNotBlank() },
                            customerId    = selectedCustomer?.id
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 16.dp),
                enabled = canComplete && !state.isLoading,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (selectedMethod == PaymentMethod.CREDIT) DT.Teal else DT.Green,
                    disabledContainerColor = DT.Surface2),
                elevation = ButtonDefaults.buttonElevation(6.dp)
            ) {
                if (state.isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(if (canComplete) Icons.Default.CheckCircle else Icons.Default.Lock, null,
                        tint = if (canComplete) Color.White else DT.SubText, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(when {
                        stkInFlight && !useSplitPayment -> tr(com.minimart.pos.R.string.btn_waiting)
                        !canComplete && useSplitPayment && splitCredit <= 0 -> tr(com.minimart.pos.R.string.btn_enter_credit)
                        !canComplete && useSplitPayment -> tr(com.minimart.pos.R.string.btn_enter_cash)
                        !canComplete && selectedMethod == PaymentMethod.CASH && state.total > 0 -> tr(com.minimart.pos.R.string.btn_enter_cash)
                        !canComplete && selectedMethod == PaymentMethod.CREDIT -> tr(com.minimart.pos.R.string.btn_select_customer)
                        !canComplete -> tr(com.minimart.pos.R.string.btn_select_method)
                        useSplitPayment -> tr(com.minimart.pos.R.string.btn_split)
                        selectedMethod == PaymentMethod.CREDIT && creditBalance < state.total -> tr(com.minimart.pos.R.string.btn_credit)
                        else -> tr(com.minimart.pos.R.string.btn_complete)
                    }, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, letterSpacing = 0.5.sp,
                        color = if (canComplete) Color.White else DT.SubText)
                }
            }
            Spacer(Modifier.height(24.dp))
        }

        // ── Customer Search Sheet ─────────────────────────────────────────────
        if (showCustomerSearch) {
            CustomerSearchSheet(
                query = customerQuery,
                customers = custState.customers,
                currency = currency,
                onQueryChange = { customerQuery = it },
                onSelect = { cust ->
                    selectedCustomer = cust
                    showCustomerSearch = false
                    customerQuery = ""
                    if (cust.creditBalance >= state.total && state.total > 0)
                        selectedMethod = PaymentMethod.CREDIT
                },
                onNewCustomer = { name, phone ->
                    // Save, then select — the button is labelled "Save & Select".
                    customerVm.createCustomer(name, phone) { cust ->
                        selectedCustomer = cust
                        if (cust.creditBalance >= state.total && state.total > 0)
                            selectedMethod = PaymentMethod.CREDIT
                    }
                    showCustomerSearch = false
                    customerQuery = ""
                },
                onDismiss = { showCustomerSearch = false; customerQuery = "" }
            )
        }

        // Error banner — shows CheckoutResult.Error from either checkout() or
        // checkoutSplit() (see the bug fix above); auto-dismisses after 3.5s.
        androidx.compose.animation.AnimatedVisibility(
            visible = checkoutError != null,
            enter = androidx.compose.animation.slideInVertically { -it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically { -it } + androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp)
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(DT.Red)
                .padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.ErrorOutline, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(checkoutError ?: "", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                        modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

// ─── Customer Search Sheet ─────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class, com.google.accompanist.permissions.ExperimentalPermissionsApi::class)
@Composable
private fun CustomerSearchSheet(
    query: String,
    customers: List<Customer>,
    currency: String,
    onQueryChange: (String) -> Unit,
    onSelect: (Customer) -> Unit,
    onNewCustomer: (String, String) -> Unit,  // name, phone
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val contactsPermission = com.google.accompanist.permissions.rememberPermissionState(android.Manifest.permission.READ_CONTACTS)
    var showAddForm by remember { mutableStateOf(false) }
    var newName  by remember { mutableStateOf("") }
    var newPhone by remember { mutableStateOf("") }
    var pendingPickAfterPermission by remember { mutableStateOf(false) }

    // Contact picker — queries the specific picked contact's phone number
    val contactPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.PickContact()
    ) { uri ->
        uri?.let {
            try {
                // Get contact ID from the returned URI
                val contactId = uri.lastPathSegment
                // Query phone number for THIS specific contact
                val cursor = context.contentResolver.query(
                    android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER
                    ),
                    "${android.provider.ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                    arrayOf(contactId),
                    "${android.provider.ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC"
                )
                cursor?.use { c ->
                    if (c.moveToFirst()) {
                        newName  = c.getString(0) ?: ""
                        // Clean number: keep only digits and +
                        newPhone = c.getString(1)
                            ?.replace(" ", "")
                            ?.replace("-", "")
                            ?.replace("(", "")
                            ?.replace(")", "")
                            ?: ""
                        showAddForm = true
                    }
                }
            } catch (_: Exception) {
                // Permission denied — open form for manual entry
                showAddForm = true
            }
        }
    }

    // Auto-launch picker once permission is granted
    LaunchedEffect(contactsPermission.status) {
        if (pendingPickAfterPermission &&
            contactsPermission.status is com.google.accompanist.permissions.PermissionStatus.Granted) {
            pendingPickAfterPermission = false
            contactPicker.launch(null)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = DT.Surface) {
        Column(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {

            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr(com.minimart.pos.R.string.select_customer), color = DT.Ink, fontWeight = FontWeight.Bold,
                    fontSize = 18.sp, modifier = Modifier.weight(1f))
                // Import from contacts
                IconButton(onClick = {
                    if (contactsPermission.status is com.google.accompanist.permissions.PermissionStatus.Granted) {
                        contactPicker.launch(null)
                    } else {
                        pendingPickAfterPermission = true
                        contactsPermission.launchPermissionRequest()
                    }
                }) {
                    Icon(Icons.Default.ImportContacts, Lang.t("Import from contacts", "استيراد من جهات الاتصال"), tint = DT.Teal, modifier = Modifier.size(22.dp))
                }
                // Quick add new
                Box(modifier = Modifier.size(48.dp).clip(CircleShape)
                    .background(DT.Teal)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }) {
                        showAddForm = !showAddForm; newName = ""; newPhone = ""
                    },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.PersonAdd, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }

            // Quick-add form (expands when + tapped or contact selected)
            AnimatedVisibility(visible = showAddForm) {
                Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(DT.Surface2).border(1.dp, DT.Teal.copy(0.3f), RoundedCornerShape(16.dp))
                    .padding(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(tr(com.minimart.pos.R.string.new_customer), color = DT.Teal, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        OutlinedTextField(value = newName, onValueChange = { newName = it },
                            label = { Text(tr(com.minimart.pos.R.string.full_name_req), color = DT.SubText) },
                            leadingIcon = { Icon(Icons.Default.Person, null, tint = DT.SubText) },
                            singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words, imeAction = androidx.compose.ui.text.input.ImeAction.Next), modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                                focusedTextColor = DT.Ink, unfocusedTextColor = DT.Ink,
                                cursorColor = DT.Teal, focusedContainerColor = DT.Bg, unfocusedContainerColor = DT.Bg))
                        OutlinedTextField(value = newPhone, onValueChange = { newPhone = it },
                            label = { Text(tr(com.minimart.pos.R.string.phone_number), color = DT.SubText) },
                            leadingIcon = { Icon(Icons.Default.Phone, null, tint = DT.SubText) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                                focusedTextColor = DT.Ink, unfocusedTextColor = DT.Ink,
                                cursorColor = DT.Teal, focusedContainerColor = DT.Bg, unfocusedContainerColor = DT.Bg))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { showAddForm = false },
                                modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, DT.Border)) {
                                Text(tr(com.minimart.pos.R.string.cancel), color = DT.SubText)
                            }
                            Button(onClick = {
                                if (newName.isNotBlank()) {
                                    onNewCustomer(newName.trim(), newPhone.trim())
                                    showAddForm = false
                                }
                            }, modifier = Modifier.weight(1f),
                                enabled = newName.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = DT.Green)) {
                                Icon(Icons.Default.Check, null, tint = DT.Ink, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr(com.minimart.pos.R.string.save_select), color = DT.Ink, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            // Search field
            OutlinedTextField(value = query, onValueChange = onQueryChange,
                placeholder = { Text(tr(com.minimart.pos.R.string.search_cust), color = DT.SubText) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = DT.SubText, modifier = Modifier.size(20.dp)) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Default.Close, Lang.t("Clear search", "مسح البحث"), tint = DT.SubText, modifier = Modifier.size(16.dp)) }
                },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = searchKeyboardOptions(), keyboardActions = searchKeyboardActions(),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                    focusedTextColor = DT.Ink, unfocusedTextColor = DT.Ink,
                    cursorColor = DT.Teal, focusedContainerColor = DT.Bg, unfocusedContainerColor = DT.Bg))

            // Customer list
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.heightIn(max = 320.dp)) {
                if (customers.isEmpty()) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.PeopleOutline, null, tint = DT.SubText.copy(0.4f), modifier = Modifier.size(40.dp))
                            Text(tr(com.minimart.pos.R.string.no_customers), color = DT.SubText)
                            if (query.isBlank()) {
                                Text(tr(com.minimart.pos.R.string.tap_add), color = DT.SubText.copy(0.6f), fontSize = 12.sp)
                            } else {
                                // What was typed becomes the new customer, so nothing has to be typed twice.
                                val looksLikePhone = query.trim().count { it.isDigit() } >= 7
                                OutlinedButton(onClick = {
                                    if (looksLikePhone) { newPhone = query.trim(); newName = "" } else { newName = query.trim(); newPhone = "" }
                                    showAddForm = true
                                }, shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, DT.Teal)) {
                                    Icon(Icons.Default.PersonAdd, null, tint = DT.Teal, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr(com.minimart.pos.R.string.add_as_new, query.trim()), color = DT.Teal, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
                items(customers, key = { it.id }) { cust ->
                    Box(modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(DT.Surface2).border(1.dp, DT.Border, RoundedCornerShape(16.dp))
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }) { onSelect(cust) }
                        .padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(CircleShape)
                                .background(Brush.linearGradient(listOf(DT.Teal, DT.HeaderEnd))),
                                contentAlignment = Alignment.Center) {
                                Text(cust.name.firstOrNull()?.uppercase() ?: "?",
                                    color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(cust.name, color = DT.Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                if (cust.phone.isNotBlank()) Text(cust.phone, color = DT.SubText, fontSize = 12.sp)
                                Text(Lang.t("${cust.visitCount} visits", "${cust.visitCount} زيارة") + "  •  $currency ${String.format(java.util.Locale.US, "%,.0f", cust.totalPurchases)} " + Lang.t("total", "إجمالًا"),
                                    color = DT.SubText, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Box(Modifier.clip(RoundedCornerShape(8.dp))
                                    .background(when {
                                        cust.creditBalance > 0 -> DT.Teal.copy(0.15f)
                                        cust.creditBalance < 0 -> DT.Red.copy(0.15f)
                                        else -> DT.Bg
                                    })
                                    .border(1.dp, when {
                                        cust.creditBalance > 0 -> DT.Teal.copy(0.4f)
                                        cust.creditBalance < 0 -> DT.Red.copy(0.4f)
                                        else -> DT.Border
                                    }, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)) {
                                    // Bug fix: was hardcoded "KES". currency lives in the parent
                                    // CheckoutScreen composable, not here (CustomerSearchSheet is
                                    // a separate private fun) — added as a parameter above.
                                    // Also didn't distinguish "owes money" (negative balance)
                                    // from "zero" — both showed the same neutral style.
                                    Text(
                                        if (cust.creditBalance < 0)
                                            "OWES $currency ${String.format(java.util.Locale.US, "%,.2f", -cust.creditBalance)}"
                                        else "$currency ${String.format(java.util.Locale.US, "%,.2f", cust.creditBalance)}",
                                        color = when {
                                            cust.creditBalance > 0 -> DT.Teal
                                            cust.creditBalance < 0 -> DT.Red
                                            else -> DT.SubText
                                        },
                                        fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ─── Helpers ──────────────────────────────────────────────────────────────────

@Composable
private fun SummaryLine(label: String, value: String, color: Color, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = DT.SubText, fontSize = 13.sp)
        Text(value, color = color, fontSize = 13.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
private fun CreditStat(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = DT.SubText, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(3.dp))
        Text(value, color = color, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
    }
}

@Composable
private fun PaymentCard(modifier: Modifier, label: String, icon: ImageVector,
    method: PaymentMethod, selected: PaymentMethod, enabled: Boolean = true,
    onSelect: (PaymentMethod) -> Unit) {
    PayTile(modifier, label, icon, active = method == selected, enabled = enabled) { onSelect(method) }
}

/** Large rounded tile: glowing teal gradient when active, dark teal glass otherwise. */
@Composable
private fun PayTile(modifier: Modifier, label: String, icon: ImageVector, active: Boolean,
    accent: Color? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val soft = DT.TealLight
    val shape = RoundedCornerShape(20.dp)
    val tint = when { !enabled -> soft.copy(0.35f); active -> Color.White; accent != null -> accent; else -> soft }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed && enabled) 0.95f else 1f, label = "payTilePress")
    val base = modifier.height(84.dp).graphicsLayer { scaleX = scale; scaleY = scale }
    val decorated = if (active) base.shadow(14.dp, shape, ambientColor = DT.Teal, spotColor = DT.Teal) else base
    Box(decorated.clip(shape)
        .background(when {
            active -> Brush.verticalGradient(listOf(DT.Teal, androidx.compose.ui.graphics.lerp(DT.Teal, DT.Bg, 0.35f)))
            accent != null -> Brush.verticalGradient(listOf(accent.copy(0.18f), accent.copy(0.08f)))
            else -> Brush.verticalGradient(listOf(DT.Surface2, DT.Surface))
        })
        .border(1.5.dp, when { active -> DT.TealLight; accent != null -> accent.copy(0.8f); else -> DT.Teal.copy(0.35f) }, shape)
        .clickable(role = androidx.compose.ui.semantics.Role.Button, enabled = enabled, indication = null, interactionSource = source) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            onClick()
        },
        contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(28.dp))
            Text(label, color = tint, fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

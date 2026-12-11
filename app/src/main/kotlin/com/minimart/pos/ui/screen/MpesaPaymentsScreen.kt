package com.minimart.pos.ui.screen

import com.minimart.pos.ui.components.Text
import com.minimart.pos.util.ArabicCount
import com.minimart.pos.util.Lang
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.minimart.pos.ui.viewmodel.StatementCheckUi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import com.minimart.pos.data.entity.MpesaPayment
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.MpesaCheck
import com.minimart.pos.ui.viewmodel.MpesaPaymentsViewModel
import com.minimart.pos.ui.viewmodel.MpesaPeriod
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun mpesaMoney(currency: String, v: Double) = "$currency ${String.format(Locale.US, "%,.2f", v)}"

/**
 * Incoming M-Pesa payments read from SMS. Managers see totals and the full list and can switch
 * tracking on; every role gets the "Verify a code" check, which only trusts messages this phone
 * actually received from the MPESA sender ID.
 */
@Composable
fun MpesaPaymentsScreen(
    onBack: () -> Unit,
    canManage: Boolean,
    userName: String = "",
    vm: MpesaPaymentsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val enabled by vm.trackingEnabled.collectAsStateWithLifecycle()
    val currency by vm.currency.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val payments by vm.payments.collectAsStateWithLifecycle()
    val claimed by vm.claimed.collectAsStateWithLifecycle()
    val strict by vm.strict.collectAsStateWithLifecycle()
    val safaricomOnly by vm.safaricomOnly.collectAsStateWithLifecycle()
    val totals by vm.totals.collectAsStateWithLifecycle()
    val check by vm.check.collectAsStateWithLifecycle()
    val recon by vm.reconciliation.collectAsStateWithLifecycle()
    val payouts by vm.payouts.collectAsStateWithLifecycle()
    val refundList by vm.refundList.collectAsStateWithLifecycle()
    var refundFor by remember { mutableStateOf<com.minimart.pos.util.RefundCandidate?>(null) }
    val payoutError by vm.payoutError.collectAsStateWithLifecycle()
    var showPayout by remember { mutableStateOf(false) }
    val statement by vm.statement.collectAsStateWithLifecycle()
    val statementPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.checkStatement(
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192); var total = 0
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        total += n; if (total > 5_000_000) return@use null      // a statement is far smaller than this
                        out.write(buf, 0, n)
                    }
                    String(out.toByteArray(), Charsets.UTF_8)
                }
            } catch (e: Exception) { null }
        )
    }
    refundFor?.let { r -> RefundDialog(r, currency, { refundFor = null }) { note -> vm.markRefundSent(r.saleId, note, userName); refundFor = null } }
    if (showPayout) PayoutDialog(payoutError, { showPayout = false }) { g, f, n -> vm.recordPayout(g, f, n, userName) { showPayout = false } }

    fun hasPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
    var permitted by remember { mutableStateOf(hasPermission()) }
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permitted = granted
        denied = !granted
        vm.setTracking(granted)
    }

    Box(Modifier.fillMaxSize().background(DT.Bg)) {
        Column(Modifier.fillMaxSize()) {
            GradientHeader(
                title = tr(com.minimart.pos.R.string.mpesa_payments),
                subtitle = if (enabled && permitted) Lang.t("Tracking incoming payments", "تتبع المدفوعات الواردة") else Lang.t("Tracking is off", "التتبع متوقف"),
                onBack = onBack
            )
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ── Verify a code (everyone) ───────────────────────────────────
                item { VerifyCard(check, currency, onVerify = vm::verify, onClear = vm::clearCheck) }

                if (canManage) {
                    // ── Tracking switch ────────────────────────────────────────
                    item {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface)
                                .border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(tr(com.minimart.pos.R.string.log_auto), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    when {
                                        denied -> Lang.t("SMS permission was refused. Allow it in phone Settings › Apps › MiniMart POS.", "تم رفض إذن الرسائل. اسمح به من إعدادات الهاتف ‹ التطبيقات ‹ MiniMart POS.")
                                        enabled && !permitted -> Lang.t("Needs SMS permission to read M-Pesa confirmations.", "يحتاج إلى إذن الرسائل لقراءة تأكيدات إم-بيسا.")
                                        else -> Lang.t("Reads M-Pesa confirmation texts on this phone. Texts from ordinary numbers are ignored.", "يقرأ رسائل تأكيد إم-بيسا على هذا الهاتف. تُتجاهل الرسائل الواردة من الأرقام العادية.")
                                    },
                                    color = if (denied || (enabled && !permitted)) DT.Amber else DT.SubText, fontSize = 12.sp
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Switch(
                                checked = enabled && permitted,
                                onCheckedChange = { on ->
                                    if (!on) vm.setTracking(false)
                                    else if (hasPermission()) { permitted = true; vm.setTracking(true) }
                                    else launcher.launch(Manifest.permission.RECEIVE_SMS)
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = DT.Teal, uncheckedTrackColor = DT.Border, uncheckedThumbColor = DT.SubText, uncheckedBorderColor = DT.SubText.copy(0.6f))
                            )
                        }
                    }

                    item {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface)
                                .border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(tr(com.minimart.pos.R.string.require_verified), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(tr(com.minimart.pos.R.string.mpesa_strict_help),
                                    color = DT.SubText, fontSize = 12.sp)
                            }
                            Spacer(Modifier.width(10.dp))
                            Switch(checked = strict, onCheckedChange = { vm.setStrict(it) },
                                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = DT.Teal, uncheckedTrackColor = DT.Border, uncheckedThumbColor = DT.SubText, uncheckedBorderColor = DT.SubText.copy(0.6f)))
                        }
                    }

                    item {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface)
                                .border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(Lang.t("Accept only Safaricom-confirmed payments", "قبول المدفوعات المؤكدة من سفاري كوم فقط"), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(Lang.t("A text message can be faked. With this on, checkout accepts an M-Pesa code only after Safaricom itself reported the payment (instant M-Pesa must be set up, or every M-Pesa sale will be refused).",
                                    "يمكن تزوير الرسائل النصية. عند التشغيل لا يقبل الدفع رمز إم-بيسا إلا بعد أن تبلغ سفاري كوم نفسها عن الدفعة (يجب إعداد إم-بيسا الفوري وإلا ستُرفض كل مبيعات إم-بيسا)."),
                                    color = DT.SubText, fontSize = 12.sp)
                            }
                            Spacer(Modifier.width(10.dp))
                            Switch(checked = safaricomOnly, onCheckedChange = { vm.setSafaricomOnly(it) },
                                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = DT.Teal, uncheckedTrackColor = DT.Border, uncheckedThumbColor = DT.SubText, uncheckedBorderColor = DT.SubText.copy(0.6f)))
                        }
                    }

                    // ── Totals ─────────────────────────────────────────────────
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TotalCard(MpesaPeriod.TODAY, totals[MpesaPeriod.TODAY], currency, Modifier.weight(1f))
                                TotalCard(MpesaPeriod.WEEK, totals[MpesaPeriod.WEEK], currency, Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TotalCard(MpesaPeriod.MONTH, totals[MpesaPeriod.MONTH], currency, Modifier.weight(1f))
                                TotalCard(MpesaPeriod.YEAR, totals[MpesaPeriod.YEAR], currency, Modifier.weight(1f))
                            }
                        }
                    }

                    // ── List ───────────────────────────────────────────────────
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MpesaPeriod.entries.forEach { p ->
                                val sel = p == period
                                Box(
                                    Modifier.height(48.dp).clip(RoundedCornerShape(16.dp))
                                        .background(if (sel) DT.Teal else DT.Surface)
                                        .border(1.dp, if (sel) DT.Teal else DT.Border, RoundedCornerShape(16.dp))
                                        .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }) { vm.setPeriod(p) }
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) { Text(p.label, color = if (sel) Color.White else DT.SubText, fontSize = 13.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium) }
                            }
                        }
                    }
                    item { ReconciliationCard(recon, currency, period.label) }
                    if (refundList.isNotEmpty()) item { RefundCard(refundList, currency, canManage) { refundFor = it } }
                    item { PayoutCard(payouts, currency, period.label, canManage) { vm.clearPayoutError(); showPayout = true } }
                    if (canManage) item { StatementCard(statement, currency, { statementPicker.launch("*/*") }, { vm.clearStatement() }, { vm.confirmMatched(null) }) }
                    if (payments.isEmpty()) {
                        item {
                            Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.PhoneAndroid, null, tint = DT.SubText.copy(0.4f), modifier = Modifier.size(52.dp))
                                Spacer(Modifier.height(8.dp))
                                Text(if (enabled && permitted) Lang.t("No M-Pesa payments yet for ${period.label.lowercase()}", "لا توجد مدفوعات إم-بيسا بعد (${period.label})") else Lang.t("Turn on tracking to start logging payments", "شغّل التتبع لبدء تسجيل المدفوعات"),
                                    color = DT.SubText, fontSize = 13.sp)
                            }
                        }
                    } else {
                        items(payments, key = { it.id }) { PaymentRow(it, currency, it.code.uppercase() in claimed) }
                    }
                }
            }
        }
    }
}

/** Does the money that arrived match the sales that say they were paid by M-Pesa? */
@Composable
private fun ReconciliationCard(recon: com.minimart.pos.util.MpesaReconciliation?, currency: String, periodLabel: String) {
    if (recon == null) return
    val ok = !recon.needsAttention
    val tone = if (ok) DT.Green else DT.Amber
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface)
            .border(1.dp, tone.copy(0.6f), RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.WarningAmber, null, tint = tone, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(tr(com.minimart.pos.R.string.recon_fmt, periodLabel), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    if (ok) Lang.t("${recon.matched.size} sale(s) matched to a payment. Nothing to fix.", ArabicCount.phrase(recon.matched.size, "لا مبيعات", "عملية بيع واحدة", "عمليتا بيع", "عمليات بيع", "عملية بيع") + " مطابقة لدفعة. لا شيء يحتاج إلى إصلاح.")
                    else Lang.t("${recon.problemCount} thing(s) to check", "${recon.problemCount} أمور تحتاج إلى مراجعة"),
                    color = tone, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                )
            }
            if (!ok) TextButton(onClick = { open = !open }) { Text(if (open) Lang.t("Hide", "إخفاء") else Lang.t("Show", "عرض"), color = DT.Teal) }
        }
        if (!ok && open) {
            if (recon.unclaimedPayments.isNotEmpty()) {
                ReconSection(Lang.t("Money received, no sale (${mpesaMoney(currency, recon.unclaimedTotal)})", "أموال مستلمة بلا عملية بيع (${mpesaMoney(currency, recon.unclaimedTotal)})"),
                    Lang.t("A customer paid but was not rung up, or the code was typed wrongly on a sale.", "دفع العميل لكن لم تُسجَّل عملية بيع، أو أُدخل الرمز بشكل خاطئ في عملية بيع."))
                recon.unclaimedPayments.take(8).forEach {
                    ReconLine("${it.code} · ${it.sender.ifBlank { Lang.t("unknown", "غير معروف") }}", mpesaMoney(currency, it.amount))
                }
                if (recon.unclaimedPayments.size > 8) ReconNote(Lang.t("+${recon.unclaimedPayments.size - 8} more", "+${recon.unclaimedPayments.size - 8} أخرى"))
            }
            if (recon.unverifiedSales.isNotEmpty()) {
                ReconSection(Lang.t("Sales with no payment message (${mpesaMoney(currency, recon.unverifiedTotal)})", "مبيعات بلا رسالة دفع (${mpesaMoney(currency, recon.unverifiedTotal)})"),
                    Lang.t("No message from M-Pesa was received for these codes on this phone. Check your M-Pesa balance before trusting them.", "لم تصل رسالة من إم-بيسا لهذه الرموز على هذا الهاتف. تحقق من رصيد إم-بيسا قبل الوثوق بها."))
                recon.unverifiedSales.take(8).forEach { ReconLine("${it.receipt} · ${it.code}", mpesaMoney(currency, it.saleTotal)) }
                if (recon.unverifiedSales.size > 8) ReconNote(Lang.t("+${recon.unverifiedSales.size - 8} more", "+${recon.unverifiedSales.size - 8} أخرى"))
            }
            if (recon.mismatches.isNotEmpty()) {
                ReconSection(Lang.t("Amount does not match", "المبلغ غير مطابق"), Lang.t("The payment and the sale total differ.", "الدفعة وإجمالي عملية البيع مختلفان."))
                recon.mismatches.take(8).forEach {
                    ReconLine("${it.sale.receipt} · ${Lang.t("sale", "بيع")} ${mpesaMoney(currency, it.sale.saleTotal)}",
                        "${Lang.t("paid", "مدفوع")} ${mpesaMoney(currency, it.payment.amount)}")
                }
            }
            if (recon.reusedCodes.isNotEmpty()) {
                ReconSection(Lang.t("Same code on several sales", "الرمز نفسه في عدة عمليات بيع"), Lang.t("One payment can only cover one sale.", "الدفعة الواحدة تغطي عملية بيع واحدة فقط."))
                recon.reusedCodes.forEach { (code, list) -> ReconLine(code, list.joinToString(", ") { it.receipt }) }
            }
        }
        if (recon.possibleDuplicates.isNotEmpty()) {
            ReconSection(Lang.t("Possible double entry", "إدخال مزدوج محتمل"),
                Lang.t("Same sender and amount within two minutes, with different codes. Two real payments look the same, so check before acting.",
                    "المرسل والمبلغ نفسهما خلال دقيقتين برمزين مختلفين. دفعتان حقيقيتان تبدوان هكذا أيضًا، لذا تحقق قبل التصرف."))
            recon.possibleDuplicates.take(5).forEach { (a, b) -> ReconLine("${a.code} · ${b.code}", mpesaMoney(currency, a.amount)) }
        }
        if (recon.smsOnly.isNotEmpty()) {
            ReconSection(Lang.t("Matched by SMS only (${mpesaMoney(currency, recon.smsOnlyTotal)})", "مطابقة برسالة نصية فقط (${mpesaMoney(currency, recon.smsOnlyTotal)})"),
                Lang.t("A text message can be faked. Safaricom has not confirmed these. Check your M-Pesa statement or balance before relying on them.",
                    "يمكن تزوير الرسائل النصية. لم تؤكد سفاري كوم هذه المدفوعات. تحقق من كشف إم-بيسا أو الرصيد قبل الاعتماد عليها."))
        }
    }
}

@Composable private fun ReconSection(title: String, hint: String) {
    Spacer(Modifier.height(4.dp))
    Text(title, color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    Text(hint, color = DT.SubText, fontSize = 11.sp)
}
@Composable private fun ReconLine(left: String, right: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(left, color = DT.OnSurface, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(right, color = DT.Amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
@Composable private fun ReconNote(text: String) = Text(text, color = DT.SubText, fontSize = 11.sp)

@Composable
private fun VerifyCard(check: MpesaCheck?, currency: String, onVerify: (String) -> Unit, onClear: () -> Unit) {
    var code by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface)
            .border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.VerifiedUser, null, tint = DT.Teal, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(tr(com.minimart.pos.R.string.verify_payment), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        Text(tr(com.minimart.pos.R.string.mpesa_type_code),
            color = DT.SubText, fontSize = 12.sp)
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.filter { c -> c.isLetterOrDigit() }.uppercase().take(12); if (check != null) onClear() },
            label = { Text(tr(com.minimart.pos.R.string.tx_code), color = DT.SubText) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onVerify(code) }),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                focusedTextColor = DT.OnSurface, unfocusedTextColor = DT.OnSurface, cursorColor = DT.Teal,
                focusedContainerColor = DT.Bg, unfocusedContainerColor = DT.Bg
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = { onVerify(code) }, enabled = code.length >= 8,
            modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp), shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = DT.Teal, contentColor = Color.White,
                disabledContainerColor = DT.Teal.copy(0.35f), disabledContentColor = Color.White.copy(0.7f))
        ) { Text(tr(com.minimart.pos.R.string.verify), fontWeight = FontWeight.Bold) }

        when (check) {
            is MpesaCheck.Found -> FeedbackBanner(
                Lang.t("Verified: ${mpesaMoney(currency, check.payment.amount)} from ${check.payment.senderName.ifBlank { check.payment.senderPhone }} at ${timeLabel(check.payment.receivedAt)}",
                    "تم التحقق: ${mpesaMoney(currency, check.payment.amount)} من ${check.payment.senderName.ifBlank { check.payment.senderPhone }} في ${timeLabel(check.payment.receivedAt)}"), isError = false)
            is MpesaCheck.NotFound -> FeedbackBanner(
                Lang.t("${check.code} was not received on this phone from M-Pesa. Don't release goods until it shows here.", "لم يصل ${check.code} من إم-بيسا إلى هذا الهاتف. لا تسلّم البضاعة حتى يظهر هنا."), isError = true)
            null -> {}
        }
    }
}

@Composable
private fun TotalCard(period: MpesaPeriod, totals: com.minimart.pos.ui.viewmodel.MpesaTotals?, currency: String, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(DT.Surface)
            .border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp)
    ) {
        Text(period.label, color = DT.SubText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(mpesaMoney(currency, totals?.amount ?: 0.0), color = DT.Green, fontWeight = FontWeight.ExtraBold,
            fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val n = totals?.count ?: 0
        Text(ArabicCount.t(n, "payment", "payments", "لا دفعات", "دفعة واحدة", "دفعتان", "دفعات", "دفعة"), color = DT.SubText, fontSize = 11.sp)
    }
}

@Composable
private fun PaymentRow(p: MpesaPayment, currency: String, claimed: Boolean) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface)
            .border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(DT.Green.copy(0.15f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.CallReceived, null, tint = DT.Green, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.senderName.ifBlank { p.senderPhone.ifBlank { Lang.t("Unknown sender", "مرسل غير معروف") } }, color = DT.OnSurface,
                fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(p.code, p.senderPhone.takeIf { it.isNotBlank() && p.senderName.isNotBlank() }).filterNotNull().joinToString(" • "),
                color = DT.SubText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val confirmed = com.minimart.pos.util.PaymentSource.isConfirmed(p.source)
            Text(
                if (confirmed) Lang.t("Confirmed by Safaricom", "مؤكدة من سفاري كوم") else Lang.t("From SMS only, not confirmed", "من رسالة نصية فقط، غير مؤكدة"),
                color = if (confirmed) DT.Green else DT.Amber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
            )
            Text(timeLabel(p.receivedAt) + if (claimed) Lang.t("  •  matched to a sale", "  •  مطابقة لعملية بيع") else Lang.t("  •  not matched to a sale", "  •  غير مطابقة لعملية بيع"),
                color = if (claimed) DT.SubText else DT.Amber, fontSize = 11.sp)
        }
        Spacer(Modifier.width(8.dp))
        Text(mpesaMoney(currency, p.amount), color = DT.Green, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

private fun timeLabel(ms: Long): String = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(ms))

private fun cents(currency: String, c: Long) = mpesaMoney(currency, c / 100.0)

/** What Safaricom has paid out, and what is still waiting there, so a missing payout shows up. */
@Composable
private fun PayoutCard(s: com.minimart.pos.util.SettlementSummary?, currency: String, periodLabel: String, canManage: Boolean, onRecord: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface)
            .border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(Lang.t("Payouts from Safaricom", "تحويلات سفاري كوم"), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        if (s == null) { ReconNote(Lang.t("Loading…", "جارٍ التحميل…")); return@Column }
        ReconLine(Lang.t("Still waiting at Safaricom", "ما زال لدى سفاري كوم"), cents(currency, s.waitingCents))
        ReconLine(Lang.t("Paid out ($periodLabel, ${s.count})", "مدفوع ($periodLabel، ${s.count})"), cents(currency, s.grossCents))
        ReconLine(Lang.t("Charges kept", "الرسوم المخصومة"), cents(currency, s.feeCents))
        ReconLine(Lang.t("Received after charges", "المستلم بعد الرسوم"), cents(currency, s.netCents))
        ReconNote(Lang.t("Compare \"still waiting\" with your M-Pesa till or paybill balance. A difference means a payout or a sale is missing.",
            "قارن \"ما زال لدى سفاري كوم\" برصيد حسابك في إم-بيسا. الفرق يعني أن تحويلاً أو عملية بيع مفقودة."))
        if (canManage) TextButton(onClick = onRecord) { Text(Lang.t("Record a payout", "تسجيل تحويل"), color = DT.Teal) }
    }
}

/**
 * Checks the payments this phone recorded against the statement downloaded from Safaricom. A payment the app believes
 * but Safaricom never reported is the one to worry about: an SMS can be faked, the statement cannot.
 */
@Composable
private fun StatementCard(ui: StatementCheckUi?, currency: String, onPick: () -> Unit, onClear: () -> Unit, onConfirm: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface)
            .border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(Lang.t("Check against the Safaricom statement", "مطابقة كشف حساب سفاري كوم"), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        if (ui == null) ReconNote(Lang.t("Download your statement from M-Pesa (CSV), pick the file here, and every payment is matched by its code. Nothing leaves this phone.",
            "نزّل كشف حسابك من إم-بيسا (CSV) واختر الملف هنا، وستُطابَق كل دفعة برمزها. لا يغادر شيء هذا الهاتف."))
        ui?.error?.let { Text(it, color = DT.Red, fontSize = 12.sp) }
        ui?.comparison?.let { c ->
            ReconLine(Lang.t("Matched", "مطابق"), "${c.matched} · ${cents(currency, c.matchedCents)}")
            if (c.clean) Text(Lang.t("Every payment on the statement is in the app, and nothing extra is in the app.", "كل دفعة في الكشف موجودة في التطبيق، ولا يوجد زائد في التطبيق."), color = DT.Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (c.toConfirm.isNotEmpty()) {
                ReconNote(Lang.t("${c.toConfirm.size} of these are still only a text message. Safaricom's own statement shows them, so they can be marked as confirmed.", "${c.toConfirm.size} منها ما زالت رسالة نصية فقط. كشف سفاري كوم يُظهرها، فيمكن تأكيدها."))
                TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Mark ${c.toConfirm.size} as confirmed", "تأكيد ${c.toConfirm.size}"), color = DT.Teal, fontWeight = FontWeight.Bold) }
            }
            if (c.notOnStatement.isNotEmpty()) {
                Text(Lang.t("In the app but NOT on the statement (${c.notOnStatement.size})", "في التطبيق وليس في الكشف (${c.notOnStatement.size})"), color = DT.Red, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                c.notOnStatement.take(8).forEach { ReconLine(it.code, cents(currency, it.cents)) }
                ReconNote(Lang.t("Safaricom never reported these. Do not hand over goods for them until you have seen the money.", "لم تبلّغ سفاري كوم عن هذه. لا تسلّم بضاعة مقابلها قبل رؤية المال."))
            }
            if (c.amountDiffers.isNotEmpty()) {
                Text(Lang.t("Different amount (${c.amountDiffers.size})", "مبلغ مختلف (${c.amountDiffers.size})"), color = DT.Amber, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                c.amountDiffers.take(8).forEach { (st, app) -> ReconLine(st.code, Lang.t("statement ${cents(currency, st.paidInCents)}, app ${cents(currency, app.cents)}", "الكشف ${cents(currency, st.paidInCents)}، التطبيق ${cents(currency, app.cents)}")) }
            }
            if (c.missingFromApp.isNotEmpty()) {
                Text(Lang.t("On the statement but not in the app (${c.missingFromApp.size})", "في الكشف وليس في التطبيق (${c.missingFromApp.size})"), color = DT.Amber, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                c.missingFromApp.take(8).forEach { ReconLine(it.code, cents(currency, it.paidInCents)) }
                ReconNote(Lang.t("Money you received that this phone never saw (an SMS that did not arrive, or a payment to another phone).", "أموال استلمتها ولم يرها هذا الهاتف (رسالة لم تصل، أو دفعة إلى هاتف آخر)."))
            }
            if (!c.coverageKnown) ReconNote(Lang.t("The statement has no readable dates, so payments only the app has could not be checked.", "كشف الحساب بلا تواريخ مقروءة، لذا لم يمكن فحص الدفعات الموجودة في التطبيق فقط."))
        }
        if ((ui?.skipped ?: 0) > 0) ReconNote(Lang.t("${ui?.skipped} lines were skipped (failed payments or unreadable rows).", "تم تخطي ${ui?.skipped} سطر (دفعات فاشلة أو صفوف غير مقروءة)."))
        Row {
            TextButton(onClick = onPick, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Pick the statement file", "اختر ملف الكشف"), color = DT.Teal) }
            if (ui != null) TextButton(onClick = onClear, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Clear", "مسح"), color = DT.SubText) }
        }
    }
}

@Composable
private fun PayoutDialog(error: String?, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var gross by remember { mutableStateOf("") }
    var fee by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(Lang.t("Record a payout", "تسجيل تحويل"), color = DT.OnSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(gross, { gross = it }, singleLine = true, label = { Text(Lang.t("Amount paid out", "المبلغ المحوَّل")) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                OutlinedTextField(fee, { fee = it }, singleLine = true, label = { Text(Lang.t("Charges (if any)", "الرسوم (إن وجدت)")) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                OutlinedTextField(note, { note = it }, singleLine = true, label = { Text(Lang.t("Note (optional)", "ملاحظة (اختياري)")) })
                if (error != null) Text(error, color = DT.Red, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(gross, fee, note) }) { Text(Lang.t("Save", "حفظ"), color = DT.Teal) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(Lang.t("Cancel", "إلغاء"), color = DT.SubText) } },
        containerColor = DT.Surface
    )
}

/** Refunds done in the app only reverse the books. These customers still have to be sent their M-Pesa money back. */
@Composable
private fun RefundCard(list: List<com.minimart.pos.util.RefundCandidate>, currency: String, canManage: Boolean, onSent: (com.minimart.pos.util.RefundCandidate) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface)
            .border(1.dp, DT.Amber.copy(0.5f), RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(Lang.t("M-Pesa refunds to send (${cents(currency, com.minimart.pos.util.MpesaRefunds.owedCents(list))})", "مبالغ إم-بيسا المستردة للإرسال (${cents(currency, com.minimart.pos.util.MpesaRefunds.owedCents(list))})"),
            color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        ReconNote(Lang.t("These sales were refunded or voided in the app, but the customer's M-Pesa money has not been marked as sent back.",
            "أُلغيت هذه المبيعات أو أُعيدت في التطبيق، لكن لم يُسجَّل إرجاع مال العميل عبر إم-بيسا."))
        list.take(10).forEach { r ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ReconLine("${r.receipt} · ${if (r.voided) Lang.t("voided", "ملغاة") else Lang.t("refunded", "مستردة")}", cents(currency, r.mpesaCents)) }
                if (canManage) TextButton(onClick = { onSent(r) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Mark sent", "تم الإرسال"), color = DT.Teal) }
            }
        }
        if (list.size > 10) ReconNote(Lang.t("+${list.size - 10} more", "+${list.size - 10} أخرى"))
    }
}

@Composable
private fun RefundDialog(r: com.minimart.pos.util.RefundCandidate, currency: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = DT.Surface,
        title = { Text(Lang.t("Refund for ${r.receipt}", "استرداد ${r.receipt}"), color = DT.OnSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(Lang.t("Confirm ${cents(currency, r.mpesaCents)} was sent back to the customer.", "أكّد أن ${cents(currency, r.mpesaCents)} أُعيد إلى العميل."), color = DT.SubText, fontSize = 13.sp)
                OutlinedTextField(note, { note = it.take(40) }, singleLine = true, label = { Text(Lang.t("M-Pesa code or note (optional)", "رمز إم-بيسا أو ملاحظة (اختياري)")) })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(note) }) { Text(Lang.t("Sent", "تم"), color = DT.Teal) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(Lang.t("Cancel", "إلغاء"), color = DT.SubText) } }
    )
}

package com.minimart.pos.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minimart.pos.data.entity.Product
import com.minimart.pos.data.entity.StockCount
import com.minimart.pos.data.entity.StockCountLine
import com.minimart.pos.ui.components.Text
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.StockControlViewModel
import com.minimart.pos.ui.viewmodel.StockInsightsState
import com.minimart.pos.util.CountFlag
import com.minimart.pos.util.CountLine
import com.minimart.pos.util.Lang
import com.minimart.pos.util.LossEntry
import com.minimart.pos.util.LossReason
import com.minimart.pos.util.Money
import com.minimart.pos.util.MovementLedger
import com.minimart.pos.util.ProductRecon
import com.minimart.pos.util.ReconStatus
import com.minimart.pos.util.StockFlag
import com.minimart.pos.util.StockInsight
import com.minimart.pos.util.StockIntelligence
import com.minimart.pos.util.StockLossRules
import com.minimart.pos.util.StockRisk
import com.minimart.pos.util.StockTakeRules
import com.minimart.pos.util.SupplierPrices
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ControlTab(private val en: String, private val ar: String) {
    OVERVIEW("Overview", "نظرة عامة"), COUNTS("Stock take", "الجرد"), LOSSES("Losses", "الخسائر"),
    RECONCILE("Reconcile", "المطابقة"), MOVEMENTS("Movements", "الحركات"), PRICES("Supplier prices", "أسعار الموردين");
    val label: String get() = Lang.t(en, ar)
}

private fun fmt(m: Money) = String.format(Locale.US, "%,.2f", m.toDouble())
private fun qty(d: Double): String = if (Math.abs(d - Math.rint(d)) < 1e-9) String.format(Locale.US, "%,.0f", d) else String.format(Locale.US, "%,.3f", d).trimEnd('0').trimEnd('.')
private fun signed(d: Double): String = (if (d > 0) "+" else "") + qty(d)
private fun day(ms: Long): String = if (ms <= 0L) "-" else SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(ms))

/**
 * Stock control in one place: the inventory dashboard, stock takes with approval, losses, reconciliation of stock
 * that does not add up, and what each supplier charged over time. Counting and recording losses are open to all
 * staff; approving and reviewing need an owner or manager ([canReview]).
 */
@Composable
fun StockControlScreen(onBack: () -> Unit, userName: String, canReview: Boolean, vm: StockControlViewModel = hiltViewModel()) {
    LaunchedEffect(userName, canReview) { vm.setActor(userName, canReview) }
    val msg by vm.message.collectAsStateWithLifecycle()
    val selectedId by vm.selectedId.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(ControlTab.OVERVIEW) }
    val inCount = tab == ControlTab.COUNTS && selectedId != null
    BackHandler(enabled = inCount) { vm.open(null) }
    LaunchedEffect(msg) { if (msg != null) { kotlinx.coroutines.delay(5000); vm.clearMessage() } }

    Column(Modifier.fillMaxSize().background(DT.Bg)) {
        GradientHeader(
            title = Lang.t("Stock control", "التحكم بالمخزون"),
            subtitle = if (inCount) Lang.t("Stock take", "الجرد") else tab.label,
            onBack = { if (inCount) vm.open(null) else onBack() },
            actions = { HeaderPillButton(Lang.t("Refresh", "تحديث"), Icons.Default.Refresh) { vm.refresh(); vm.loadExpired(); vm.loadMovements() } }
        )
        FeedbackBanner(msg?.text, msg?.error ?: false, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        if (!inCount) LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ControlTab.values().toList()) { t -> TabChip(t.label, t == tab) { tab = t } }
        }
        when {
            inCount -> CountDetail(vm, canReview)
            tab == ControlTab.OVERVIEW -> OverviewTab(vm)
            tab == ControlTab.COUNTS -> CountsTab(vm)
            tab == ControlTab.LOSSES -> LossesTab(vm, canReview)
            tab == ControlTab.RECONCILE -> ReconcileTab(vm)
            tab == ControlTab.MOVEMENTS -> MovementsTab(vm)
            else -> PricesTab(vm)
        }
    }
}

// ── building blocks ─────────────────────────────────────────────────────────

@Composable
private fun TabChip(label: String, picked: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(20.dp))
            .background(if (picked) DT.Teal else DT.Surface)
            .border(1.dp, if (picked) DT.Teal else DT.Border, RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) { Text(label, color = if (picked) Color.White else DT.SubText, fontSize = 13.sp, fontWeight = if (picked) FontWeight.Bold else FontWeight.Normal) }
}

@Composable
private fun Tile(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = DT.SubText, fontSize = 11.sp)
        Text(value, color = color, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun Hint(text: String) = Text(text, color = DT.SubText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 2.dp))

@Composable private fun Heading(text: String) = Text(text, color = DT.OnSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))

@Composable private fun Note(text: String, color: Color = DT.Amber) =
    Text(text, color = color, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DT.Surface).padding(12.dp))

@Composable private fun Empty(text: String) = Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
    Text(text, color = DT.SubText, fontSize = 13.sp, textAlign = TextAlign.Center)
}

@Composable
private fun RowCard(onClick: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
    val base = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(16.dp))
    Row(
        (if (onClick != null) base.clickable(role = Role.Button, onClick = onClick) else base).heightIn(min = 48.dp).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, content = content
    )
}

@Composable
private fun ActionButton(label: String, color: Color, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White, disabledContainerColor = color.copy(0.35f), disabledContentColor = Color.White.copy(0.7f))
    ) { Text(label, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
}

@Composable
private fun QtyField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.filter { c -> c.isDigit() || c == '.' }.take(12)) },
        label = { Text(label, color = DT.SubText, fontSize = 12.sp) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = dColors()
    )
}

@Composable
private fun Dialog(title: String, confirm: String, enabled: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = DT.Surface,
        title = { Text(title, color = DT.OnSurface, fontWeight = FontWeight.Bold) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content) },
        confirmButton = { TextButton(onClick = onConfirm, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text(confirm, color = if (enabled) DT.Teal else DT.SubText, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Cancel", "إلغاء"), color = DT.SubText) } }
    )
}

/** Search box plus the first few matches; picking one calls [onPick]. */
@Composable
private fun ProductPicker(vm: StockControlViewModel, picked: Product?, onPick: (Product) -> Unit) {
    val list by vm.products.collectAsStateWithLifecycle()
    var q by rememberSaveable { mutableStateOf("") }
    if (picked != null) {
        RowCard(onClick = { onPick(picked) }) {
            Text(picked.name, color = DT.OnSurface, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Lang.t("Change", "تغيير"), color = DT.Teal, fontSize = 12.sp)
        }
        return
    }
    OutlinedTextField(
        value = q, onValueChange = { q = it; vm.search(it) }, singleLine = true,
        label = { Text(Lang.t("Find a product", "ابحث عن منتج"), color = DT.SubText, fontSize = 12.sp) },
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = dColors()
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        list.take(6).forEach { p ->
            RowCard(onClick = { onPick(p) }) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, color = DT.OnSurface, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Lang.t("In stock: ${qty(if (p.isWeighed) p.stockKg else p.stock.toDouble())}", "في المخزون: ${qty(if (p.isWeighed) p.stockKg else p.stock.toDouble())}"), color = DT.SubText, fontSize = 11.sp)
                }
            }
        }
    }
}

private fun flagLabel(f: StockFlag) = when (f) {
    StockFlag.OUT_WITH_DEMAND -> Lang.t("Out of stock, selling", "نفد وهو يُباع")
    StockFlag.LOW -> Lang.t("Running low", "على وشك النفاد")
    StockFlag.DEAD -> Lang.t("Dead stock", "مخزون راكد")
    StockFlag.SLOW -> Lang.t("Slow", "بطيء")
    StockFlag.OVERSTOCK -> Lang.t("Too much", "فائض")
    StockFlag.EXPIRED -> Lang.t("Expired", "منتهي الصلاحية")
    StockFlag.EXPIRING -> Lang.t("Expiring soon", "ينتهي قريبًا")
}

// ── overview ────────────────────────────────────────────────────────────────

@Composable
private fun OverviewTab(vm: StockControlViewModel) {
    val ui by vm.insights.collectAsStateWithLifecycle()
    val s = ui.summary
    if (ui.loading || s == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DT.Teal) }; return }
    val c = ui.currency
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile(Lang.t("Stock value (cost)", "قيمة المخزون (بالتكلفة)"), "$c ${fmt(s.stockValue)}", DT.OnSurface, Modifier.weight(1f))
                    Tile(Lang.t("To reorder", "لإعادة الطلب"), "$c ${fmt(s.reorderValue)}", DT.TealLight, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile(Lang.t("Dead stock", "مخزون راكد"), "$c ${fmt(s.deadValue)}", if (s.deadCount > 0) DT.Red else DT.Green, Modifier.weight(1f))
                    Tile(Lang.t("Turnover per year", "دوران المخزون سنويًا"), s.turnover?.let { String.format(Locale.US, "%.1f×", it) } ?: "-", DT.OnSurface, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile(Lang.t("Days of stock", "أيام المخزون"), s.daysOfInventory?.let { String.format(Locale.US, "%.0f", it) } ?: "-", DT.OnSurface, Modifier.weight(1f))
                    Tile(Lang.t("Expired + expiring", "منتهي + ينتهي قريبًا"), "$c ${fmt(s.expiredValue + s.expiringValue)}", if (s.expiredValue.isPositive()) DT.Red else DT.OnSurface, Modifier.weight(1f))
                }
            }
        }
        if (s.outWithDemand > 0) item {
            Note(Lang.t("${s.outWithDemand} products are out of stock but selling. About $c ${fmt(s.dailySalesAtRisk)} of sales a day is at risk.",
                "${s.outWithDemand} منتجات نفدت وهي تُباع. حوالي $c ${fmt(s.dailySalesAtRisk)} من المبيعات يوميًا معرّضة للخسارة."), DT.Red)
        }
        val risky = StockIntelligence.atRisk(ui.insights).take(15)
        item { Heading(Lang.t("Needs attention", "يحتاج انتباهًا")) }
        if (risky.isEmpty()) item { Empty(Lang.t("Nothing is at risk right now", "لا شيء معرّض للخطر الآن")) }
        items(risky, key = { "r" + it.facts.productId }) { InsightRow(it, c) }
        val dead = StockIntelligence.deadStock(ui.insights).take(10)
        if (dead.isNotEmpty()) {
            item { Heading(Lang.t("Dead stock: money sitting on the shelf", "مخزون راكد: مال على الرف")) }
            item { Hint(Lang.t("Not sold for ${StockIntelligence.DEAD_DAYS} days or more. Consider a discount or a bundle.", "لم يُبع منذ ${StockIntelligence.DEAD_DAYS} يومًا أو أكثر. فكّر في خصم أو عرض.")) }
            items(dead, key = { "d" + it.facts.productId }) { InsightRow(it, c) }
        }
        val reorder = StockIntelligence.reorderList(ui.insights).take(15)
        if (reorder.isNotEmpty()) {
            item { Heading(Lang.t("Reorder list", "قائمة إعادة الطلب")) }
            items(reorder, key = { "o" + it.facts.productId }) { i ->
                RowCard {
                    Column(Modifier.weight(1f)) {
                        Text(i.facts.name, color = DT.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Lang.t("Order ${i.reorderQty} • in stock ${qty(i.facts.stock)}", "اطلب ${i.reorderQty} • في المخزون ${qty(i.facts.stock)}"), color = DT.SubText, fontSize = 11.sp)
                    }
                    Text("$c ${fmt(i.reorderValue)}", color = DT.TealLight, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun InsightRow(i: StockInsight, currency: String) {
    val color = when (i.risk) { StockRisk.HIGH -> DT.Red; StockRisk.MEDIUM -> DT.Amber; StockRisk.LOW -> DT.Green }
    RowCard {
        Column(Modifier.weight(1f)) {
            Text(i.facts.name, color = DT.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(i.flags.joinToString(" • ") { flagLabel(it) }, color = color, fontSize = 11.sp)
            val cover = i.daysCover?.let { Lang.t("${String.format(Locale.US, "%.0f", it)} days of stock", "مخزون ${String.format(Locale.US, "%.0f", it)} يومًا") }
            val since = i.daysSinceSale?.let { Lang.t("last sold $it days ago", "آخر بيع قبل $it يومًا") } ?: Lang.t("never sold", "لم يُبع قط")
            Text(listOfNotNull(cover, since).joinToString(" • "), color = DT.SubText, fontSize = 11.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("$currency ${fmt(i.stockValue)}", color = DT.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(qty(i.facts.stock), color = DT.SubText, fontSize = 11.sp)
        }
    }
}

// ── stock takes ─────────────────────────────────────────────────────────────

private fun statusLabel(s: String) = when (s) {
    StockCount.Status.OPEN -> Lang.t("Counting", "قيد العدّ")
    StockCount.Status.SUBMITTED -> Lang.t("Waiting for approval", "بانتظار الموافقة")
    StockCount.Status.APPROVED -> Lang.t("Approved", "معتمد")
    StockCount.Status.REJECTED -> Lang.t("Rejected", "مرفوض")
    else -> Lang.t("Cancelled", "ملغى")
}

private fun statusColor(s: String) = when (s) {
    StockCount.Status.OPEN -> DT.TealLight
    StockCount.Status.SUBMITTED -> DT.Amber
    StockCount.Status.APPROVED -> DT.Green
    StockCount.Status.REJECTED -> DT.Red
    else -> DT.SubText
}

@Composable
private fun CountsTab(vm: StockControlViewModel) {
    val counts by vm.counts.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item { ActionButton(Lang.t("Start a new count", "ابدأ جردًا جديدًا"), DT.Teal, modifier = Modifier.fillMaxWidth()) { naming = true } }
        item { Hint(Lang.t("Count what is on the shelf. Stock only changes after an owner or manager approves the count.", "عُدّ ما على الرف. لا يتغير المخزون إلا بعد موافقة المالك أو المدير.")) }
        if (counts.isEmpty()) item { Empty(Lang.t("No stock takes yet", "لا توجد جرود بعد")) }
        items(counts, key = { it.id }) { c ->
            RowCard(onClick = { vm.open(c.id) }) {
                Column(Modifier.weight(1f)) {
                    Text(c.name, color = DT.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${day(c.createdAt)} • ${c.createdBy}", color = DT.SubText, fontSize = 11.sp)
                }
                Text(statusLabel(c.status), color = statusColor(c.status), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    if (naming) {
        var name by rememberSaveable { mutableStateOf("") }
        Dialog(Lang.t("Name this count", "سمِّ هذا الجرد"), Lang.t("Start", "ابدأ"), name.isNotBlank(), { vm.startCount(name); naming = false }, { naming = false }) {
            OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true,
                label = { Text(Lang.t("For example: Shelf A", "مثال: الرف أ"), color = DT.SubText, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = dColors())
        }
    }
}

@Composable
private fun CountDetail(vm: StockControlViewModel, canReview: Boolean) {
    val count by vm.selectedCount.collectAsStateWithLifecycle()
    val lines by vm.lines.collectAsStateWithLifecycle()
    val c = count
    if (c == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DT.Teal) }; return }
    var counting by remember { mutableStateOf<Product?>(null) }
    var pickingNew by remember { mutableStateOf(false) }
    var deciding by remember { mutableStateOf<String?>(null) }   // "reject" or "recount"
    val open = c.status == StockCount.Status.OPEN
    val shown = open.not()
    val rules = lines.map { CountLine(it.productName, it.expected, it.counted, it.unitCost, it.weighed) }
    val summary = StockTakeRules.summarize(rules)

    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            RowCard {
                Column(Modifier.weight(1f)) {
                    Text(c.name, color = DT.OnSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("${day(c.createdAt)} • ${c.createdBy}", color = DT.SubText, fontSize = 11.sp)
                    if (c.note.isNotBlank()) Text(c.note, color = DT.Amber, fontSize = 12.sp)
                }
                Text(statusLabel(c.status), color = statusColor(c.status), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (lines.isNotEmpty()) item {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            TextButton(onClick = { vm.exportCount(ctx) { f -> com.minimart.pos.util.AccountingFiles.share(ctx, listOf(f), c.name) } }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(Lang.t("Share count sheet (CSV)", "مشاركة ورقة الجرد (CSV)"), color = DT.Teal, fontWeight = FontWeight.Bold)
            }
        }
        if (shown && lines.isNotEmpty()) item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(Lang.t("Short", "نقص"), "${summary.short} • ${fmt(summary.shortValue)}", if (summary.short > 0) DT.Red else DT.Green, Modifier.weight(1f))
                Tile(Lang.t("Over", "زيادة"), "${summary.over} • ${fmt(summary.overValue)}", DT.OnSurface, Modifier.weight(1f))
                Tile(Lang.t("Net (cost)", "الصافي (بالتكلفة)"), fmt(summary.net), if (summary.net.isNegative()) DT.Red else DT.Green, Modifier.weight(1f))
            }
        }
        if (open) {
            item { Hint(Lang.t("Blind count: what the books say is hidden until the count is sent.", "عدّ أعمى: ما تقوله السجلات مخفي حتى يُرسل الجرد.")) }
            item { ActionButton(Lang.t("Count a product", "عُدّ منتجًا"), DT.Teal, modifier = Modifier.fillMaxWidth()) { pickingNew = true } }
        }
        if (lines.isEmpty()) item { Empty(Lang.t("Nothing counted yet", "لم يُعدّ شيء بعد")) }
        items(lines, key = { it.id }) { l -> CountLineRow(l, showBooks = shown, canRemove = open, onRemove = { vm.removeLine(l.id) }) }

        item {
            when (c.status) {
                StockCount.Status.OPEN -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    ActionButton(Lang.t("Send for approval", "أرسل للموافقة"), DT.Teal, lines.isNotEmpty(), Modifier.weight(1f)) { vm.submit() }
                    OutlinedButton(onClick = { vm.cancel() }, modifier = Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) { Text(Lang.t("Cancel count", "إلغاء الجرد"), color = DT.SubText, fontSize = 13.sp) }
                }
                StockCount.Status.SUBMITTED -> if (canReview) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton(Lang.t("Approve and update stock", "اعتمد وحدّث المخزون"), DT.Green, modifier = Modifier.fillMaxWidth()) { vm.approve() }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ActionButton(Lang.t("Ask for recount", "اطلب إعادة العدّ"), DT.Amber, modifier = Modifier.weight(1f)) { deciding = "recount" }
                        ActionButton(Lang.t("Reject", "ارفض"), DT.Red, modifier = Modifier.weight(1f)) { deciding = "reject" }
                    }
                } else Note(Lang.t("Waiting for an owner or manager to approve.", "بانتظار موافقة المالك أو المدير."), DT.SubText)
                else -> {}
            }
        }
    }

    if (pickingNew) {
        Dialog(Lang.t("Which product?", "أي منتج؟"), Lang.t("Close", "إغلاق"), true, { pickingNew = false }, { pickingNew = false }) {
            ProductPicker(vm, null) { pickingNew = false; counting = it }
        }
    }
    counting?.let { p ->
        var text by rememberSaveable(p.id) { mutableStateOf("") }
        val packs by produceState(emptyList<com.minimart.pos.util.PackSize>(), p.id) { value = vm.packsFor(p.id, p.isWeighed) }
        if (packs.isEmpty()) {
            Dialog(p.name, Lang.t("Save", "حفظ"), text.isNotBlank(), { vm.countProduct(p.id, text) { counting = null } }, { counting = null }) {
                QtyField(text, { text = it }, if (p.isWeighed) Lang.t("Kilograms counted", "الكيلوغرامات المعدودة") else Lang.t("Number counted", "العدد المعدود"))
            }
        } else {
            // Count the way stock is delivered: cartons, dozens, then loose units. The total is worked out in whole units.
            val typed = remember(p.id) { mutableStateMapOf<Int, String>() }
            var loose by rememberSaveable(p.id) { mutableStateOf("") }
            val entries = packs.map { com.minimart.pos.util.PackEntry(it.code, it.factor, typed[it.factor].orEmpty()) }
            val total = com.minimart.pos.util.PackCount.toBase(entries, loose)
            Dialog(p.name, Lang.t("Save", "حفظ"), total != null, { vm.countProduct(p.id, total.toString()) { counting = null } }, { counting = null }) {
                packs.forEach { pk ->
                    OutlinedTextField(
                        value = typed[pk.factor].orEmpty(), onValueChange = { typed[pk.factor] = it.filter { c -> c.isDigit() }.take(7) },
                        label = { Text("${pk.code} (${pk.factor})", color = DT.SubText, fontSize = 12.sp) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = dColors()
                    )
                }
                OutlinedTextField(
                    value = loose, onValueChange = { loose = it.filter { c -> c.isDigit() }.take(7) },
                    label = { Text(Lang.t("Loose units", "وحدات منفردة"), color = DT.SubText, fontSize = 12.sp) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = dColors()
                )
                Text(Lang.t("Total: ${total ?: 0} units", "الإجمالي: ${total ?: 0} وحدة"), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
    deciding?.let { kind ->
        var note by rememberSaveable { mutableStateOf("") }
        val recount = kind == "recount"
        Dialog(if (recount) Lang.t("Ask for a recount", "طلب إعادة العدّ") else Lang.t("Reject this count", "رفض هذا الجرد"),
            Lang.t("Confirm", "تأكيد"), note.isNotBlank(), { if (recount) vm.reopen(note) else vm.reject(note); deciding = null }, { deciding = null }) {
            OutlinedTextField(value = note, onValueChange = { note = it.take(200) },
                label = { Text(Lang.t("Reason", "السبب"), color = DT.SubText, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = dColors())
        }
    }
}

@Composable
private fun CountLineRow(l: StockCountLine, showBooks: Boolean, canRemove: Boolean, onRemove: () -> Unit) {
    val line = CountLine(l.productName, l.expected, l.counted, l.unitCost, l.weighed)
    val flag = if (showBooks) StockTakeRules.flag(line) else null
    RowCard {
        Column(Modifier.weight(1f)) {
            Text(l.productName, color = DT.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (showBooks) Text(Lang.t("Books ${qty(l.expected)} • counted ${qty(l.counted)}", "السجلات ${qty(l.expected)} • المعدود ${qty(l.counted)}"), color = DT.SubText, fontSize = 11.sp)
            else Text(Lang.t("Counted ${qty(l.counted)}", "المعدود ${qty(l.counted)}"), color = DT.SubText, fontSize = 11.sp)
            if (flag != null) Text(
                if (flag == CountFlag.LARGE_SHORTAGE) Lang.t("Large shortage: check again", "نقص كبير: تحقق مجددًا") else Lang.t("Large surplus: check again", "زيادة كبيرة: تحقق مجددًا"),
                color = DT.Amber, fontSize = 11.sp)
        }
        if (showBooks && !line.matches) Column(horizontalAlignment = Alignment.End) {
            Text(signed(line.difference), color = if (line.difference < 0) DT.Red else DT.Green, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(fmt(line.value), color = DT.SubText, fontSize = 11.sp)
        }
        if (canRemove) IconButtonBox(Lang.t("Remove this count", "احذف هذا العدّ"), onRemove)
    }
}

@Composable
private fun IconButtonBox(label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(Icons.Default.Close, label, tint = DT.SubText, modifier = Modifier.size(20.dp))
    }
}

// ── losses ──────────────────────────────────────────────────────────────────

private fun reasonLabel(r: LossReason) = when (r) {
    LossReason.EXPIRED -> Lang.t("Expired", "منتهي الصلاحية")
    LossReason.DAMAGED -> Lang.t("Damaged", "تالف")
    LossReason.THEFT -> Lang.t("Theft", "سرقة")
    LossReason.WASTAGE -> Lang.t("Wastage", "هدر")
    LossReason.MISSING -> Lang.t("Missing", "مفقود")
}

@Composable
private fun LossesTab(vm: StockControlViewModel, canReview: Boolean) {
    val losses by vm.losses.collectAsStateWithLifecycle()
    val expired by vm.expired.collectAsStateWithLifecycle()
    val ui by vm.insights.collectAsStateWithLifecycle()
    var recording by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.loadExpired() }
    val entries = losses.mapNotNull { l -> LossReason.from(l.reason)?.let { LossEntry(l.productName, it, l.quantity, Money.fromDouble(l.costValue), l.at, l.reviewed) } }
    val sum = StockLossRules.summarize(entries)
    val c = ui.currency

    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        item { ActionButton(Lang.t("Record a loss", "سجّل خسارة"), DT.Teal, modifier = Modifier.fillMaxWidth()) { recording = true } }
        if (expired.isNotEmpty()) item {
            val total = expired.sumOf { it.value }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface).border(1.dp, DT.Red.copy(0.5f), RoundedCornerShape(16.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(Lang.t("${expired.size} products have expired stock worth about $c ${fmt(Money.fromDouble(total))}", "${expired.size} منتجات لديها مخزون منتهي بقيمة $c ${fmt(Money.fromDouble(total))} تقريبًا"), color = DT.Red, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(expired.take(5).joinToString(", ") { "${it.productName} (${qty(it.quantity)})" }, color = DT.SubText, fontSize = 11.sp)
                ActionButton(Lang.t("Write off all expired", "اشطب كل المنتهي"), DT.Red, modifier = Modifier.fillMaxWidth()) { vm.writeOffExpired() }
            }
        }
        item { Heading(Lang.t("Last 30 days", "آخر 30 يومًا")) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(Lang.t("Lost (at cost)", "الخسائر (بالتكلفة)"), "$c ${fmt(sum.total)}", if (sum.total.isPositive()) DT.Red else DT.Green, Modifier.weight(1f))
                Tile(Lang.t("To review", "للمراجعة"), "${sum.unreviewed}", if (sum.unreviewed > 0) DT.Amber else DT.Green, Modifier.weight(1f))
            }
        }
        if (sum.byReason.isNotEmpty()) item {
            Text(sum.byReason.entries.joinToString(" • ") { "${reasonLabel(it.key)} ${fmt(it.value)}" }, color = DT.SubText, fontSize = 12.sp)
        }
        if (canReview && sum.unreviewed > 0) item { ActionButton(Lang.t("Mark all as reviewed", "علّم الكل كمراجَع"), DT.Green, modifier = Modifier.fillMaxWidth()) { vm.reviewAllLosses() } }
        if (losses.isEmpty()) item { Empty(Lang.t("No losses recorded", "لا خسائر مسجلة")) }
        items(losses, key = { it.id }) { l ->
            val r = LossReason.from(l.reason)
            RowCard {
                Column(Modifier.weight(1f)) {
                    Text(l.productName, color = DT.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${r?.let { reasonLabel(it) } ?: l.reason} • ${qty(l.quantity)} • ${day(l.at)} • ${l.recordedBy}", color = DT.SubText, fontSize = 11.sp)
                    if (l.note.isNotBlank()) Text(l.note, color = DT.SubText, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("$c ${fmt(Money.fromDouble(l.costValue))}", color = DT.Red, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    if (l.reviewed) Text(Lang.t("Reviewed", "روجع"), color = DT.Green, fontSize = 11.sp)
                    else if (canReview) TextButton(onClick = { vm.reviewLoss(l.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Review", "راجع"), color = DT.Teal, fontSize = 12.sp) }
                    else Text(Lang.t("Not reviewed", "لم يُراجع"), color = DT.Amber, fontSize = 11.sp)
                }
            }
        }
    }

    if (recording) {
        var product by remember { mutableStateOf<Product?>(null) }
        var reason by rememberSaveable { mutableStateOf(LossReason.DAMAGED) }
        var amount by rememberSaveable { mutableStateOf("") }
        var note by rememberSaveable { mutableStateOf("") }
        val ready = product != null && amount.isNotBlank() && (!reason.needsNote || note.trim().length >= 3)
        Dialog(Lang.t("Record a loss", "تسجيل خسارة"), Lang.t("Save", "حفظ"), ready, { vm.recordLoss(product!!.id, amount, reason, note) { recording = false } }, { recording = false }) {
            ProductPicker(vm, product) { product = if (product == null) it else null }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(LossReason.values().toList()) { r -> TabChip(reasonLabel(r), r == reason) { reason = r } } }
            QtyField(amount, { amount = it }, if (product?.isWeighed == true) Lang.t("Kilograms lost", "الكيلوغرامات المفقودة") else Lang.t("How many lost", "الكمية المفقودة"))
            OutlinedTextField(value = note, onValueChange = { note = it.take(200) },
                label = { Text(if (reason.needsNote) Lang.t("What happened (required)", "ماذا حدث (مطلوب)") else Lang.t("Note (optional)", "ملاحظة (اختياري)"), color = DT.SubText, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = dColors())
        }
    }
}

// ── reconciliation ──────────────────────────────────────────────────────────

@Composable
private fun ReconcileTab(vm: StockControlViewModel) {
    val ui by vm.insights.collectAsStateWithLifecycle()
    val s = ui.reconSummary
    if (ui.loading || s == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DT.Teal) }; return }
    val bad = ui.recon.filter { it.status != ReconStatus.OK }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item { Hint(Lang.t("Every stock change is logged with a reason. These products have changes nobody explained, or sales that did not lower stock. History starts from the day this feature was installed.",
            "كل تغيير في المخزون يُسجَّل بسبب. هذه المنتجات فيها تغييرات غير مفسَّرة أو مبيعات لم تخفض المخزون. يبدأ السجل من يوم تثبيت هذه الميزة.")) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(Lang.t("Checked", "تم فحصها"), "${s.products}", DT.OnSurface, Modifier.weight(1f))
                Tile(Lang.t("Add up", "مطابقة"), "${s.ok}", DT.Green, Modifier.weight(1f))
                Tile(Lang.t("Unexplained value", "قيمة غير مفسَّرة"), "${ui.currency} ${fmt(s.unexplainedValue)}", if (s.unexplainedValue.isPositive()) DT.Red else DT.Green, Modifier.weight(1f))
            }
        }
        if (ui.recon.isEmpty()) item { Empty(Lang.t("No stock history yet", "لا يوجد سجل للمخزون بعد")) }
        else if (bad.isEmpty()) item { Empty(Lang.t("Everything adds up", "كل شيء مطابق")) }
        items(bad.take(80), key = { it.productId }) { ReconRow(it, ui.currency) }
    }
}

private fun reasonName(code: String) = when (code) {
    "SALE" -> Lang.t("sales", "مبيعات"); "REFUND" -> Lang.t("refunds", "مرتجعات"); "VOID" -> Lang.t("voids", "إلغاءات")
    "RECEIVE" -> Lang.t("received", "استلام"); "ADJUST" -> Lang.t("adjustments", "تعديلات"); "COUNT" -> Lang.t("counts", "جرد")
    "LOSS_EXPIRED", "LOSS_DAMAGED", "LOSS_THEFT", "LOSS_WASTAGE", "LOSS_MISSING" -> Lang.t("losses", "خسائر")
    "NEW_PRODUCT", "OPENING" -> Lang.t("opening", "افتتاحي"); else -> Lang.t("no reason", "بلا سبب")
}

@Composable
private fun ReconRow(r: ProductRecon, currency: String) {
    RowCard {
        Column(Modifier.weight(1f)) {
            Text(r.name, color = DT.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (r.status == ReconStatus.UNEXPLAINED) Text(Lang.t("${signed(r.unexplained)} changed with no explanation", "${signed(r.unexplained)} تغيّر بلا تفسير"), color = DT.Red, fontSize = 12.sp)
            if (r.salesGap != 0.0 && r.status != ReconStatus.OK) Text(
                if (r.salesGap > 0) Lang.t("${qty(r.salesGap)} sold but stock did not fall", "${qty(r.salesGap)} بيعت ولم ينقص المخزون")
                else Lang.t("${qty(-r.salesGap)} more left stock than was sold", "${qty(-r.salesGap)} خرجت من المخزون أكثر مما بيع"),
                color = DT.Amber, fontSize = 12.sp)
            Text(r.byReason.entries.filter { it.value != 0.0 }.joinToString(" • ") { "${reasonName(it.key)} ${signed(it.value)}" }, color = DT.SubText, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("$currency ${fmt(r.unexplainedValue)}", color = if (r.unexplainedValue.isNegative()) DT.Red else DT.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("${qty(r.opening)} → ${qty(r.current)}", color = DT.SubText, fontSize = 11.sp)
        }
    }
}

// ── movement ledger ─────────────────────────────────────────────────────────

private val MOVEMENT_REASONS = listOf("SALE", "REFUND", "VOID", "RECEIVE", "ADJUST", "COUNT", "LOSS_EXPIRED", "LOSS_DAMAGED", "LOSS_THEFT", "LOSS_WASTAGE", "LOSS_MISSING")

private fun reasonLabel(code: String) = when (code) {
    "LOSS_EXPIRED" -> Lang.t("Expired", "منتهي"); "LOSS_DAMAGED" -> Lang.t("Damaged", "تالف"); "LOSS_THEFT" -> Lang.t("Theft", "سرقة")
    "LOSS_WASTAGE" -> Lang.t("Wastage", "هدر"); "LOSS_MISSING" -> Lang.t("Missing", "مفقود")
    "NEW_PRODUCT", "OPENING" -> Lang.t("Opening", "افتتاحي"); "" -> Lang.t("No reason", "بلا سبب")
    else -> reasonName(code).replaceFirstChar { it.uppercase() }
}

@Composable
private fun MovementsTab(vm: StockControlViewModel) {
    val days by vm.movementDays.collectAsStateWithLifecycle()
    val reason by vm.movementReason.collectAsStateWithLifecycle()
    val all by vm.movementRows.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rows = remember(all, reason) { MovementLedger.filter(all, reason) }
    val (inQty, outQty) = remember(rows) { MovementLedger.totals(rows) }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        item { Hint(Lang.t("Every change to stock in the shop, newest first: sales, deliveries, losses, counts and corrections.", "كل تغيير في مخزون المحل، الأحدث أولاً: مبيعات، توريدات، خسائر، جرد وتعديلات.")) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(7, 30, 90)) { d -> TabChip(Lang.t("$d days", "$d يوماً"), d == days) { vm.loadMovements(d) } }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { TabChip(Lang.t("All", "الكل"), reason == null) { vm.setMovementReason(null) } }
                items(MOVEMENT_REASONS) { r -> TabChip(reasonLabel(r), reason == r) { vm.setMovementReason(r) } }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(Lang.t("Came in", "دخل"), qty(inQty), DT.Green, Modifier.weight(1f))
                Tile(Lang.t("Went out", "خرج"), qty(outQty), DT.Amber, Modifier.weight(1f))
                Tile(Lang.t("Lines", "السطور"), "${rows.size}", DT.OnSurface, Modifier.weight(1f))
            }
        }
        if (rows.isNotEmpty()) item {
            TextButton(onClick = { vm.exportMovements(ctx) { f -> com.minimart.pos.util.AccountingFiles.share(ctx, listOf(f), "Stock movements") } }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(Lang.t("Share movement ledger (CSV)", "مشاركة سجل الحركة (CSV)"), color = DT.Teal, fontWeight = FontWeight.Bold)
            }
        }
        if (rows.isEmpty()) item { Empty(Lang.t("No stock movements in this period", "لا توجد حركات مخزون في هذه الفترة")) }
        val movementFmt = SimpleDateFormat("d MMM HH:mm", Locale.US)
        items(rows.take(300)) { r ->
            RowCard {
                Column(Modifier.weight(1f)) {
                    Text(r.productName, color = DT.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${reasonLabel(r.reason)} • ${movementFmt.format(Date(r.at))}", color = DT.SubText, fontSize = 11.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(signed(r.delta), color = if (r.delta < 0) DT.Red else DT.Green, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(Lang.t("left ${qty(r.stockAfter)}", "المتبقي ${qty(r.stockAfter)}"), color = DT.SubText, fontSize = 11.sp)
                }
            }
        }
        if (rows.size > 300) item { Hint(Lang.t("Showing the newest 300. The shared file has every line.", "تُعرض أحدث 300. الملف المُشارَك يحتوي كل السطور.")) }
    }
}

// ── supplier prices ─────────────────────────────────────────────────────────

@Composable
private fun PricesTab(vm: StockControlViewModel) {
    val ui by vm.insights.collectAsStateWithLifecycle()
    if (ui.loading) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DT.Teal) }; return }
    val c = ui.currency
    val byProduct = ui.prices.groupBy { it.productId }.map { (_, pts) ->
        Triple(pts.first().productName, SupplierPrices.quotes(pts), SupplierPrices.possibleSaving(pts))
    }.sortedWith(compareByDescending<Triple<String, List<com.minimart.pos.util.SupplierQuote>, Money>> { it.third.cents }.thenBy { it.first.lowercase() })
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item { Hint(Lang.t("Built from stock you received on purchase orders. The cheapest supplier is listed first.", "مبنية على المخزون المستلم عبر أوامر الشراء. أرخص مورد يظهر أولًا.")) }
        if (ui.priceChanges.isNotEmpty()) {
            item { Heading(Lang.t("Price changes", "تغيّرات الأسعار")) }
            items(ui.priceChanges.take(20), key = { "c${it.productId}${it.supplierName}" }) { ch ->
                RowCard {
                    Column(Modifier.weight(1f)) {
                        Text(ch.productName, color = DT.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${ch.supplierName} • ${day(ch.at)}", color = DT.SubText, fontSize = 11.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(String.format(Locale.US, "%s%.1f%%", if (ch.rose) "+" else "", ch.percent), color = if (ch.rose) DT.Red else DT.Green, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("${qty(ch.from)} → ${qty(ch.to)}", color = DT.SubText, fontSize = 11.sp)
                    }
                }
            }
        }
        item { Heading(Lang.t("Compare suppliers", "قارن الموردين")) }
        if (byProduct.isEmpty()) item { Empty(Lang.t("No priced deliveries yet. Receive a purchase order to start the history.", "لا توجد توريدات مسعّرة بعد. استلم أمر شراء لبدء السجل.")) }
        items(byProduct.take(60), key = { it.first }) { (name, quotes, saving) ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, color = DT.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                quotes.forEachIndexed { i, q ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${q.supplierName} (${q.purchases}×)", color = if (i == 0) DT.Green else DT.SubText, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Lang.t("$c ${qty(q.latest)} now • avg ${qty(q.average)}", "$c ${qty(q.latest)} الآن • متوسط ${qty(q.average)}"), color = if (i == 0) DT.Green else DT.SubText, fontSize = 12.sp)
                    }
                }
                if (saving.isPositive()) Text(Lang.t("Last delivery cost $c ${fmt(saving)} more than the cheapest supplier", "كلّف آخر توريد $c ${fmt(saving)} أكثر من أرخص مورد"), color = DT.Amber, fontSize = 11.sp)
            }
        }
    }
}

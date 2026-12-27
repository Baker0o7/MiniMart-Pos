package com.minimart.pos.ui.screen

import com.minimart.pos.util.Lang
import com.minimart.pos.ui.components.Text
import com.minimart.pos.util.sumOfMoney
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.minimart.pos.data.entity.PaymentMethod
import com.minimart.pos.ui.components.BarChart
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.ReportPeriod
import com.minimart.pos.ui.viewmodel.ReportsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(onBack: () -> Unit, onProfitLoss: () -> Unit = {}, onCashiers: () -> Unit = {}, onCashFlow: () -> Unit = {}, onAccounts: () -> Unit = {}, onAssistant: () -> Unit = {}, onBranches: () -> Unit = {}, onSupplierBalances: () -> Unit = {}, vm: ReportsViewModel = hiltViewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val customRange by vm.customRange.collectAsStateWithLifecycle()
    var showRangePicker by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val shareScope = rememberCoroutineScope()
    var isSharing by remember { mutableStateOf(false) }
    if (showRangePicker) {
        DateRangeDialog(onDismiss = { showRangePicker = false },
            onConfirm = { s, e -> vm.setCustomRange(s, e); showRangePicker = false })
    }

    // Compute payment method split from real sale data
    val paymentTotals = remember(state.sales) {
        state.sales.groupBy { it.paymentMethod }
            .mapValues { (_, sales) -> sales.sumOfMoney { it.totalAmount } }
    }

    // Build daily/hourly bars from sale timestamps for the revenue chart
    val chartPoints = remember(state.sales, state.period) {
        if (state.sales.isEmpty()) return@remember listOf(0f)
        when (state.period) {
            ReportPeriod.TODAY -> {
                // 6 blocks of 4 hours each (0-3, 4-7, 8-11, 12-15, 16-19, 20-23)
                val buckets = FloatArray(6)
                state.sales.forEach { sale ->
                    val cal = java.util.Calendar.getInstance().also { it.timeInMillis = sale.createdAt }
                    val bucket = cal.get(java.util.Calendar.HOUR_OF_DAY) / 4
                    buckets[bucket.coerceIn(0, 5)] += sale.totalAmount.toFloat()
                }
                buckets.toList()
            }
            ReportPeriod.WEEK -> {
                // 7 day buckets Mon–Sun
                val buckets = FloatArray(7)
                val cal = java.util.Calendar.getInstance()
                state.sales.forEach { sale ->
                    cal.timeInMillis = sale.createdAt
                    val dow = (cal.get(java.util.Calendar.DAY_OF_WEEK) - java.util.Calendar.MONDAY + 7) % 7
                    buckets[dow.coerceIn(0, 6)] += sale.totalAmount.toFloat()
                }
                buckets.toList()
            }
            else -> {
                // ~8 weekly buckets for month/custom
                val earliest = state.sales.minOf { it.createdAt }
                val latest = state.sales.maxOf { it.createdAt }
                val range = (latest - earliest).coerceAtLeast(1L)
                val buckets = FloatArray(8)
                state.sales.forEach { sale ->
                    val bucket = ((sale.createdAt - earliest).toFloat() / range * 7).toInt().coerceIn(0, 7)
                    buckets[bucket] += sale.totalAmount.toFloat()
                }
                buckets.toList()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(DT.Bg)) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            // ── Header ──
            item {
                GradientHeader(title = tr(com.minimart.pos.R.string.reports), subtitle = tr(com.minimart.pos.R.string.analytics_overview), onBack = onBack, actions = {
                    var moreOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { moreOpen = true }) {
                            Icon(Icons.Default.MoreVert, Lang.t("More reports", "تقارير أخرى"), tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        androidx.compose.material3.DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                            ReportMenuItem(Lang.t("Cashier report", "تقرير الكاشير"), Lang.t("Sales and cash counted by each cashier", "مبيعات ونقد كل كاشير")) { moreOpen = false; onCashiers() }
                            ReportMenuItem(Lang.t("Cash flow", "التدفق النقدي"), Lang.t("Money in and out, and what to expect in 14 days", "النقد الداخل والخارج وتوقع 14 يوماً")) { moreOpen = false; onCashFlow() }
                            ReportMenuItem(Lang.t("Accounts (ledger)", "الحسابات (الدفتر)"), Lang.t("Where every shilling is: cash, M-Pesa, stock, debts", "أين كل شلن: نقد، M-Pesa، مخزون، ديون")) { moreOpen = false; onAccounts() }
                            ReportMenuItem(Lang.t("Ask your shop", "اسأل متجرك"), Lang.t("Ask a question about your sales and stock", "اسأل عن مبيعاتك ومخزونك")) { moreOpen = false; onAssistant() }
                            ReportMenuItem(Lang.t("Branches", "الفروع"), Lang.t("Compare your shops", "قارن بين متاجرك")) { moreOpen = false; onBranches() }
                            ReportMenuItem(Lang.t("Supplier balances", "أرصدة الموردين"), Lang.t("What you owe each supplier", "ما تدين به لكل مورد")) { moreOpen = false; onSupplierBalances() }
                        }
                    }
                    IconButton(onClick = onProfitLoss) {
                        Icon(Icons.Default.Assessment, Lang.t("Profit and loss", "الأرباح والخسائر"), tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                    // Journal and profit-and-loss as CSV files an accountant can open in Excel or Sheets.
                    IconButton(
                        enabled = !isSharing,
                        onClick = {
                            isSharing = true
                            shareScope.launch {
                                try {
                                    val files = vm.buildAccountingFiles(context)
                                    com.minimart.pos.util.AccountingFiles.share(context, files, Lang.t("Accounts for this period", "حسابات هذه الفترة"))
                                } catch (e: Exception) {
                                    android.widget.Toast.makeText(context, Lang.t("Could not create the files. ", "تعذّر إنشاء الملفات. ") + com.minimart.pos.util.ErrorAdvice.reason(e), android.widget.Toast.LENGTH_LONG).show()
                                } finally { isSharing = false }
                            }
                        }
                    ) { Icon(Icons.Default.TableChart, Lang.t("Export for accountant as spreadsheet files", "تصدير للمحاسب كملفات جداول"), tint = Color.White, modifier = Modifier.size(24.dp)) }
                    // Share the business report as a PDF — straight to WhatsApp (EOD report for
                    // an accountant or partner).
                    IconButton(
                        enabled = !isSharing,
                        onClick = {
                            isSharing = true
                            shareScope.launch {
                                try {
                                    val data = vm.buildReport()
                                    val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        com.minimart.pos.util.BusinessReportPdf.generate(context, data)
                                    }
                                    com.minimart.pos.util.BusinessReportPdf.shareViaWhatsApp(
                                        context, com.minimart.pos.util.BusinessReportPdf.getShareUri(context, file), data)
                                } catch (e: Exception) {
                                    android.widget.Toast.makeText(context, Lang.t("Could not create the report. ", "تعذّر إنشاء التقرير. ") + com.minimart.pos.util.ErrorAdvice.reason(e), android.widget.Toast.LENGTH_LONG).show()
                                } finally {
                                    isSharing = false
                                }
                            }
                        }
                    ) {
                        if (isSharing) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                        else Icon(Icons.Default.Share, Lang.t("Share report via WhatsApp", "مشاركة التقرير عبر واتساب"), tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                })
                Spacer(Modifier.height(10.dp))
            }

            // ── Period chips ──
            item {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReportPeriod.entries.forEach { p ->
                        val sel = period == p
                        Box(
                            modifier = Modifier.clip(RoundedCornerShape(20.dp))
                                .background(if (sel) DT.Teal else DT.Surface)
                                .border(1.dp, if (sel) DT.Teal else DT.Border, RoundedCornerShape(20.dp))
                                .clickable(role = androidx.compose.ui.semantics.Role.Button, 
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() }
                                ) { if (p == ReportPeriod.CUSTOM) showRangePicker = true else vm.setPeriod(p) }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(if (p == ReportPeriod.CUSTOM) customRange?.let { formatRangeLabel(it.first, it.second) } ?: p.label else p.label,
                                color = if (sel) Color.White else DT.SubText,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (state.totalTransactions == 0) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.BarChart, null, modifier = Modifier.size(56.dp), tint = DT.SubText.copy(0.3f))
                            Text(tr(com.minimart.pos.R.string.no_sales_period), color = DT.SubText, fontWeight = FontWeight.SemiBold)
                            Text(tr(com.minimart.pos.R.string.reports_empty),
                                color = DT.SubText.copy(0.6f), fontSize = 12.sp)
                        }
                    }
                }
            } else {

            // ── Revenue card with real bar chart ──
            item {
                Spacer(Modifier.height(12.dp))
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(20.dp)).background(DT.Surface)
                    .border(1.dp, DT.Border, RoundedCornerShape(20.dp)).padding(20.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(DT.TealDim),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Receipt, null, tint = DT.Teal, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tr(com.minimart.pos.R.string.revenue), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text("${state.currency} ${String.format(java.util.Locale.US, "%,.2f", state.totalRevenue)}",
                                    color = DT.Teal, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("${state.totalTransactions}", color = DT.OnSurface,
                                    fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                                Text(tr(com.minimart.pos.R.string.sales_lc), color = DT.SubText, fontSize = 11.sp)
                            }
                        }
                        // Real bar chart from sale timestamps
                        BarChart(
                            chartPoints, highlight = chartPoints.indices.maxByOrNull { chartPoints[it] } ?: -1,
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                            valueLabel = { v -> "${state.currency} ${String.format(java.util.Locale.US, "%,.0f", v)}" }
                        )
                    }
                }
            }

            // ── Stats row: avg basket + transactions ──
            item {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.height(IntrinsicSize.Min).fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Avg basket
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp))
                        .background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(16.dp))
                        .padding(16.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.ShoppingCart, null, tint = DT.TealLight, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr(com.minimart.pos.R.string.avg_basket), color = DT.SubText, fontSize = 11.sp)
                            }
                            Text("${state.currency} ${String.format(java.util.Locale.US, "%,.2f", state.averageBasket)}",
                                color = DT.OnSurface, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                            Text(tr(com.minimart.pos.R.string.per_transaction), color = DT.SubText, fontSize = 11.sp)
                        }
                    }
                    // Unique days with sales
                    val activeDays = remember(state.sales) {
                        state.sales.map {
                            val c = java.util.Calendar.getInstance().also { c -> c.timeInMillis = it.createdAt }
                            "${c.get(java.util.Calendar.YEAR)}-${c.get(java.util.Calendar.DAY_OF_YEAR)}"
                        }.toSet().size
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp))
                        .background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(16.dp))
                        .padding(16.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CalendarToday, null, tint = DT.SoftBlue, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr(com.minimart.pos.R.string.active_days), color = DT.SubText, fontSize = 11.sp)
                            }
                            Text("$activeDays", color = DT.OnSurface, fontWeight = FontWeight.ExtraBold, fontSize = 28.sp)
                            Text(tr(com.minimart.pos.R.string.with_sales), color = DT.SubText, fontSize = 11.sp)
                        }
                    }
                }
            }

            // ── Payment method breakdown ──
            if (paymentTotals.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Payments, null, tint = DT.SubText, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr(com.minimart.pos.R.string.payment_split), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(16.dp)).background(DT.Surface)
                        .border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(16.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val total = paymentTotals.values.sum().coerceAtLeast(0.01)
                            paymentTotals.entries.sortedByDescending { it.value }.forEach { (method, amount) ->
                                val color = com.minimart.pos.ui.theme.paymentColor(method)
                                val pct = (amount / total * 100).toFloat()
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                                        Spacer(Modifier.width(8.dp))
                                        Text(method.name, color = DT.OnSurface, fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                        Text("${state.currency} ${String.format(java.util.Locale.US, "%,.0f", amount)}",
                                            color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Spacer(Modifier.width(8.dp))
                                        Text("${String.format(java.util.Locale.US, "%.0f", pct)}%",
                                            color = DT.SubText, fontSize = 11.sp,
                                            modifier = Modifier.width(36.dp))
                                    }
                                    // Progress bar
                                    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                                        .background(DT.Border)) {
                                        Box(Modifier.fillMaxWidth(pct / 100f).height(4.dp)
                                            .clip(RoundedCornerShape(2.dp)).background(color))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── Top sellers ──
            if (state.topSellers.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Whatshot, null, tint = DT.SoftOrange, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr(com.minimart.pos.R.string.top_products), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                items(state.topSellers.take(8), key = { it.productId }) { seller ->
                    val rank = state.topSellers.indexOf(seller) + 1
                    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(16.dp)).background(DT.Surface)
                        .border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Rank badge
                            Box(modifier = Modifier.size(28.dp).clip(CircleShape)
                                .background(if (rank == 1) DT.SoftOrange.copy(0.2f) else DT.TealDim),
                                contentAlignment = Alignment.Center) {
                                Text("$rank",
                                    color = if (rank == 1) DT.SoftOrange else DT.TealLight,
                                    fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(seller.productName, color = DT.OnSurface, modifier = Modifier.weight(1f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.width(8.dp))
                            Text("×${seller.totalQty}", color = DT.SubText,
                                style = MaterialTheme.typography.labelSmall)
                            Spacer(Modifier.width(12.dp))
                            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(DT.TealDim)
                                .padding(horizontal = 8.dp, vertical = 3.dp)) {
                                Text("${state.currency} ${String.format(java.util.Locale.US, "%,.0f", seller.totalRevenue)}",
                                    color = DT.TealLight, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
            } // end else (has sales)
        }
    }
}

/** A menu entry with a short plain-words line under the name, so shop staff know what the report is before opening it. */
@Composable
private fun ReportMenuItem(title: String, hint: String, onClick: () -> Unit) {
    androidx.compose.material3.DropdownMenuItem(
        text = {
            Column {
                Text(title, fontWeight = FontWeight.Medium)
                Text(hint, color = DT.SubText, fontSize = 12.sp)
            }
        },
        onClick = onClick
    )
}

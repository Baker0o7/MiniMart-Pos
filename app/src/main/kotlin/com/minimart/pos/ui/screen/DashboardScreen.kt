package com.minimart.pos.ui.screen

import com.minimart.pos.util.Lang
import com.minimart.pos.ui.components.Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.minimart.pos.data.entity.UserRole
import com.minimart.pos.data.repository.SettingsRepository
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.DashboardViewModel
import kotlinx.coroutines.launch

@Composable
private fun roleLabel(role: UserRole?): String? = when (role) {
    UserRole.OWNER   -> tr(com.minimart.pos.R.string.role_owner)
    UserRole.MANAGER -> tr(com.minimart.pos.R.string.role_manager)
    UserRole.CASHIER -> tr(com.minimart.pos.R.string.role_cashier)
    null             -> null
}

// ─── Design tokens ─────────────────────────────────────────────────────────────
private val Bg: Color get() = DT.DashBg
private val TealGlow: Color get() = DT.Glow
private val GreenGlow: Color get() = DT.Green
private val PurpleGlow: Color get() = DT.SoftPurple
private val BlueGlow: Color get() = DT.SoftBlue
private val AmberGlow: Color get() = DT.SoftOrange
private val RedGlow: Color get() = DT.Red
private val White: Color get() = DT.Ink
private val Sub: Color get() = DT.SubText

internal data class DashCard_(
    val id: String, val title: String, val sub: String,
    val icon: ImageVector, val bg: Color, val glow: Color, val action: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onNavigateToScanner:      () -> Unit,
    onNavigateToProducts:     () -> Unit,
    onNavigateToInventory:    () -> Unit,
    onNavigateToReports:      () -> Unit,
    onNavigateToExpenses:     () -> Unit,
    onNavigateToSettings:     () -> Unit,
    onNavigateToSalesHistory: () -> Unit = {},
    onNavigateToLowStock:     () -> Unit = {},
    onNavigateToCustomers:    () -> Unit = {},
    onNavigateToCreditOverview: () -> Unit = {},
    onNavigateToMpesa: () -> Unit = {},
    onNavigateToAnalytics: () -> Unit = {},
    onNavigateToAssistant: () -> Unit = {},
    onNavigateToStockInsights: () -> Unit = {},
    onNavigateToPurchasing: () -> Unit = {},
    onNavigateToLabels: () -> Unit = {},
    onNavigateToCustomerDisplay: () -> Unit = {},
    onNavigateToActivityLog: () -> Unit = {},
    onNavigateToToday: () -> Unit = {},
    onNavigateToHealth: () -> Unit = {},
    currentRole: UserRole? = null,
    currentUserName: String? = null,
    settingsRepo: SettingsRepository? = null,
    vm: DashboardViewModel = hiltViewModel()
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val syncVm: com.minimart.pos.ui.viewmodel.SyncViewModel = hiltViewModel()
    val sync by syncVm.state.collectAsStateWithLifecycle()
    // A till phone that has not reached the main phone for a long time may show old prices and stock.
    val freshness = com.minimart.pos.util.SyncFreshness.assess(sync.peerIp.isNotBlank(), sync.lastSyncAt, System.currentTimeMillis(), sync.pendingCount, sync.conflictCount)
    CrashReportPrompt()
    val updateVm: com.minimart.pos.ui.viewmodel.UpdateViewModel = hiltViewModel()
    val updateState by updateVm.state.collectAsStateWithLifecycle()
    val rm    = com.minimart.pos.util.RoleManager
    val hiddenActions by (settingsRepo?.hiddenActions
        ?: kotlinx.coroutines.flow.flowOf("")).collectAsStateWithLifecycle("")
    val savedActionOrder by (settingsRepo?.actionOrder
        ?: kotlinx.coroutines.flow.flowOf("")).collectAsStateWithLifecycle("")
    val actionColumns by (settingsRepo?.actionColumns
        ?: kotlinx.coroutines.flow.flowOf(4)).collectAsStateWithLifecycle(4)
    val simpleCashier by (settingsRepo?.simpleCashierHome
        ?: kotlinx.coroutines.flow.flowOf(true)).collectAsStateWithLifecycle(true)
    val simpleHome = currentRole == UserRole.CASHIER && simpleCashier
    var showManageActions by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(isRefreshing) {
        if (isRefreshing) { kotlinx.coroutines.delay(1000); vm.refresh(); isRefreshing = false }
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing, onRefresh = { isRefreshing = true },
        modifier = Modifier.fillMaxSize().background(Bg)
    ) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {

            // ── Greeting header ───────────────────────────────────────────────
            item {
                Box(modifier = Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(DT.DashTop, Bg)))
                    .drawBehind {
                        // soft teal glows in the corners
                        drawCircle(Brush.radialGradient(listOf(DT.Glow.copy(alpha = 0.20f), Color.Transparent), center = Offset(0f, 0f), radius = size.width * 0.55f),
                            radius = size.width * 0.55f, center = Offset(0f, 0f))
                        drawCircle(Brush.radialGradient(listOf(DT.Glow.copy(alpha = 0.15f), Color.Transparent), center = Offset(size.width, size.height), radius = size.width * 0.5f),
                            radius = size.width * 0.5f, center = Offset(size.width, size.height))
                    }
                    .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Avatar: glowing rounded tile with the flag and an "online" dot
                        Box(modifier = Modifier.size(56.dp)) {
                            Box(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp))
                                .background(Brush.linearGradient(listOf(DT.CardTop, DT.CardBottom)))
                                .border(2.dp, TealGlow.copy(0.55f), RoundedCornerShape(16.dp)),
                                contentAlignment = Alignment.Center) {
                                Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(DT.Bg),
                                    contentAlignment = Alignment.Center) {
                                    Text("🇰🇪", fontSize = 22.sp)
                                }
                            }
                            Box(Modifier.align(Alignment.BottomEnd).size(16.dp).clip(CircleShape)
                                .background(Bg).padding(2.dp).clip(CircleShape).background(GreenGlow))
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.width(1.5.dp).height(46.dp).background(TealGlow.copy(0.6f)))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(roleLabel(currentRole) ?: tr(com.minimart.pos.R.string.welcome), color = White, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // A long shop name must not wrap and unbalance the header.
                            Text(state.storeName, color = DT.StoreText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val today = remember { java.text.SimpleDateFormat("EEE, d MMM", java.util.Locale.getDefault()).format(java.util.Date()) }
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CalendarToday, null, tint = TealGlow, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(today, color = White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        // Status pill: stacked so the name, shop and date keep enough width on narrow phones.
                        Column(modifier = Modifier.clip(RoundedCornerShape(16.dp))
                            .background(DT.Chip)
                            .border(1.dp, TealGlow.copy(0.45f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.Start) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(DT.SoftGrey))
                                Text(" ${tr(com.minimart.pos.R.string.status_offline)}", color = White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                            Box(Modifier.padding(vertical = 4.dp).width(60.dp).height(1.dp).background(TealGlow.copy(0.45f)))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(GreenGlow))
                                Text(" ${tr(com.minimart.pos.R.string.status_ready)}", color = White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        // Settings button
                        Box(modifier = Modifier.size(48.dp).clip(CircleShape)
                            .background(DT.Chip)
                            .border(1.5.dp, TealGlow.copy(0.45f), CircleShape)
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }) { onNavigateToSettings() },
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Settings, Lang.t("Settings", "الإعدادات"), tint = DT.Glow, modifier = Modifier.size(23.dp))
                        }
                    }
                }
            }

            // ── Backup warning (owner / manager only) ─────────────────────────
            item {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val backupWarn = remember(state.todayRevenue, state.todaySaleCount) { com.minimart.pos.util.BackupManager.warning(ctx) }
                val refused by vm.refusedSales.collectAsStateWithLifecycle()
                val warn = listOfNotNull(
                    backupWarn,
                    if (refused > 0) "$refused sale${if (refused == 1) "" else "s"} refused by the main device — open Settings → Sync to retry" else null
                ).joinToString("\n").ifBlank { null }
                if (warn != null && rm.canAccessSettings(currentRole)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(16.dp)).background(AmberGlow.copy(0.14f))
                        .border(1.dp, AmberGlow.copy(0.6f), RoundedCornerShape(16.dp))
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }) { onNavigateToSettings() }
                        .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, null, tint = AmberGlow, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(warn, color = White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // ── Stats row ─────────────────────────────────────────────────────
            item {
                val hasYesterday = state.yesterdayRevenue > 0
                val pct = if (hasYesterday) (state.todayRevenue - state.yesterdayRevenue) / state.yesterdayRevenue * 100 else 0.0
                val up = pct >= 0
                val avgBasket = if (state.todaySaleCount > 0) state.todayRevenue / state.todaySaleCount else 0.0
                val spark = if (state.hourlySpark.size >= 2) state.hourlySpark else List(12) { 0f }
                val money = { v: Double -> "${state.currency} ${String.format(java.util.Locale.US, "%,.0f", v)}" }
                val interaction = remember { MutableInteractionSource() }
                // One combined summary card: revenue on the left, count + average basket on the right.
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(if (DT.light) listOf(DT.CardTop, DT.CardBottom) else listOf(Color(0xFF0B3A33), Color(0xFF0A2A3A), Color(0xFF14204A))))
                    .border(1.dp, TealGlow.copy(0.5f), RoundedCornerShape(20.dp))) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Left: revenue
                        Column(Modifier.weight(1.25f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp))
                                    .background(Brush.linearGradient(listOf(DT.Glow, DT.HeaderMid))),
                                    contentAlignment = Alignment.Center) {
                                    Icon(Icons.AutoMirrored.Filled.TrendingUp, null, tint = White, modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(tr(com.minimart.pos.R.string.dash_revenue), color = White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(money(state.todayRevenue), color = White, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider(color = TealGlow.copy(0.25f), thickness = 1.dp)
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CalendarMonth, null, tint = Sub, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(5.dp))
                                if (hasYesterday) {
                                    // Only a real comparison: with no sales yesterday there is nothing to compare to.
                                    Text("${if (up) "▲ +" else "▼ "}${String.format(java.util.Locale.US, "%.0f", pct)}% vs yesterday",
                                        color = if (up) GreenGlow else RedGlow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                } else {
                                    Text(tr(com.minimart.pos.R.string.dash_no_yesterday), color = Sub, fontSize = 11.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        // Right: count + average basket (tap through to detail)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SummaryStat(Icons.Default.ShoppingBag, PurpleGlow, tr(com.minimart.pos.R.string.dash_sales_count), state.todaySaleCount.toString(),
                                onNavigateToSalesHistory, interaction)
                            SummaryStat(Icons.Default.ShoppingCart, GreenGlow, tr(com.minimart.pos.R.string.dash_avg_basket), money(avgBasket),
                                if (rm.canViewReports(currentRole)) onNavigateToAnalytics else onNavigateToSalesHistory, interaction)
                        }
                    }
                }
            }

            // ── Needs attention (first, so it is never below the fold) ────────
            (updateState as? com.minimart.pos.update.UpdateState.Available)?.let { up ->
                item { Spacer(Modifier.height(16.dp)) }
                item {
                    DashAlert(Icons.Default.Sync, TealGlow, Color(0xFF05161A),
                        Lang.t("Update ${up.release.tag.removePrefix("v")} is available", "يتوفر التحديث ${up.release.tag.removePrefix("v")}"), Lang.t("Install it from Settings › About", "ثبّته من الإعدادات ‹ حول التطبيق"), onNavigateToSettings)
                }
            }
            if (freshness != null && freshness.warnAtCheckout) {
                item { Spacer(Modifier.height(16.dp)) }
                item {
                    DashAlert(Icons.Default.Sync, if (freshness.level == com.minimart.pos.util.HealthLevel.BAD) RedGlow else AmberGlow,
                        Color(0xFF1E1005), freshness.headline, "Tap to sync now. " + freshness.detail.substringBefore(". Connect").take(90),
                        { syncVm.syncNow() })
                }
            }
            if (state.lowStockProducts.isNotEmpty()) {
                item { Spacer(Modifier.height(16.dp)) }
                item {
                    val n = state.lowStockProducts.size
                    DashAlert(Icons.Default.Warning, RedGlow, Color(0xFF1E0808),
                        androidx.compose.ui.res.pluralStringResource(com.minimart.pos.R.plurals.dash_low_stock, n, n), tr(com.minimart.pos.R.string.dash_needs_restock), onNavigateToLowStock)
                }
            }
            if (state.expiredProducts.isNotEmpty() || state.expiringProducts.isNotEmpty()) {
                item { Spacer(Modifier.height(if (state.lowStockProducts.isEmpty()) 16.dp else 6.dp)) }
                item {
                    val parts = listOfNotNull(
                        state.expiredProducts.size.takeIf { it > 0 }?.let { androidx.compose.ui.res.stringResource(com.minimart.pos.R.string.dash_expired, it) },
                        state.expiringProducts.size.takeIf { it > 0 }?.let { androidx.compose.ui.res.stringResource(com.minimart.pos.R.string.dash_expiring, it) }
                    )
                    DashAlert(
                        Icons.Default.CalendarToday,
                        if (state.expiredProducts.isNotEmpty()) RedGlow else AmberGlow,
                        if (state.expiredProducts.isNotEmpty()) Color(0xFF1E0808) else Color(0xFF1E1005),
                        parts.joinToString(" · "), tr(com.minimart.pos.R.string.dash_review_inv), onNavigateToInventory)
                }
            }

            item { Spacer(Modifier.height(24.dp)) }

            // ── Quick Actions ─────────────────────────────────────────────────
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.GridView, null, tint = TealGlow, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tr(com.minimart.pos.R.string.dash_quick), color = White, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                        Text(tr(com.minimart.pos.R.string.dash_bottom_bar), color = Sub, fontSize = 12.sp)
                    }
                    Box(modifier = Modifier.clip(RoundedCornerShape(16.dp))
                        .background(if (showManageActions) DT.Teal else DT.Chip)
                        .border(1.dp, if (showManageActions) DT.Teal else TealGlow.copy(0.5f), RoundedCornerShape(16.dp))
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }) { showManageActions = !showManageActions }
                        .padding(horizontal = 16.dp, vertical = 11.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (showManageActions) Icons.Default.Check else Icons.Default.Tune,
                                null, tint = if (showManageActions) Color.White else TealGlow, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(if (showManageActions) tr(com.minimart.pos.R.string.done) else tr(com.minimart.pos.R.string.edit),
                                color = if (showManageActions) Color.White else TealGlow,
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(if (showManageActions) 4.dp else 12.dp)) }
            if (showManageActions) item {
                val colScope = rememberCoroutineScope()
                TileColumnsPicker(actionColumns, onPick = { n -> colScope.launch { settingsRepo?.setActionColumns(n) } })
            }
            if (showManageActions) item {
                Text(tr(com.minimart.pos.R.string.dash_drag_help), color = Sub, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            // Hidden tiles are brought back from here, while arranging, so Home stays uncluttered the rest of the time.
            if (showManageActions) item {
                val hiddenCount = hiddenActions.split(",").count { it.isNotBlank() }
                val resetScope = rememberCoroutineScope()
                if (savedActionOrder.isNotBlank()) TextButton(onClick = { resetScope.launch { settingsRepo?.setActionOrder("") } },
                    modifier = Modifier.padding(horizontal = 12.dp).heightIn(min = 48.dp)) {
                    Icon(Icons.Default.Restore, null, tint = DT.Teal, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(com.minimart.pos.util.Lang.t("Reset tile order", "إعادة ترتيب البلاطات"), color = DT.Teal, fontSize = 13.sp)
                }
                if (hiddenCount > 0) {
                    val restoreScope = rememberCoroutineScope()
                    TextButton(onClick = { restoreScope.launch { settingsRepo?.setHiddenActions("") } },
                        modifier = Modifier.padding(horizontal = 12.dp).heightIn(min = 48.dp)) {
                        Icon(Icons.Default.Restore, null, tint = DT.Teal, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(androidx.compose.ui.res.pluralStringResource(com.minimart.pos.R.plurals.dash_restore_tiles, hiddenCount, hiddenCount), color = DT.Teal, fontSize = 13.sp)
                    }
                }
            }

            // ── Cards grid ────────────────────────────────────────────────────
            item {
                val hidden = hiddenActions.split(",").filter { it.isNotBlank() }.toSet()
                val scope  = rememberCoroutineScope()
                fun hide(id: String) { scope.launch { settingsRepo?.setHiddenActions((hidden + id).joinToString(",")) } }

                val cards = buildList {
                    if (rm.canViewReports(currentRole) && "today" !in hidden)
                        add(DashCard_("today",tr(com.minimart.pos.R.string.card_today),tr(com.minimart.pos.R.string.card_today_s),Icons.Default.Today,Color(0xFF0B2220),GreenGlow,onNavigateToToday))
                    if (rm.canAccessSettings(currentRole) && "health" !in hidden)
                        add(DashCard_("health",tr(com.minimart.pos.R.string.card_health),tr(com.minimart.pos.R.string.card_health_s),Icons.Default.HealthAndSafety,Color(0xFF0B1F2C),BlueGlow,onNavigateToHealth))
                    if (rm.canViewReports(currentRole) && "reports" !in hidden)
                        add(DashCard_("reports",tr(com.minimart.pos.R.string.card_reports),tr(com.minimart.pos.R.string.card_reports_s),Icons.Default.BarChart,Color(0xFF160B2C),PurpleGlow,onNavigateToReports))
                    if (rm.canViewReports(currentRole) && "analytics" !in hidden)
                        add(DashCard_("analytics",tr(com.minimart.pos.R.string.card_analytics),tr(com.minimart.pos.R.string.card_analytics_s),Icons.Default.Insights,Color(0xFF0B1F2C),BlueGlow,onNavigateToAnalytics))
                    if (rm.canViewReports(currentRole) && "assistant" !in hidden)
                        add(DashCard_("assistant",tr(com.minimart.pos.R.string.card_assistant),tr(com.minimart.pos.R.string.card_assistant_s),Icons.Default.AutoAwesome,Color(0xFF160B2C),PurpleGlow,onNavigateToAssistant))
                    if (rm.canEditPrices(currentRole) && "stockinsights" !in hidden)
                        add(DashCard_("stockinsights",tr(com.minimart.pos.R.string.card_insights),tr(com.minimart.pos.R.string.card_insights_s),Icons.Default.Inventory2,Color(0xFF1E1708),AmberGlow,onNavigateToStockInsights))
                    if (rm.canEditPrices(currentRole) && "purchasing" !in hidden)
                        add(DashCard_("purchasing",tr(com.minimart.pos.R.string.card_purchasing),tr(com.minimart.pos.R.string.card_purchasing_s),Icons.Default.LocalShipping,Color(0xFF0B2220),GreenGlow,onNavigateToPurchasing))
                    if (rm.canEditPrices(currentRole) && "labels" !in hidden)
                        add(DashCard_("labels",tr(com.minimart.pos.R.string.card_labels),tr(com.minimart.pos.R.string.card_labels_s),Icons.Default.QrCode2,Color(0xFF1A1030),PurpleGlow,onNavigateToLabels))
                    if (rm.canManageUsers(currentRole) && "activity" !in hidden)
                        add(DashCard_("activity",tr(com.minimart.pos.R.string.card_activity),tr(com.minimart.pos.R.string.card_activity_s),Icons.Default.Fingerprint,Color(0xFF1A0F1F),PurpleGlow,onNavigateToActivityLog))
                    if ("customerview" !in hidden)
                        add(DashCard_("customerview",tr(com.minimart.pos.R.string.card_custview),tr(com.minimart.pos.R.string.card_custview_s),Icons.Default.Tv,Color(0xFF0B1A2C),BlueGlow,onNavigateToCustomerDisplay))
                    if ("history"  !in hidden) add(DashCard_("history",  tr(com.minimart.pos.R.string.card_history),tr(com.minimart.pos.R.string.card_history_s),        Icons.Default.History,   Color(0xFF081525), BlueGlow,   onNavigateToSalesHistory))
                    if ("lowstock" !in hidden) add(DashCard_("lowstock", tr(com.minimart.pos.R.string.card_lowstock),tr(com.minimart.pos.R.string.card_lowstock_s), Icons.Default.Warning,   Color(0xFF1E0808), RedGlow,    onNavigateToLowStock))
                    if ("mpesa" !in hidden) add(DashCard_("mpesa", tr(com.minimart.pos.R.string.card_mpesa),tr(com.minimart.pos.R.string.card_mpesa_s), Icons.Default.PhoneAndroid, Color(0xFF0B2210), GreenGlow, onNavigateToMpesa))
                    if ("customers" !in hidden) add(DashCard_("customers", tr(com.minimart.pos.R.string.card_customers),tr(com.minimart.pos.R.string.card_customers_s),  Icons.Default.People,    Color(0xFF0B1525), BlueGlow,   onNavigateToCustomers))
                    if ("creditoverview" !in hidden) add(DashCard_("creditoverview", tr(com.minimart.pos.R.string.card_ledger),tr(com.minimart.pos.R.string.card_ledger_s), Icons.Default.AccountBalanceWallet, Color(0xFF1A0808), RedGlow, onNavigateToCreditOverview))
                }

                Column(Modifier.padding(horizontal = 16.dp).animateContentSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickActionGrid(
                        cards = cards.filter { com.minimart.pos.util.HomeTiles.visible(currentRole == UserRole.CASHIER, simpleCashier, it.id) }, savedOrder = savedActionOrder, editing = showManageActions,
                        onHide = { hide(it) },
                        onSaveOrder = { scope.launch { settingsRepo?.setActionOrder(it) } },
                        onStartEditing = { showManageActions = true },
                        columns = actionColumns,
                        badges = mapOf("lowstock" to state.lowStockProducts.size)
                    )
                }
            }


            // ── Top sellers ───────────────────────────────────────────────────
            if (state.topSellers.isNotEmpty() && !simpleHome) {
                item { Spacer(Modifier.height(20.dp)) }
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Whatshot, null, tint = AmberGlow, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr(com.minimart.pos.R.string.dash_top_items), color = White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
                item {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.verticalGradient(listOf(DT.Surface, DT.Surface2)))
                        .border(1.dp, DT.Border, RoundedCornerShape(16.dp))) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            state.topSellers.take(5).forEachIndexed { i, s ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    // Rank
                                    Box(modifier = Modifier.size(26.dp).clip(CircleShape)
                                        .background(if (i == 0) AmberGlow.copy(0.2f) else DT.Bg),
                                        contentAlignment = Alignment.Center) {
                                        Text("${i + 1}", color = if (i == 0) AmberGlow else Sub,
                                            fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(12.dp))
                                        .background(TealGlow.copy(0.1f)), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Inventory2, null, tint = TealGlow, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(s.productName, color = White, modifier = Modifier.weight(1f),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                                    Box(Modifier.clip(RoundedCornerShape(8.dp))
                                        .background(TealGlow.copy(0.12f))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)) {
                                        Text("×${s.totalQty}", color = TealGlow,
                                            fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                                if (i < state.topSellers.take(5).size - 1)
                                    HorizontalDivider(color = DT.Border.copy(0.5f), thickness = 0.5.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One compact quick-action tile: icon over a one-line label. Four across on a phone. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun DashActionCard(title: String, sub: String, icon: ImageVector, bg: Color, glow: Color,
    editing: Boolean, dragging: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit,
    roomy: Boolean = false, badge: Int = 0, stretch: Boolean = false) {
    // A press-scale animation gives the tap visible feedback during the screen transition.
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val lifted = dragging || selected
    val scale by animateFloatAsState(if (lifted) 1.08f else if (isPressed) 0.95f else 1f, label = "cardPress")

    // fillMaxHeight: when a longer name wraps to two lines, the tiles beside it stretch to the same height.
    Box(modifier = Modifier.fillMaxWidth().then(if (stretch) Modifier.fillMaxHeight() else Modifier)
        .defaultMinSize(minHeight = if (roomy) 82.dp else 58.dp)
        .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (dragging) 0.85f else 1f }
        .clip(RoundedCornerShape(16.dp))
        .background(Brush.verticalGradient(listOf(if (selected) glow.copy(0.28f) else DT.tone(bg, glow), Bg)))
        .border(if (lifted) 2.5.dp else if (editing) 1.5.dp else 1.dp,
            glow.copy(if (lifted) 1f else if (editing) 0.9f else 0.5f), RoundedCornerShape(16.dp))
        // TalkBack reads the short description we no longer show on screen.
        .semantics {
            val base = if (sub.isBlank()) title else "$title. $sub"
            contentDescription = if (badge > 0) "$base. $badge" else base
        }
        // While editing there is no click handler here: the grid handles taps (pick up / put down) and
        // drags itself, and a clickable would swallow the touch first. Outside editing, a long press
        // opens Edit, so the feature can be found without hunting for the button.
        .then(if (editing) Modifier else Modifier.combinedClickable(
            role = androidx.compose.ui.semantics.Role.Button, indication = null,
            interactionSource = interactionSource, onClick = onClick,
            onLongClickLabel = tr(com.minimart.pos.R.string.dash_rearrange), onLongClick = onLongClick))
        .padding(horizontal = 4.dp, vertical = if (roomy) 10.dp else 6.dp),
        contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(modifier = Modifier.size(if (roomy) 48.dp else 30.dp).clip(RoundedCornerShape(if (roomy) 14.dp else 9.dp))
                .background(glow.copy(0.22f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = glow, modifier = Modifier.size(if (roomy) 28.dp else 18.dp))
            }
            Spacer(Modifier.height(if (roomy) 7.dp else 3.dp))
            Text(title, color = White, fontWeight = FontWeight.SemiBold, fontSize = if (roomy) 15.sp else 11.sp,
                lineHeight = if (roomy) 19.sp else 13.sp,
                // Compact tiles use one line when the name fits; a longer name (Arabic especially) wraps to two instead of being cut to "…".
                // Roomy tiles always reserve two lines so they stay level.
                textAlign = TextAlign.Center, minLines = if (roomy) 2 else 1, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (roomy && sub.isNotBlank()) Text(sub, color = Sub, fontSize = 12.sp, textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // A count bubble in the corner, so "Low stock 5" is visible without opening the tile.
        val badgeLabel = com.minimart.pos.util.ActionOrder.badgeText(badge)
        if (badgeLabel.isNotEmpty() && !editing) Box(Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 2.dp)
            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
            .clip(RoundedCornerShape(12.dp)).background(glow)
            .padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
            Text(badgeLabel, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** "Tiles per row" choice shown while arranging Home: 4, 3, 2 or 1 side by side. */
@Composable
internal fun TileColumnsPicker(selected: Int, onPick: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
        Text(tr(com.minimart.pos.R.string.dash_tiles_row), color = White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(4, 3, 2, 1).forEach { n ->
                val on = n == selected
                Box(Modifier.weight(1f).heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) DT.Teal.copy(0.25f) else Color.White.copy(0.06f))
                    .border(if (on) 2.dp else 1.dp, if (on) DT.Teal else Color.White.copy(0.2f), RoundedCornerShape(12.dp))
                    .selectable(selected = on, role = androidx.compose.ui.semantics.Role.RadioButton,
                        onClick = { onPick(n) })
                    .semantics { contentDescription = if (n == 1) "1 tile per row" else "$n tiles per row" },
                    contentAlignment = Alignment.Center) {
                    Text("$n", color = White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }
}

/**
 * The tiles in the owner's order. In edit mode there are two ways to move one, because a drag is easy to
 * get wrong on a small tile: **drag** it straight away and drop it on another tile (they trade places as
 * the finger passes over), or **tap** a tile to pick it up and tap where it should go. The new order is
 * saved when the finger lifts or the second tap lands. All tiles sit in one FlowRow (not separate rows)
 * so a tile keeps its drag while it moves to another row.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickActionGrid(
    cards: List<DashCard_>, savedOrder: String, editing: Boolean,
    onHide: (String) -> Unit, onSaveOrder: (String) -> Unit, onStartEditing: () -> Unit = {},
    columns: Int = 4,
    /** Tile id to a count shown in a small bubble on that tile (missing or 0 = none). */
    badges: Map<String, Int> = emptyMap()
) {
    val ao = com.minimart.pos.util.ActionOrder
    var draft by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(savedOrder) { draft = null }   // the saved copy has caught up
    val ids = cards.map { it.id }
    val order = ao.apply(ids, draft ?: ao.parse(savedOrder))
    val orderNow = rememberUpdatedState(order)
    val savedNow = rememberUpdatedState(savedOrder)
    val bounds = remember { HashMap<String, androidx.compose.ui.geometry.Rect>() }
    var dragId by remember { mutableStateOf<String?>(null) }
    var pickedId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(editing) { if (!editing) { pickedId = null; dragId = null } }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val tick = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }

    fun save(newOrder: List<String>) {
        draft = newOrder
        onSaveOrder(ao.encode(ao.merge(newOrder, ao.parse(savedNow.value))))
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 6.dp
        val perRow = columns.coerceIn(1, 4)
        val cols = if (maxWidth >= 600.dp) perRow + 2 else perRow
        // A little slack: with exact division the fourth tile can miss by a rounding error and wrap to a new row.
        val tileWidth = (maxWidth - gap * (cols - 1) - 2.dp) / cols
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap), maxItemsInEachRow = cols) {
            order.mapNotNull { id -> cards.firstOrNull { it.id == id } }.forEach { c ->
                key(c.id) {
                    Box(Modifier.width(tileWidth).fillMaxRowHeight()
                        .onGloballyPositioned { bounds[c.id] = it.boundsInRoot() }
                        // Screen-reader users cannot drag: give them the same moves as actions while arranging.
                        .semantics(mergeDescendants = true) {
                            if (editing) customActions = listOf(
                                CustomAccessibilityAction(com.minimart.pos.util.Lang.t("Move earlier", "تقديم")) { save(ao.moveBy(orderNow.value, c.id, -1)); true },
                                CustomAccessibilityAction(com.minimart.pos.util.Lang.t("Move later", "تأخير")) { save(ao.moveBy(orderNow.value, c.id, 1)); true },
                                CustomAccessibilityAction(com.minimart.pos.util.Lang.t("Hide tile", "إخفاء")) { onHide(c.id); true })
                        }
                        // Tap: pick this tile up, or put the picked one down in this place.
                        .pointerInput(c.id, editing) {
                            if (!editing) return@pointerInput
                            detectTapGestures(onTap = {
                                val picked = pickedId
                                when {
                                    picked == null -> { pickedId = c.id; tick() }
                                    picked == c.id -> pickedId = null
                                    else -> { save(ao.moveTo(orderNow.value, picked, c.id)); pickedId = null; tick() }
                                }
                            })
                        }
                        // Drag: starts as soon as the finger moves, so no waiting for a long press.
                        .pointerInput(c.id, editing) {
                            if (!editing) return@pointerInput
                            detectDragGestures(
                                onDragStart = { dragId = c.id; pickedId = null; tick() },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val mine = bounds[c.id]
                                    if (mine != null) {
                                        val finger = mine.topLeft + change.position
                                        val current = orderNow.value
                                        val over = current.firstOrNull { it != c.id && bounds[it]?.contains(finger) == true }
                                        if (over != null) draft = ao.moveTo(current, c.id, over)
                                    }
                                },
                                onDragEnd = {
                                    dragId = null
                                    onSaveOrder(ao.encode(ao.merge(orderNow.value, ao.parse(savedNow.value))))
                                },
                                onDragCancel = { dragId = null }
                            )
                        }
                    ) {
                        DashActionCard(c.title, c.sub, c.icon, c.bg, c.glow, editing,
                            dragging = dragId == c.id, selected = pickedId == c.id,
                            onClick = c.action, onLongClick = onStartEditing, roomy = cols <= 2, badge = badges[c.id] ?: 0, stretch = true)
                        if (editing) DashBadge { onHide(c.id) }
                    }
                }
            }
        }
    }
}

/** Icon tile + label + value, used on the right side of the Home summary card. */
@Composable
private fun SummaryStat(icon: ImageVector, glow: Color, label: String, value: String,
    onClick: () -> Unit, interaction: MutableInteractionSource) {
    Row(modifier = Modifier.fillMaxWidth()
        .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = interaction, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(12.dp)).background(glow.copy(0.3f)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = glow, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = White.copy(0.85f), fontSize = 11.sp, fontWeight = FontWeight.Medium,
                maxLines = 2, lineHeight = 13.sp)
            Text(value, color = White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DashAlert(icon: ImageVector, glow: Color, bg: Color,
    title: String, sub: String, action: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)
        .clip(RoundedCornerShape(16.dp)).background(DT.tone(bg, glow))
        .border(1.dp, glow.copy(0.25f), RoundedCornerShape(16.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(glow.copy(0.15f)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (DT.light) androidx.compose.ui.graphics.lerp(glow, Color.Black, 0.45f) else glow, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(sub, color = Sub, fontSize = 11.sp)
            }
            Box(modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(glow.copy(0.15f))
                .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = action)
                .padding(horizontal = 12.dp, vertical = 7.dp)) {
                Text(tr(com.minimart.pos.R.string.view), color = if (DT.light) androidx.compose.ui.graphics.lerp(glow, Color.Black, 0.5f) else glow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun BoxScope.DashBadge(onRemove: () -> Unit) {
    // 48dp touch target around a 20dp visual badge, tucked into the corner so most of the tile stays free to drag.
    // It must not reach the middle of the tile even on a narrow phone (75dp tiles), or tapping a tile to pick it up hides it.
    Box(Modifier.align(Alignment.TopEnd).offset(x = 14.dp, y = (-14).dp).size(48.dp)
        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = tr(com.minimart.pos.R.string.dash_hide_card), onClick = onRemove),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(20.dp).clip(CircleShape).background(RedGlow), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Close, Lang.t("Hide card", "إخفاء البطاقة"), tint = White, modifier = Modifier.size(12.dp))
        }
    }
}


package com.minimart.pos.ui

import com.minimart.pos.util.Lang
import com.minimart.pos.ui.components.Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minimart.pos.ui.theme.DT
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.minimart.pos.data.repository.SettingsRepository
import com.minimart.pos.printer.ThermalPrinter
import com.minimart.pos.ui.screen.*
import com.minimart.pos.util.RoleManager
import com.minimart.pos.util.SessionManager
import com.minimart.pos.util.AuditLogger
import com.minimart.pos.data.entity.UserRole
import androidx.hilt.navigation.compose.hiltViewModel
import com.minimart.pos.ui.viewmodel.AuthViewModel
import com.minimart.pos.ui.viewmodel.CartViewModel

object Routes {
    const val LOGIN     = "login"
    const val DASHBOARD = "dashboard"
    const val SCANNER   = "scanner"
    const val CHECKOUT  = "checkout"
    const val RECEIPT   = "receipt/{saleId}"
    const val PRODUCTS  = "products"
    const val INVENTORY = "inventory"
    const val REPORTS   = "reports"
    const val PROFIT_LOSS = "profit_loss"
    const val CASHIER_REPORT = "cashier_report"
    const val CASH_FLOW = "cash_flow"
    const val ACCOUNTS  = "accounts"
    const val ASSISTANT = "assistant"
    const val BRANCHES  = "branches"
    const val PRODUCT_IMPORT = "product_import"
    const val SUPPLIER_LEDGER = "supplier_ledger"
    const val EXPENSES  = "expenses"
    const val SALES_HISTORY = "sales_history"
    const val LOW_STOCK     = "low_stock"
    const val CUSTOMERS     = "customers"
    const val CREDIT_OVERVIEW = "credit_overview"
    const val USERS     = "users"
    const val SHIFTS    = "shifts"
    const val SETTINGS  = "settings"
    const val MPESA     = "mpesa_payments"
    const val ANALYTICS = "analytics"
    const val STOCK_INSIGHTS = "stock_insights"
    const val STOCK_CONTROL = "stock_control"
    const val PURCHASING = "purchasing"
    const val LABELS = "labels"
    const val CUSTOMER_DISPLAY = "customer_display"
    const val ACTIVITY_LOG = "activity_log"
    const val UNITS = "units"
    const val TODAY = "today"
    const val HEALTH = "store_health"
    const val HARDWARE = "hardware"
    const val SETUP = "setup"
    const val SUPPLIERS = "suppliers"
    const val PURCHASE_ORDER = "purchase_order/{poId}"
    fun purchaseOrder(poId: Long) = "purchase_order/$poId"
    fun receipt(saleId: Long) = "receipt/$saleId"
}

private val NavBg: Color get() = DT.NavBg
private val NavSel: Color get() = DT.Teal
private val NavUnsel: Color get() = DT.NavUnsel
private val NavSurface: Color get() = DT.NavSurface

// Routes that should show the bottom nav
private val mainRoutes = setOf(
    Routes.DASHBOARD, Routes.PRODUCTS, Routes.INVENTORY, Routes.EXPENSES
)

@Composable
fun MiniMartNavGraph(
    settingsRepo: SettingsRepository,
    printer: ThermalPrinter,
    darkMode: Boolean,
    // Set when the cashier taps a low-stock / expiry notification (see MainActivity).
    pendingRoute: String? = null,
    onPendingRouteConsumed: () -> Unit = {}
) {
    val navController = rememberNavController()
    val authVm: AuthViewModel = hiltViewModel()
    val sessionVm: com.minimart.pos.ui.viewmodel.SessionViewModel = hiltViewModel()
    val authState by authVm.uiState.collectAsStateWithLifecycle()
    val sessionExpired by sessionVm.sessionManager.isExpired.collectAsStateWithLifecycle()
    // Used by AccessGuard when a screen is not allowed. Signing out clears the user first, which makes
    // every guarded screen (Settings, Users…) look "forbidden" for a moment; popping the back stack then
    // removed the login screen that logout had just navigated to, leaving a blank, hung screen.
    val guardBack: () -> Unit = {
        if (authState.isLoggedIn) {
            if (navController.previousBackStackEntry != null) navController.popBackStack()
            // Nothing to go back to (screen restored or opened directly): land on Home, never a blank page.
            else navController.navigate(Routes.DASHBOARD) { popUpTo(0) { inclusive = true } }
        }
    }

    // Opening the app from Recents after Android ended its process restores the last screen
    // (Settings, Reports...), but the signed-in user lives only in memory. Guarded screens then saw
    // "no access", bounced back to nothing and showed a blank page — and anything unguarded was
    // reachable without the PIN. Not signed in on any screen but the PIN screen means: go to the PIN screen.
    val routeNow = navController.currentBackStackEntryAsState().value?.destination?.route
    LaunchedEffect(authState.isLoggedIn, routeNow) {
        if (!authState.isLoggedIn && routeNow != null && routeNow != Routes.LOGIN) {
            navController.navigate(Routes.LOGIN) { popUpTo(0) { inclusive = true } }
        }
    }

    // Auto-logout on session expiry
    LaunchedEffect(sessionExpired) {
        if (sessionExpired && authState.isLoggedIn) {
            sessionVm.onSessionExpired(authState.currentUser?.username ?: "")
            authVm.logout()
            // The timeout used to sign the user out in state only — the screen stayed open and
            // usable. Send them back to the PIN screen like a manual logout does.
            navController.navigate(Routes.LOGIN) { popUpTo(0) { inclusive = true } }
        }
    }
    // A fresh sign-in starts a fresh idle window.
    LaunchedEffect(authState.isLoggedIn) { if (authState.isLoggedIn) sessionVm.onUserActivity() }
    if (authState.isLoggedIn && authState.mustChangePin) {
        var newPin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = {},
            title = { Text(Lang.t("Set a new PIN", "عيّن رمزًا سريًا جديدًا")) },
            text = {
                Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    Text(Lang.t("You signed in with the default PIN (1234). Choose a new PIN to protect this till.", "سجّلت الدخول بالرمز الافتراضي (1234). اختر رمزًا جديدًا لحماية هذا الصندوق."))
                    OutlinedTextField(newPin, { newPin = it.filter(Char::isDigit).take(8) }, label = { Text(androidx.compose.ui.res.stringResource(com.minimart.pos.R.string.new_pin)) },
                        singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword))
                    OutlinedTextField(confirmPin, { confirmPin = it.filter(Char::isDigit).take(8) }, label = { Text(androidx.compose.ui.res.stringResource(com.minimart.pos.R.string.confirm_pin)) },
                        singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword))
                    authState.pinChangeError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { authVm.changeOwnPin(newPin, confirmPin) }) { Text(Lang.t("Save PIN", "حفظ الرمز")) } }
        )
    }
    val cartVm: CartViewModel = hiltViewModel()

    val storeName by settingsRepo.storeName.collectAsStateWithLifecycle("My MiniMart")
    val currency   by settingsRepo.currency.collectAsStateWithLifecycle("KES")
    val footer     by settingsRepo.receiptFooter.collectAsStateWithLifecycle("Thank you!")
    val receiptProfile by settingsRepo.receiptProfile.collectAsStateWithLifecycle(com.minimart.pos.util.ReceiptProfile())

    val navBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStack?.destination?.route
    // Never over the PIN screen: when the cashier is signed out (manual logout, timeout, process restore) the bar goes away at once,
    // even in the frames before the route changes, so it cannot cover the keypad's bottom row.
    val showBottomNav = authState.isLoggedIn && currentRoute != Routes.LOGIN && currentRoute in mainRoutes

    // Notification deep link. Waits until the cashier is signed in and past the login screen,
    // so a tap can never bypass the PIN; the cart and back stack of an open sale stay intact.
    LaunchedEffect(pendingRoute, authState.isLoggedIn, authState.mustChangePin, currentRoute) {
        if (pendingRoute != null && authState.isLoggedIn && !authState.mustChangePin &&
            currentRoute != null && currentRoute != Routes.LOGIN) {
            when (pendingRoute) {
                "inventory" -> navController.navigate(Routes.INVENTORY) { launchSingleTop = true }
                "reports" -> navController.navigate(Routes.REPORTS) { launchSingleTop = true }
                "settings" -> navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
            }
            onPendingRouteConsumed()
        }
    }

    // First launch of a brand-new shop: offer the short setup wizard once, to the owner, after the PIN is set.
    val setupVm: com.minimart.pos.ui.viewmodel.SetupViewModel = hiltViewModel()
    var setupChecked by remember { mutableStateOf(false) }
    LaunchedEffect(authState.isLoggedIn, authState.mustChangePin, currentRoute) {
        if (!setupChecked && authState.isLoggedIn && !authState.mustChangePin && currentRoute == Routes.DASHBOARD) {
            setupChecked = true
            if (setupVm.shouldShow(authState.currentUser?.role == UserRole.OWNER))
                navController.navigate(Routes.SETUP) { launchSingleTop = true }
        }
    }

    Scaffold(
        containerColor = NavBg,
        bottomBar = {
            if (showBottomNav) {
                BottomNavBar(
                    currentRoute  = currentRoute,
                    cartItemCount = cartVm.uiState.collectAsStateWithLifecycle().value.itemCount,
                    onHome        = { navController.navigate(Routes.DASHBOARD) { launchSingleTop = true; restoreState = true } },
                    onProducts    = { navController.navigate(Routes.PRODUCTS) { launchSingleTop = true } },
                    onScan        = { navController.navigate(Routes.SCANNER) { launchSingleTop = true } },
                    onExpenses    = { navController.navigate(Routes.EXPENSES) { launchSingleTop = true } },
                    onInventory   = { navController.navigate(Routes.INVENTORY) { launchSingleTop = true } }
                )
            }
        }
    ) { innerPadding ->
        // consumeWindowInsets: screens inside (Checkout, Receipt, Cart) also call
        // navigationBarsPadding()/imePadding(); without this the nav-bar inset was applied twice.
        // Every screen paints its own dark DT background regardless of the theme's light/dark
        // mode, so text that doesn't name a colour must default to a light one (otherwise it was
        // near-black on near-black whenever Dark mode was off in Settings).
        CompositionLocalProvider(LocalContentColor provides com.minimart.pos.ui.theme.DT.OnSurface) {
        Box(modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)) {
            NavHost(
        navController = navController,
        startDestination = Routes.LOGIN,
        enterTransition = { slideInHorizontally(tween(280)) { it / 3 } + fadeIn(tween(280)) },
        exitTransition = { slideOutHorizontally(tween(280)) { -it / 3 } + fadeOut(tween(280)) },
        popEnterTransition = { slideInHorizontally(tween(280)) { -it / 3 } + fadeIn(tween(280)) },
        popExitTransition = { slideOutHorizontally(tween(280)) { it / 3 } + fadeOut(tween(280)) }
    ) {

                composable(Routes.LOGIN) {
                    LaunchedEffect(authState.isLoggedIn) {
                        if (authState.isLoggedIn) navController.navigate(Routes.DASHBOARD) {
                            popUpTo(Routes.LOGIN) { inclusive = true }
                        }
                    }
                    LoginScreen(onLoginSuccess = {
                        navController.navigate(Routes.DASHBOARD) { popUpTo(Routes.LOGIN) { inclusive = true } }
                    })
                }

                composable(Routes.DASHBOARD) {
                    DashboardScreen(
                        onNavigateToScanner      = { navController.navigate(Routes.SCANNER) { launchSingleTop = true } },
                        onNavigateToProducts     = { navController.navigate(Routes.PRODUCTS) { launchSingleTop = true } },
                        onNavigateToInventory    = { navController.navigate(Routes.INVENTORY) { launchSingleTop = true } },
                        onNavigateToReports      = { navController.navigate(Routes.REPORTS) { launchSingleTop = true } },
                        onNavigateToExpenses     = { navController.navigate(Routes.EXPENSES) { launchSingleTop = true } },
                        onNavigateToSettings     = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                        onNavigateToSalesHistory = { navController.navigate(Routes.SALES_HISTORY) { launchSingleTop = true } },
                        onNavigateToLowStock     = { navController.navigate(Routes.LOW_STOCK) { launchSingleTop = true } },
                        onNavigateToCustomers    = { navController.navigate(Routes.CUSTOMERS) { launchSingleTop = true } },
                        onNavigateToCreditOverview = { navController.navigate(Routes.CREDIT_OVERVIEW) { launchSingleTop = true } },
                        onNavigateToMpesa        = { navController.navigate(Routes.MPESA) { launchSingleTop = true } },
                        onNavigateToAnalytics    = { navController.navigate(Routes.ANALYTICS) { launchSingleTop = true } },
                        onNavigateToAssistant    = { navController.navigate(Routes.ASSISTANT) { launchSingleTop = true } },
                        onNavigateToStockInsights = { navController.navigate(Routes.STOCK_INSIGHTS) { launchSingleTop = true } },
                        onNavigateToPurchasing   = { navController.navigate(Routes.PURCHASING) { launchSingleTop = true } },
                        onNavigateToLabels       = { navController.navigate(Routes.LABELS) { launchSingleTop = true } },
                        onNavigateToCustomerDisplay = { navController.navigate(Routes.CUSTOMER_DISPLAY) { launchSingleTop = true } },
                        onNavigateToActivityLog  = { navController.navigate(Routes.ACTIVITY_LOG) { launchSingleTop = true } },
                        onNavigateToToday        = { navController.navigate(Routes.TODAY) { launchSingleTop = true } },
                        onNavigateToHealth       = { navController.navigate(Routes.HEALTH) { launchSingleTop = true } },
                        currentRole              = authState.currentUser?.role,
                        currentUserName          = authState.currentUser?.displayName,
                        settingsRepo             = settingsRepo
                    )
                }

                composable(Routes.SCANNER) {
                    ScannerCartScreen(
                        onNavigateToCheckout = { navController.navigate(Routes.CHECKOUT) { launchSingleTop = true } },
                        onBack = { navController.popBackStack() },
                        canAddProducts = RoleManager.canEditPrices(authState.currentUser?.role),
                        vm = cartVm
                    )
                }

                composable(Routes.CHECKOUT) {
                    CheckoutScreen(
                        onSaleComplete = { saleId ->
                            navController.navigate(Routes.receipt(saleId)) { popUpTo(Routes.SCANNER) { inclusive = true } }
                        },
                        onBack = { navController.popBackStack() },
                        vm = cartVm,
                        canApplyDiscounts = RoleManager.canApplyDiscounts(authState.currentUser?.role),
                        discountNeedsApproval = !RoleManager.canApplyDiscounts(authState.currentUser?.role)
                    )
                }

                composable(Routes.RECEIPT, arguments = listOf(navArgument("saleId") { type = NavType.LongType })) { back ->
                    val saleId = back.arguments?.getLong("saleId") ?: 0L
                    ReceiptScreen(
                        saleId        = saleId,
                        onNewSale     = { cartVm.clearCart(); navController.navigate(Routes.SCANNER) { popUpTo(Routes.DASHBOARD) } },
                        onDashboard   = { cartVm.clearCart(); navController.navigate(Routes.DASHBOARD) { popUpTo(Routes.DASHBOARD) { inclusive = true } } },
                        printer       = printer,
                        storeName     = storeName,
                        currency      = currency,
                        footerMessage = footer,
                        profile       = receiptProfile,
                        cashierName   = authState.currentUser?.displayName ?: "Cashier",
                        canManageSales = RoleManager.canVoidSales(authState.currentUser?.role),
                        salesNeedApproval = !RoleManager.canVoidSales(authState.currentUser?.role)
                    )
                }

                composable(Routes.PRODUCTS)  { ProductListScreen(onBack = { navController.popBackStack() }, canEditPrices = RoleManager.canEditPrices(authState.currentUser?.role), currency = currency) }
                composable(Routes.INVENTORY) { InventoryScreen(onBack = { navController.popBackStack() }, canEditPrices = RoleManager.canEditPrices(authState.currentUser?.role), currency = currency,
                    onInsights = { navController.navigate(Routes.STOCK_INSIGHTS) { launchSingleTop = true } },
                    onStockControl = { navController.navigate(Routes.STOCK_CONTROL) { launchSingleTop = true } },
                    onUnits = { navController.navigate(Routes.UNITS) { launchSingleTop = true } }) }
                composable(Routes.UNITS) {
                    AccessGuard(
                        hasAccess = RoleManager.canEditPrices(authState.currentUser?.role),
                        onBack = guardBack
                    ) { UomScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.ANALYTICS) {
                    AccessGuard(
                        hasAccess = RoleManager.canViewReports(authState.currentUser?.role),
                        onBack = guardBack
                    ) { AnalyticsScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.LABELS) {
                    AccessGuard(
                        hasAccess = RoleManager.canEditPrices(authState.currentUser?.role),
                        onBack = guardBack
                    ) { LabelPrintScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.ACTIVITY_LOG) {
                    AccessGuard(
                        hasAccess = RoleManager.canManageUsers(authState.currentUser?.role),
                        onBack = guardBack
                    ) { ActivityLogScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.TODAY) {
                    AccessGuard(
                        hasAccess = RoleManager.canViewReports(authState.currentUser?.role),
                        onBack = guardBack
                    ) {
                        TodayScreen(
                            onBack = { navController.popBackStack() },
                            onOpenHealth = { navController.navigate(Routes.HEALTH) { launchSingleTop = true } },
                            onOpenShifts = { navController.navigate(Routes.SHIFTS) { launchSingleTop = true } }
                        )
                    }
                }
                composable(Routes.HEALTH) {
                    AccessGuard(
                        hasAccess = RoleManager.canAccessSettings(authState.currentUser?.role),
                        onBack = guardBack
                    ) {
                        StoreHealthScreen(
                            onBack = { navController.popBackStack() },
                            onAction = { a -> healthTarget(a)?.let { r -> navController.navigate(r) { launchSingleTop = true } } },
                            onOpenHardware = { navController.navigate(Routes.HARDWARE) { launchSingleTop = true } }
                        )
                    }
                }
                composable(Routes.HARDWARE) {
                    AccessGuard(
                        hasAccess = RoleManager.canAccessSettings(authState.currentUser?.role),
                        onBack = guardBack
                    ) { HardwareScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.SETUP) {
                    SetupWizardScreen(onFinished = { openProducts ->
                        navController.navigate(if (openProducts) Routes.PRODUCTS else Routes.DASHBOARD) {
                            popUpTo(Routes.SETUP) { inclusive = true }
                        }
                    })
                }
                composable(Routes.CUSTOMER_DISPLAY) {
                    CustomerDisplayScreen(onExit = { navController.popBackStack() })
                }
                composable(Routes.PURCHASING) {
                    AccessGuard(
                        hasAccess = RoleManager.canEditPrices(authState.currentUser?.role),
                        onBack = guardBack
                    ) {
                        PurchaseOrdersScreen(
                            onBack = { navController.popBackStack() },
                            onSuppliers = { navController.navigate(Routes.SUPPLIERS) { launchSingleTop = true } },
                            onOpenOrder = { id -> navController.navigate(Routes.purchaseOrder(id)) { launchSingleTop = true } },
                            currency = currency
                        )
                    }
                }
                composable(Routes.SUPPLIERS) {
                    AccessGuard(
                        hasAccess = RoleManager.canEditPrices(authState.currentUser?.role),
                        onBack = guardBack
                    ) { SuppliersScreen(onBack = { navController.popBackStack() }, currency = currency) }
                }
                composable(Routes.PURCHASE_ORDER, arguments = listOf(navArgument("poId") { type = NavType.LongType })) {
                    AccessGuard(
                        hasAccess = RoleManager.canEditPrices(authState.currentUser?.role),
                        onBack = guardBack
                    ) { PurchaseOrderEditorScreen(onBack = { navController.popBackStack() }, currency = currency) }
                }
                composable(Routes.STOCK_CONTROL) {
                    // Counting and recording losses are open to all staff; approving and reviewing are checked by role inside.
                    StockControlScreen(
                        onBack = { navController.popBackStack() },
                        userName = authState.currentUser?.displayName ?: authState.currentUser?.username ?: "",
                        canReview = RoleManager.canAdjustStock(authState.currentUser?.role)
                    )
                }
                composable(Routes.STOCK_INSIGHTS) {
                    AccessGuard(
                        hasAccess = RoleManager.canEditPrices(authState.currentUser?.role),
                        onBack = guardBack
                    ) { InventoryInsightsScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.REPORTS)   {
                    // Bug fix: this route had NO AccessGuard at all, unlike Settings
                    // right below it — any logged-in user, including Cashier, who
                    // navigated here directly (deep link, back-stack manipulation)
                    // could view full business reports and analytics with no role
                    // check whatsoever.
                    AccessGuard(
                        hasAccess = com.minimart.pos.util.RoleManager.canViewReports(authState.currentUser?.role),
                        onBack = guardBack
                    ) { ReportsScreen(onBack = { navController.popBackStack() },
                        onProfitLoss = { navController.navigate(Routes.PROFIT_LOSS) { launchSingleTop = true } },
                        onCashiers = { navController.navigate(Routes.CASHIER_REPORT) { launchSingleTop = true } },
                        onCashFlow = { navController.navigate(Routes.CASH_FLOW) { launchSingleTop = true } },
                        onAccounts = { navController.navigate(Routes.ACCOUNTS) { launchSingleTop = true } },
                        onAssistant = { navController.navigate(Routes.ASSISTANT) { launchSingleTop = true } },
                        onBranches = { navController.navigate(Routes.BRANCHES) { launchSingleTop = true } },
                        onSupplierBalances = { navController.navigate(Routes.SUPPLIER_LEDGER) { launchSingleTop = true } }) }
                }
                composable(Routes.PRODUCT_IMPORT) {
                    AccessGuard(hasAccess = RoleManager.canAddProducts(authState.currentUser?.role), onBack = guardBack) { ProductImportScreen(onBack = { navController.popBackStack() }, userName = authState.currentUser?.displayName ?: "") }
                }
                composable(Routes.BRANCHES) {
                    AccessGuard(hasAccess = RoleManager.canManageUsers(authState.currentUser?.role), onBack = guardBack) { BranchesScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.ASSISTANT) {
                    AccessGuard(hasAccess = com.minimart.pos.util.RoleManager.canViewReports(authState.currentUser?.role), onBack = guardBack) { AssistantScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.ACCOUNTS) {
                    AccessGuard(hasAccess = com.minimart.pos.util.RoleManager.canViewReports(authState.currentUser?.role), onBack = guardBack) { AccountingScreen(onBack = { navController.popBackStack() }, userName = authState.currentUser?.displayName ?: authState.currentUser?.username ?: "", isOwner = RoleManager.canManageUsers(authState.currentUser?.role)) }
                }
                composable(Routes.CASH_FLOW) {
                    AccessGuard(hasAccess = com.minimart.pos.util.RoleManager.canViewReports(authState.currentUser?.role), onBack = guardBack) { CashFlowScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.SUPPLIER_LEDGER) {
                    AccessGuard(hasAccess = com.minimart.pos.util.RoleManager.canViewReports(authState.currentUser?.role), onBack = guardBack) { SupplierLedgerScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.CASHIER_REPORT) {
                    AccessGuard(
                        hasAccess = com.minimart.pos.util.RoleManager.canViewReports(authState.currentUser?.role),
                        onBack = guardBack
                    ) { CashierReportScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.PROFIT_LOSS) {
                    AccessGuard(
                        hasAccess = com.minimart.pos.util.RoleManager.canViewReports(authState.currentUser?.role),
                        onBack = guardBack
                    ) { ProfitLossScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.MPESA) {
                    MpesaPaymentsScreen(
                        onBack = { navController.popBackStack() },
                        canManage = com.minimart.pos.util.RoleManager.canViewReports(authState.currentUser?.role),
                        userName = authState.currentUser?.displayName.orEmpty()
                    )
                }
                composable(Routes.EXPENSES)  { ExpenseScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.SALES_HISTORY) {
                    SalesHistoryScreen(
                        onBack = { navController.popBackStack() },
                        onSaleClick = { saleId -> navController.navigate(Routes.receipt(saleId)) },
                        currency = currency,
                        currentRole = authState.currentUser?.role
                    )
                }
                composable(Routes.LOW_STOCK) {
                    LowStockScreen(onBack = { navController.popBackStack() })
                }
                composable(Routes.CUSTOMERS) {
                    CustomerScreen(onBack = { navController.popBackStack() }, currency = currency)
                }
                composable(Routes.CREDIT_OVERVIEW) {
                    CreditOverviewScreen(onBack = { navController.popBackStack() }, currency = currency)
                }
                composable(Routes.USERS)     {
                    // Bug fix: this route had NO AccessGuard at all — the most severe
                    // instance of this bug, since User Management is Owner-only and
                    // includes the ability to add/remove users and reset other
                    // accounts' PINs. Any logged-in Cashier who navigated here directly
                    // could manage every account in the system with no role check.
                    AccessGuard(
                        hasAccess = com.minimart.pos.util.RoleManager.canManageUsers(authState.currentUser?.role),
                        onBack = guardBack
                    ) { UserManagementScreen(onBack = { navController.popBackStack() }) }
                }
                composable(Routes.SHIFTS)    {
                    ShiftScreen(
                        onBack = { navController.popBackStack() },
                        canEndDay = RoleManager.canManageShifts(authState.currentUser?.role),
                        onEndOfDayAction = { a -> healthTarget(a)?.let { r -> navController.navigate(r) { launchSingleTop = true } } }
                    )
                }

                composable(Routes.SETTINGS) {
                    AccessGuard(
                        hasAccess = com.minimart.pos.util.RoleManager.canAccessSettings(authState.currentUser?.role),
                        onBack = guardBack
                    ) {
                        SettingsScreen(
                            onBack       = { navController.popBackStack() },
                            onShifts     = { navController.navigate(Routes.SHIFTS) { launchSingleTop = true } },
                            onProductImport = { navController.navigate(Routes.PRODUCT_IMPORT) { launchSingleTop = true } },
                            onUsers      = { navController.navigate(Routes.USERS) { launchSingleTop = true } },
                            onLogout     = {
                                authVm.logout()
                                navController.navigate(Routes.LOGIN) { popUpTo(0) { inclusive = true } }
                            },
                            settingsRepo  = settingsRepo,
                            printer       = printer,
                            currentRole   = authState.currentUser?.role,
                            currentUserName = authState.currentUser?.displayName
                        )
                    }
                }
            }
        }
        }   // CompositionLocalProvider
    }
}

// ─── Bottom Nav Bar ───────────────────────────────────────────────────────────

@Composable
private fun BottomNavBar(
    currentRoute: String?,
    cartItemCount: Int = 0,
    onHome: () -> Unit,
    onProducts: () -> Unit,
    onScan: () -> Unit,
    onExpenses: () -> Unit,
    onInventory: () -> Unit
) {
    Box(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp)) {
        // Floating rounded bar
        Box(modifier = Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
            .clip(RoundedCornerShape(30.dp))
            .background(NavSurface)
            .border(1.dp, DT.NavBorder, RoundedCornerShape(30.dp))) {
            Row(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                NavItem(Icons.Default.Home, androidx.compose.ui.res.stringResource(com.minimart.pos.R.string.nav_home),      currentRoute == Routes.DASHBOARD, onHome)
                NavItem(Icons.Default.Inventory2, androidx.compose.ui.res.stringResource(com.minimart.pos.R.string.nav_products),  currentRoute == Routes.PRODUCTS,  onProducts)
                Spacer(Modifier.width(76.dp))
                NavItem(Icons.Default.Store, androidx.compose.ui.res.stringResource(com.minimart.pos.R.string.nav_inventory), currentRoute == Routes.INVENTORY, onInventory)
                NavItem(Icons.Default.Receipt, androidx.compose.ui.res.stringResource(com.minimart.pos.R.string.nav_expenses),  currentRoute == Routes.EXPENSES,  onExpenses)
            }
        }
        // Raised center scan button: accent ring around a filled disc. The cart badge is a sibling of
        // the disc (not inside it), otherwise the disc's circular clip cut the badge off.
        Box(modifier = Modifier.size(78.dp).align(Alignment.TopCenter).offset(y = (-6).dp)) {
            Box(modifier = Modifier.fillMaxSize()
                .shadow(14.dp, CircleShape, ambientColor = NavSel, spotColor = NavSel)
                .clip(CircleShape)
                .background(DT.Bg)
                .border(2.dp, NavSel.copy(0.7f), CircleShape)
                .padding(7.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(DT.TealLight, NavSel)))
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = androidx.compose.ui.res.stringResource(com.minimart.pos.R.string.nav_scan_label), onClick = onScan),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Default.QrCode2, androidx.compose.ui.res.stringResource(com.minimart.pos.R.string.nav_scan), tint = DT.Bg, modifier = Modifier.size(32.dp))
            }
            if (cartItemCount > 0) {
                Box(modifier = Modifier.align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(DT.Red)
                    .border(1.5.dp, DT.NavSurface, CircleShape),
                    contentAlignment = Alignment.Center) {
                    com.minimart.pos.ui.components.Text(
                        text = if (cartItemCount > 9) "9+" else cartItemCount.toString(),
                        color = Color.White, fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.NavItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.15f else 1f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
        label = "navScale"
    )
    val iconTint = if (selected) NavSel else NavUnsel
    Column(
        modifier = Modifier.weight(1f).fillMaxHeight()
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.Tab,
                indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = iconTint,
            modifier = Modifier.size(26.dp).graphicsLayer { scaleX = iconScale; scaleY = iconScale })
        Spacer(Modifier.height(3.dp))
        Text(label, color = iconTint, fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
        // Active-tab underline
        Box(Modifier.padding(top = 3.dp).width(if (selected) 30.dp else 0.dp).height(3.dp)
            .clip(RoundedCornerShape(2.dp)).background(NavSel))
    }
}


// ─── Role-based access guard ─────────────────────────────────────────────────
@Composable
private fun AccessGuard(
    hasAccess: Boolean,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    if (hasAccess) {
        content()
    } else {
        // Bounce back and show snackbar (handled by caller)
        LaunchedEffect(Unit) { onBack() }
    }
}

/** Where a "fix it" button from Store health or End of day should take the user; null = handled in place. */
private fun healthTarget(a: com.minimart.pos.util.HealthAction): String? = when (a) {
    com.minimart.pos.util.HealthAction.BACKUP, com.minimart.pos.util.HealthAction.SYNC,
    com.minimart.pos.util.HealthAction.SETTINGS -> Routes.SETTINGS
    com.minimart.pos.util.HealthAction.MPESA -> Routes.MPESA
    com.minimart.pos.util.HealthAction.LOW_STOCK -> Routes.LOW_STOCK
    com.minimart.pos.util.HealthAction.SHIFTS -> Routes.SHIFTS
    com.minimart.pos.util.HealthAction.USERS -> Routes.USERS
    com.minimart.pos.util.HealthAction.DATA_CHECK, com.minimart.pos.util.HealthAction.NONE -> null
}

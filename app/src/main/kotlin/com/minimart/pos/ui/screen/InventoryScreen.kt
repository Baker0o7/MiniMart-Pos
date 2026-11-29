package com.minimart.pos.ui.screen

import com.minimart.pos.util.Lang
import com.minimart.pos.ui.components.Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.minimart.pos.data.entity.Product
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.ProductViewModel
import java.util.Locale

@Composable
fun InventoryScreen(
    onBack: () -> Unit,
    canEditPrices: Boolean = true,
    currency: String = "KES",
    onInsights: (() -> Unit)? = null,
    onStockControl: (() -> Unit)? = null,
    onUnits: (() -> Unit)? = null,
    vm: ProductViewModel = hiltViewModel()
) {
    val products by vm.products.collectAsStateWithLifecycle()
    val uomVm: com.minimart.pos.ui.viewmodel.UomViewModel = hiltViewModel()
    val packsByProduct by uomVm.packs.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedCat by vm.selectedCategory.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val lowStock by vm.lowStockProducts.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    var editProduct by remember { mutableStateOf<Product?>(null) }
    var showStockDialog by remember { mutableStateOf<Product?>(null) }
    var lowOnly by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.successMessage) {
        if (uiState.successMessage != null) { kotlinx.coroutines.delay(2500); vm.clearMessages() }
    }
    // Errors (duplicate barcode, "cannot remove more than stock", ...) stay a little longer.
    LaunchedEffect(uiState.error) {
        if (uiState.error != null) { kotlinx.coroutines.delay(4000); vm.clearMessages() }
    }

    val lowIds = remember(lowStock) { lowStock.map { it.id }.toSet() }
    val shown = remember(products, lowOnly, lowIds) {
        if (lowOnly) products.filter { it.id in lowIds } else products
    }
    // Value of the stock currently listed, at cost (weighed products are costed per kg).
    val stockValue = remember(shown) {
        shown.sumOf { (if (it.isWeighed) it.stockKg else it.stock.toDouble().coerceAtLeast(0.0)) * it.costPrice }
    }

    Box(modifier = Modifier.fillMaxSize().background(DT.Bg)) {
        Column(modifier = Modifier.fillMaxSize()) {
            GradientHeader(
                title = tr(com.minimart.pos.R.string.inventory),
                subtitle = Lang.t("${products.size} products • ${lowStock.size} low stock", "${products.size} منتجًا • ${lowStock.size} منخفض المخزون"),
                onBack = onBack,
                actions = {
                    if (canEditPrices && onUnits != null) {
                        HeaderPillButton(Lang.t("Units", "الوحدات"), Icons.Default.Straighten, onUnits)
                        Spacer(Modifier.width(8.dp))
                    }
                    if (onStockControl != null) {
                        HeaderPillButton(Lang.t("Stock control", "التحكم بالمخزون"), Icons.Default.FactCheck, onStockControl)
                        Spacer(Modifier.width(8.dp))
                    }
                    if (canEditPrices && onInsights != null) {
                        HeaderPillButton(Lang.t("Insights", "تحليلات"), Icons.Default.Insights, onInsights)
                        Spacer(Modifier.width(8.dp))
                    }
                    if (canEditPrices) HeaderPillButton("Add", Icons.Default.Add) { editProduct = null; showAddDialog = true }
                }
            )

            FeedbackBanner(
                message = uiState.error ?: uiState.successMessage,
                isError = uiState.error != null,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)
            )

            // ── Summary tiles ─────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SummaryTile(Lang.t("Listed", "المعروضة"), shown.size.toString(), DT.TealLight, Modifier.weight(1f))
                SummaryTile(Lang.t("Low stock", "مخزون منخفض"), lowStock.size.toString(),
                    if (lowStock.isEmpty()) DT.Green else DT.Amber, Modifier.weight(1f))
                if (canEditPrices) {
                    SummaryTile(Lang.t("Stock value", "قيمة المخزون"), "$currency ${String.format(Locale.US, "%,.0f", stockValue)}",
                        DT.OnSurface, Modifier.weight(1.6f))
                }
            }

            // ── Search ────────────────────────────────────────────────────────
            OutlinedTextField(
                value = searchQuery,
                onValueChange = vm::setSearchQuery,
                placeholder = { Text(tr(com.minimart.pos.R.string.search_name_barcode), color = DT.SubText) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = DT.SubText, modifier = Modifier.size(20.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) IconButton(onClick = { vm.setSearchQuery("") }) {
                        Icon(Icons.Default.Close, Lang.t("Clear search", "مسح البحث"), tint = DT.SubText, modifier = Modifier.size(18.dp))
                    }
                },
                singleLine = true,
                keyboardOptions = searchKeyboardOptions(),
                keyboardActions = searchKeyboardActions(),
                shape = RoundedCornerShape(28.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
                    focusedTextColor = DT.OnSurface, unfocusedTextColor = DT.OnSurface,
                    cursorColor = DT.Teal,
                    focusedContainerColor = DT.Surface, unfocusedContainerColor = DT.Surface
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 52.dp)
            )

            Spacer(Modifier.height(10.dp))

            // ── Filter chips ──────────────────────────────────────────────────
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { CategoryChip(Lang.t("Low stock (${lowStock.size})", "مخزون منخفض (${lowStock.size})"), lowOnly, DT.Amber) { lowOnly = !lowOnly } }
                item { CategoryChip(Lang.t("All", "الكل"), selectedCat == null) { vm.setCategory(null) } }
                items(categories, key = { it }) { cat -> CategoryChip(cat, selectedCat == cat) { vm.setCategory(cat) } }
            }

            Spacer(Modifier.height(10.dp))

            // ── Product list ──────────────────────────────────────────────────
            val context = LocalContext.current
            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(shown, key = { it.id }, contentType = { "product" }) { product ->
                    InventoryRow(
                        product = product,
                        packs = packsByProduct[product.id].orEmpty(),
                        currency = currency,
                        canEdit = canEditPrices,
                        onEdit = { editProduct = product; showAddDialog = true },
                        onAdjustStock = { showStockDialog = product },
                        onDelete = { vm.deleteProduct(product.id) },
                        onCallSupplier = {
                            // Devices without a dialer (some tablets) used to crash here.
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(product.supplierPhone.trim()))))
                            }
                        }
                    )
                }
                if (shown.isEmpty()) {
                    item {
                        val filtering = lowOnly || searchQuery.isNotBlank() || selectedCat != null
                        Box(Modifier.fillMaxWidth().padding(top = 48.dp, start = 24.dp, end = 24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Default.Inventory2, null, modifier = Modifier.size(56.dp), tint = DT.SubText.copy(0.6f))
                                Text(
                                    when {
                                        lowOnly && searchQuery.isBlank() -> Lang.t("Nothing is running low", "لا شيء على وشك النفاد")
                                        searchQuery.isNotBlank() -> Lang.t("No results for \"$searchQuery\"", "لا نتائج لـ \"$searchQuery\"")
                                        selectedCat != null -> Lang.t("Nothing in this category yet", "لا شيء في هذه الفئة بعد")
                                        else -> Lang.t("No products yet", "لا توجد منتجات بعد")
                                    },
                                    color = DT.OnSurface, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center
                                )
                                if (filtering) {
                                    TextButton(onClick = { vm.setSearchQuery(""); vm.setCategory(null); lowOnly = false },
                                        modifier = Modifier.heightIn(min = 48.dp)) { Text(tr(com.minimart.pos.R.string.clear_filters), color = DT.Teal) }
                                } else {
                                    Text(tr(com.minimart.pos.R.string.inv_empty_help),
                                        color = DT.SubText, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                                    if (canEditPrices) {
                                        Button(onClick = { editProduct = null; showAddDialog = true },
                                            modifier = Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = DT.Teal, contentColor = Color.White)) {
                                            Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(tr(com.minimart.pos.R.string.add_first_product), fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddEditProductDialog(
            product = editProduct,
            onDismiss = { showAddDialog = false; editProduct = null },
            onSave = { vm.saveProduct(it); showAddDialog = false; editProduct = null },
            currency = currency,
            categories = categories
        )
    }
    showStockDialog?.let { product ->
        StockAdjustDialog(product = product, packs = packsByProduct[product.id].orEmpty(), onDismiss = { showStockDialog = null },
            onAdjust = { delta ->
                if (product.isWeighed) vm.adjustWeighedStock(product.id, delta) else vm.adjustStock(product.id, delta.toInt())
                showStockDialog = null
            })
    }
}

@Composable
private fun SummaryTile(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).background(DT.Surface)
            .border(1.dp, DT.Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(label, color = DT.SubText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        Text(value, color = valueColor, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CategoryChip(label: String, selected: Boolean, accent: Color = DT.Teal, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = Modifier.height(38.dp).clip(shape)
            .background(if (selected) accent else DT.Surface2)
            .border(1.dp, if (selected) accent else DT.Border, shape)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) Color.White else DT.SubText,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun InventoryRow(
    product: Product,
    packs: List<com.minimart.pos.data.entity.ProductUnit> = emptyList(),
    currency: String,
    canEdit: Boolean,
    onEdit: () -> Unit,
    onAdjustStock: () -> Unit,
    onDelete: () -> Unit,
    onCallSupplier: () -> Unit
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val daysToExpiry = if (product.expiryDate > 0L)
        ((product.expiryDate - System.currentTimeMillis()) / (24L * 60 * 60 * 1000)).toInt() else null

    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(DT.TealDim),
                contentAlignment = Alignment.Center) {
                Text(product.name.firstOrNull()?.uppercase() ?: "?",
                    color = DT.TealLight, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(product.name, color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(product.category, product.barcode).filter { it.isNotBlank() }.joinToString("  •  "),
                    color = DT.SubText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (daysToExpiry != null && daysToExpiry <= 30) {
                    Text(if (daysToExpiry < 0) Lang.t("Expired", "منتهي الصلاحية") else Lang.t("Expires in ${daysToExpiry}d", "ينتهي خلال ${daysToExpiry} يوم"),
                        color = if (daysToExpiry < 0) DT.Red else DT.Amber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                StockPill(product)
                if (packs.isNotEmpty() && !product.isWeighed) {
                    // "3 carton + 3 pcs": the same stock, counted the way it is delivered.
                    Text(com.minimart.pos.util.UnitMath.describe(product.stock, product.unit, packs.map { com.minimart.pos.util.PackSize(it.unitCode, it.factor) }),
                        color = DT.SubText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                val unitPrice = if (product.isWeighed) "${formatPrice(product.pricePerKg)}/kg" else formatPrice(product.price)
                Text("$currency $unitPrice", color = DT.SubText, fontSize = 12.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ActionBtn(Lang.t("Stock", "المخزون"), DT.TealLight, onAdjustStock)
            if (canEdit) ActionBtn(Lang.t("Edit", "تعديل"), DT.Teal, onEdit)
            if (product.supplierPhone.isNotBlank()) ActionBtn(Lang.t("Call", "اتصال"), DT.Teal, onCallSupplier)
            Spacer(Modifier.weight(1f))
            if (canEdit) {
                IconButton(onClick = { showDeleteConfirm = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Delete, Lang.t("Delete ${product.name}", "حذف ${product.name}"), tint = DT.Red.copy(0.85f), modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = DT.Surface,
            title = { Text(tr(com.minimart.pos.R.string.delete_product_q), color = DT.Ink, fontWeight = FontWeight.Bold) },
            text = { Text(Lang.t("\"${product.name}\" will be permanently removed. This cannot be undone.", "سيتم حذف \"${product.name}\" نهائيًا. لا يمكن التراجع عن ذلك."), color = DT.SubText) },
            confirmButton = {
                Button(
                    onClick = { onDelete(); showDeleteConfirm = false },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DT.Red, contentColor = Color.White)
                ) {
                    Icon(Icons.Default.Delete, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr(com.minimart.pos.R.string.delete), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showDeleteConfirm = false }, shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DT.Border)) { Text(tr(com.minimart.pos.R.string.cancel), color = DT.SubText) }
            }
        )
    }
}

@Composable
private fun ActionBtn(label: String, textColor: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        // The pill looks 36dp tall but the touch area is the full 48dp, and it ripples when pressed.
        modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .minimumInteractiveComponentSize().height(36.dp).clip(shape)
            .background(DT.Surface2)
            .border(1.dp, textColor.copy(0.3f), shape)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Receive or remove stock. Whole units normally; weighed products take kilograms with up to
 * three decimals. The result is previewed and removal beyond the current stock is blocked.
 */
@Composable
private fun StockAdjustDialog(product: Product, packs: List<com.minimart.pos.data.entity.ProductUnit> = emptyList(), onDismiss: () -> Unit, onAdjust: (Double) -> Unit) {
    var amount by remember { mutableStateOf("") }
    var isAddition by remember { mutableStateOf(true) }
    val qty = amount.toDoubleOrNull() ?: 0.0
    val current = if (product.isWeighed) product.stockKg else product.stock.toDouble()
    val newStock = if (isAddition) current + qty else current - qty
    val tooMuch = !isAddition && qty > current + 1e-9
    fun fmt(v: Double) = if (product.isWeighed) String.format(Locale.US, "%.2f kg", v) else v.toLong().toString()

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
        focusedTextColor = DT.OnSurface, unfocusedTextColor = DT.OnSurface, cursorColor = DT.Teal,
        focusedContainerColor = DT.Bg, unfocusedContainerColor = DT.Bg
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DT.Surface,
        title = { Text(tr(com.minimart.pos.R.string.adjust_stock), color = DT.OnSurface, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${product.name} — current: ${product.stockLabel}", color = DT.SubText, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryChip(Lang.t("Add", "إضافة"), isAddition, DT.Green) { isAddition = true }
                    CategoryChip(Lang.t("Remove", "سحب"), !isAddition, DT.Red) { isAddition = false }
                }
                OutlinedTextField(
                    value = amount,
                    onValueChange = {
                        amount = if (product.isWeighed) sanitizeDecimalInput(it, maxDecimals = 3, maxWhole = 5)
                        else it.filter(Char::isDigit).take(6)
                    },
                    label = { Text(if (product.isWeighed) Lang.t("Weight (kg)", "الوزن (كجم)") else Lang.t("Quantity", "الكمية"), color = DT.SubText) },
                    keyboardOptions = KeyboardOptions(keyboardType = if (product.isWeighed) KeyboardType.Decimal else KeyboardType.Number),
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp), colors = fieldColors
                )
                // Count in packs: each tap adds a pack's units (1 carton = 24 pcs adds 24).
                if (!product.isWeighed && packs.isNotEmpty()) {
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(packs, key = { it.unitCode }) { pk ->
                            CategoryChip("+ ${pk.unitCode} (${pk.factor})", false, DT.Teal) {
                                amount = ((amount.toLongOrNull() ?: 0L) + pk.factor).coerceAtMost(999_999L).toString()
                            }
                        }
                    }
                }
                if (qty > 0) {
                    Text(
                        if (tooMuch) Lang.t("Only ${fmt(current)} on record", "المسجّل ${fmt(current)} فقط") else Lang.t("New stock: ${fmt(newStock)}", "المخزون الجديد: ${fmt(newStock)}"),
                        color = if (tooMuch) DT.Red else DT.Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdjust(if (isAddition) qty else -qty) },
                enabled = qty > 0 && !tooMuch,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = DT.Teal, contentColor = Color.White,
                    disabledContainerColor = DT.Teal.copy(0.4f), disabledContentColor = Color.White.copy(0.7f))
            ) { Text(tr(com.minimart.pos.R.string.confirm), fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, DT.Border)) { Text(tr(com.minimart.pos.R.string.cancel), color = DT.SubText) }
        }
    )
}

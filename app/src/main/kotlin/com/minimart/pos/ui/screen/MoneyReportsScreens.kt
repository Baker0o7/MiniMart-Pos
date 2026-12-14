package com.minimart.pos.ui.screen

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minimart.pos.ui.components.Text
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.CashierPeriod
import com.minimart.pos.ui.viewmodel.MoneyReportsViewModel
import com.minimart.pos.util.LedgerKind
import com.minimart.pos.util.Lang
import com.minimart.pos.util.Money
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun amt(m: Money) = String.format(Locale.US, "%,.2f", m.toDouble())
private fun dayText(ms: Long) = SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(ms))

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)

@Composable
private fun Line(label: String, value: String, color: Color = DT.OnSurface, bold: Boolean = false) =
    Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = DT.SubText, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(value, color = color, fontSize = 13.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }

private fun periodName(p: CashierPeriod) = when (p) {
    CashierPeriod.TODAY -> Lang.t("Today", "اليوم"); CashierPeriod.YESTERDAY -> Lang.t("Yesterday", "أمس")
    CashierPeriod.WEEK -> Lang.t("7 days", "7 أيام"); CashierPeriod.MONTH -> Lang.t("30 days", "30 يومًا")
}

private fun methodName(m: String) = when (m) {
    "CASH" -> Lang.t("Cash", "نقدًا"); "MPESA" -> "M-Pesa"; "CARD" -> Lang.t("Card", "بطاقة"); "MIXED" -> Lang.t("Split payment", "دفع مجزأ")
    else -> m.lowercase().replaceFirstChar { it.uppercase() }
}

private fun categoryName(c: String) = c.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

/** Cash in, cash out and what is still owed. Sales on account are not money in until the customer pays. */
@Composable
fun CashFlowScreen(onBack: () -> Unit, vm: MoneyReportsViewModel = hiltViewModel()) {
    val ui by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadCashFlow(CashierPeriod.MONTH) }
    val c = ui.currency
    Column(Modifier.fillMaxSize().background(DT.Bg)) {
        GradientHeader(title = Lang.t("Cash flow", "التدفق النقدي"), subtitle = periodName(ui.period), onBack = onBack)
        LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(CashierPeriod.values().toList()) { p ->
                val picked = p == ui.period
                Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(20.dp)).background(if (picked) DT.Teal else DT.Surface).border(1.dp, if (picked) DT.Teal else DT.Border, RoundedCornerShape(20.dp))
                    .clickable(role = Role.Button) { vm.loadCashFlow(p) }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Text(periodName(p), color = if (picked) Color.White else DT.SubText, fontSize = 13.sp)
                }
            }
        }
        val r = ui.cashFlow
        when {
            ui.loading && r == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DT.Teal) }
            ui.error != null -> Text(ui.error ?: "", color = DT.Red, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
            r == null -> {}
            else -> LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
                item {
                    Card {
                        Text(Lang.t("Net cash flow", "صافي التدفق النقدي"), color = DT.SubText, fontSize = 12.sp)
                        Text("$c ${amt(r.net)}", color = if (r.net.isNegative()) DT.Red else DT.Green, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                item {
                    val f = ui.forecast
                    Card {
                        Text(Lang.t("Next 14 days (estimate)", "الأيام الـ14 القادمة (تقدير)"), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        if (f == null) Text(Lang.t("Not enough history yet. The forecast appears after about two weeks of sales.", "لا يوجد سجل كافٍ بعد. يظهر التوقع بعد نحو أسبوعين من المبيعات."), color = DT.SubText, fontSize = 12.sp)
                        else {
                            Line(Lang.t("Expected takings", "المقبوضات المتوقعة"), "$c ${amt(Money.fromCents(f.expectedTakingsCents))}")
                            Line(Lang.t("Expected expenses", "المصروفات المتوقعة"), "$c ${amt(Money.fromCents(f.expectedExpensesCents))}")
                            Line(Lang.t("Expected left over", "المتوقع أن يتبقى"), "$c ${amt(Money.fromCents(f.expectedNetCents))}", if (f.expectedNetCents < 0) DT.Red else DT.Green, bold = true)
                            Text(Lang.t("Usual range: ${amt(Money.fromCents(f.lowNetCents))} to ${amt(Money.fromCents(f.highNetCents))}", "النطاق المعتاد: ${amt(Money.fromCents(f.lowNetCents))} إلى ${amt(Money.fromCents(f.highNetCents))}"), color = DT.SubText, fontSize = 12.sp)
                            f.weeks.forEachIndexed { i, w -> Line("   " + Lang.t("Week ${i + 1}", "الأسبوع ${i + 1}"), amt(Money.fromCents(w.netCents))) }
                            if (r.owedToSuppliers.isPositive()) Text(Lang.t("You also owe suppliers $c ${amt(r.owedToSuppliers)} right now. Plan for it.", "كما أنك مدين للموردين بمبلغ $c ${amt(r.owedToSuppliers)} الآن. خطط له."), color = DT.Amber, fontSize = 12.sp)
                            Text(Lang.t("Based on the last ${f.basedOnDays} days: each weekday sells what it usually does, expenses at the daily average. Takings include sales on account until customers pay. It does not know about holidays or a big purchase coming.", "مبني على آخر ${f.basedOnDays} يومًا: كل يوم من الأسبوع يبيع كعادته والمصروفات بمتوسطها اليومي. تشمل المقبوضات البيع الآجل حتى يدفع العملاء. لا يعرف العطلات أو مشتريات كبيرة قادمة."), color = DT.SubText, fontSize = 11.sp)
                        }
                    }
                }
                item {
                    Card {
                        Line(Lang.t("Money in", "الداخل"), "$c ${amt(r.moneyIn)}", DT.Green, bold = true)
                        r.salesIn.forEach { Line("   ${methodName(it.method)}", amt(it.net)) }
                        Line("   " + Lang.t("Customers paying their accounts", "دفعات العملاء على حساباتهم"), amt(r.customerPayments))
                        if (r.onAccountSales.isPositive()) Text(Lang.t("Sold on account, not yet paid: ${amt(r.onAccountSales)}", "بيع آجل غير مدفوع بعد: ${amt(r.onAccountSales)}"), color = DT.Amber, fontSize = 12.sp)
                    }
                }
                item {
                    Card {
                        Line(Lang.t("Money out", "الخارج"), "$c ${amt(r.moneyOut)}", DT.Red, bold = true)
                        Line("   " + Lang.t("Paid to suppliers", "مدفوع للموردين"), amt(r.supplierPayments))
                        Line("   " + Lang.t("Expenses", "المصروفات"), amt(r.expenses))
                        r.expensesByCategory.forEach { Line("      ${categoryName(it.first)}", amt(it.second)) }
                    }
                }
                item {
                    Card {
                        Text(Lang.t("Owed right now", "المستحق الآن"), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Line(Lang.t("Customers owe you", "العملاء مدينون لك"), "$c ${amt(r.owedByCustomers)}")
                        Line(Lang.t("You owe suppliers", "أنت مدين للموردين"), "$c ${amt(r.owedToSuppliers)}")
                        Line(Lang.t("Difference", "الفرق"), "$c ${amt(r.netPosition)}", if (r.netPosition.isNegative()) DT.Red else DT.Green, bold = true)
                    }
                }
                item { Text(Lang.t("Supplier payments count from the day this update was installed. Earlier payments are in the supplier statement as \"earlier payments\".", "تُحتسب دفعات الموردين من يوم تثبيت هذا التحديث. الدفعات الأقدم تظهر في كشف المورد."), color = DT.SubText, fontSize = 11.sp) }
            }
        }
    }
}

/** What the shop owes each supplier, with a dated statement, ageing and a shareable CSV. */
@Composable
fun SupplierLedgerScreen(onBack: () -> Unit, vm: MoneyReportsViewModel = hiltViewModel()) {
    val ui by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.loadBalances() }
    val acct = ui.account
    BackHandler(enabled = acct != null) { vm.closeAccount() }
    val c = ui.currency
    Column(Modifier.fillMaxSize().background(DT.Bg)) {
        GradientHeader(
            title = Lang.t("Supplier balances", "أرصدة الموردين"), subtitle = acct?.name, onBack = { if (acct != null) vm.closeAccount() else onBack() },
            actions = {
                if (acct != null) IconButton(onClick = {
                    vm.statementCsv()?.let { csv ->
                        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "Statement ${acct.name}"); putExtra(Intent.EXTRA_TEXT, csv) }
                        context.startActivity(Intent.createChooser(send, Lang.t("Share statement", "مشاركة الكشف")))
                    }
                }) { Icon(Icons.Default.Share, Lang.t("Share statement", "مشاركة الكشف"), tint = Color.White) }
            }
        )
        when {
            ui.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DT.Teal) }
            ui.error != null -> Text(ui.error ?: "", color = DT.Red, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
            acct != null -> LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                item {
                    Card {
                        Text(Lang.t("You owe", "أنت مدين بـ"), color = DT.SubText, fontSize = 12.sp)
                        Text("$c ${amt(acct.owed)}", color = if (acct.owed.isPositive()) DT.Amber else DT.Green, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        if (acct.owed.isPositive()) {
                            Line(Lang.t("Up to 30 days", "حتى 30 يومًا"), amt(acct.ageing.current))
                            Line(Lang.t("31 to 60 days", "من 31 إلى 60 يومًا"), amt(acct.ageing.days31to60))
                            Line(Lang.t("61 to 90 days", "من 61 إلى 90 يومًا"), amt(acct.ageing.days61to90))
                            Line(Lang.t("Over 90 days", "أكثر من 90 يومًا"), amt(acct.ageing.over90), if (acct.ageing.over90.isPositive()) DT.Red else DT.OnSurface)
                        }
                    }
                }
                item { Text(Lang.t("Statement", "الكشف"), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                if (acct.lines.isEmpty()) item { Text(Lang.t("No bills or payments yet", "لا فواتير أو دفعات بعد"), color = DT.SubText, fontSize = 13.sp) }
                items(acct.lines.reversed()) { l ->
                    Card {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(l.label, color = DT.OnSurface, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(dayText(l.at), color = DT.SubText, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text((if (l.kind == LedgerKind.BILL) "+" else "-") + amt(l.amount), color = if (l.kind == LedgerKind.BILL) DT.Amber else DT.Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(Lang.t("Balance ${amt(l.balance)}", "الرصيد ${amt(l.balance)}"), color = DT.SubText, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            ui.balances.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(Lang.t("You do not owe any supplier", "لا توجد مبالغ مستحقة للموردين"), color = DT.SubText, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            else -> LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                item { Text(Lang.t("Total owed: $c ${amt(ui.balances.map { it.owed }.fold(Money.ZERO) { a, b -> a + b })}", "إجمالي المستحق: $c ${amt(ui.balances.map { it.owed }.fold(Money.ZERO) { a, b -> a + b })}"), color = DT.Amber, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                items(ui.balances, key = { it.supplierId }) { b ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(16.dp))
                        .clickable(role = Role.Button) { vm.openAccount(b.supplierId) }.heightIn(min = 56.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(b.name, color = DT.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(Lang.t("${b.bills} bills", "${b.bills} فواتير"), color = DT.SubText, fontSize = 11.sp)
                        }
                        Text("$c ${amt(b.owed)}", color = DT.Amber, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

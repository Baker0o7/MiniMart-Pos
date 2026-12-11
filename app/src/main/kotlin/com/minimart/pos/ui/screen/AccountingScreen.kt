package com.minimart.pos.ui.screen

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
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minimart.pos.ui.components.Text
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.AccountingViewModel
import com.minimart.pos.ui.viewmodel.CashierPeriod
import com.minimart.pos.util.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun cents(c: Long) = String.format(Locale.US, "%,.2f", c / 100.0)
private fun whenText(ms: Long) = SimpleDateFormat("d MMM HH:mm", Locale.US).format(Date(ms))

private enum class AcctTab(val en: String, val ar: String) { ACCOUNTS("Accounts", "الحسابات"), JOURNAL("Journal", "اليومية"), STATEMENTS("Statements", "القوائم"), CHECKS("Checks", "الفحوصات") }

@Composable
private fun Box1(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)

@Composable
private fun Row2(label: String, left: String, right: String, bold: Boolean = false, color: Color = DT.OnSurface) =
    Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (bold) color else DT.SubText, fontSize = 13.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(left, color = color, fontSize = 13.sp, modifier = Modifier.width(86.dp), maxLines = 1)
        Text(right, color = color, fontSize = 13.sp, modifier = Modifier.width(86.dp), maxLines = 1)
    }

/** The double-entry ledger: account totals, the journal of entries, and checks against the rest of the app. Read only. */
@Composable
fun AccountingScreen(onBack: () -> Unit, userName: String = "", isOwner: Boolean = false, vm: AccountingViewModel = hiltViewModel()) {
    val ui by vm.state.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(AcctTab.ACCOUNTS) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.load(CashierPeriod.MONTH) }
    LaunchedEffect(userName) { vm.setActor(userName) }
    var reversing by remember { mutableStateOf<Long?>(null) }
    var reason by remember { mutableStateOf("") }
    var confirmClose by remember { mutableStateOf(false) }
    val c = ui.currency
    Column(Modifier.fillMaxSize().background(DT.Bg)) {
        GradientHeader(title = Lang.t("Accounts", "الحسابات"), subtitle = Lang.t("Double-entry ledger", "دفتر القيد المزدوج"), onBack = onBack) {
            IconButton(onClick = { vm.exportWorkbook(context) { f -> AccountingFiles.share(context, listOf(f), "Accountant workbook", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet") } }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.TableChart, contentDescription = Lang.t("Share an Excel workbook for your accountant", "مشاركة ملف Excel للمحاسب"), tint = Color.White)
            }
            IconButton(onClick = { vm.export(context) { files -> AccountingFiles.share(context, files, "Ledger") } }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Share, contentDescription = Lang.t("Share the ledger as CSV", "مشاركة الدفتر كملف CSV"), tint = Color.White)
            }
        }
        LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(CashierPeriod.values().toList()) { p ->
                val picked = p == ui.period
                val name = when (p) { CashierPeriod.TODAY -> Lang.t("Today", "اليوم"); CashierPeriod.YESTERDAY -> Lang.t("Yesterday", "أمس"); CashierPeriod.WEEK -> Lang.t("7 days", "7 أيام"); CashierPeriod.MONTH -> Lang.t("30 days", "30 يومًا") }
                Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(20.dp)).background(if (picked) DT.Teal else DT.Surface).border(1.dp, if (picked) DT.Teal else DT.Border, RoundedCornerShape(20.dp))
                    .clickable(role = Role.Button) { vm.load(p) }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Text(name, color = if (picked) Color.White else DT.SubText, fontSize = 13.sp)
                }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AcctTab.values().forEach { t ->
                val picked = t == tab
                Box(Modifier.heightIn(min = 48.dp).weight(1f).clip(RoundedCornerShape(12.dp)).background(if (picked) DT.TealDim else DT.Surface).border(1.dp, if (picked) DT.Teal else DT.Border, RoundedCornerShape(12.dp))
                    .clickable(role = Role.Tab) { tab = t }, contentAlignment = Alignment.Center) {
                    Text(Lang.t(t.en, t.ar), color = if (picked) DT.OnSurface else DT.SubText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        when {
            ui.loading && ui.accounts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DT.Teal) }
            ui.error != null -> Text(ui.error ?: "", color = DT.Red, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
            else -> LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
                when (tab) {
                    AcctTab.ACCOUNTS -> {
                        if (ui.accounts.isEmpty()) item { Text(Lang.t("Nothing posted for this period yet.", "لا قيود لهذه الفترة بعد."), color = DT.SubText, fontSize = 13.sp) }
                        else {
                            item {
                                Box1 {
                                    Row2(Lang.t("Account", "الحساب"), Lang.t("Debit", "مدين"), Lang.t("Credit", "دائن"), bold = true)
                                    ui.accounts.forEach { Row2("${it.account.code}  ${Accounts.name(it.account.code)}", cents(it.debit), cents(it.credit)) }
                                    val balanced = TrialBalance.isBalanced(ui.accounts)
                                    Row2(Lang.t("Total", "الإجمالي"), cents(TrialBalance.totalDebits(ui.accounts)), cents(TrialBalance.totalCredits(ui.accounts)), bold = true, color = if (balanced) DT.Green else DT.Red)
                                }
                            }
                            item {
                                Box1 {
                                    val profit = TrialBalance.profit(ui.accounts)
                                    Text(Lang.t("Profit from the ledger", "الربح من الدفتر"), color = DT.SubText, fontSize = 12.sp)
                                    Text("$c ${cents(profit)}", color = if (profit < 0) DT.Red else DT.Green, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(Lang.t("Revenue less discounts, cost of goods, stock losses and expenses. Refunds are reversing entries.", "الإيراد ناقصًا الخصومات وتكلفة البضاعة وخسائر المخزون والمصروفات. المرتجعات قيود عكسية."), color = DT.SubText, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                    AcctTab.JOURNAL -> {
                        if (ui.journal.isEmpty()) item { Text(Lang.t("No entries in this period.", "لا قيود في هذه الفترة."), color = DT.SubText, fontSize = 13.sp) }
                        items(ui.journal, key = { it.entry.id }) { j ->
                            Box1 {
                                Text(j.entry.memo, color = DT.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(whenText(j.entry.at) + if (j.entry.reversesId > 0) "  ·  " + Lang.t("reversal", "قيد عكسي") else "", color = DT.SubText, fontSize = 11.sp)
                                j.lines.forEach { Row2(Accounts.name(it.account), if (it.debit > 0) cents(it.debit) else "", if (it.credit > 0) cents(it.credit) else "") }
                                if (j.reversed) Text(Lang.t("Reversed by a later entry", "عُكس بقيد لاحق"), color = DT.Amber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                else if (isOwner && ManualReversal.refusal(j.entry.sourceType, j.entry.reversesId, false, "x") == null)
                                    TextButton(onClick = { reason = ""; reversing = j.entry.id }, modifier = Modifier.heightIn(min = 48.dp)) {
                                        Text(Lang.t("Reverse this entry…", "عكس هذا القيد…"), color = DT.Teal, fontWeight = FontWeight.Bold)
                                    }
                            }
                        }
                    }
                    AcctTab.STATEMENTS -> {
                        val inc = ui.income; val sheet = ui.sheet
                        if (inc == null || sheet == null) item { Text(Lang.t("Nothing posted for this period yet.", "لا قيود لهذه الفترة بعد."), color = DT.SubText, fontSize = 13.sp) }
                        else {
                            item {
                                Box1 {
                                    Text(Lang.t("Income statement", "قائمة الدخل"), color = DT.OnSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    Row2(Lang.t("Sales revenue", "إيراد المبيعات"), "", cents(inc.revenue))
                                    Row2(Lang.t("Discounts given", "الخصومات"), "", cents(-inc.discounts))
                                    Row2(Lang.t("Cost of goods sold", "تكلفة البضاعة"), "", cents(-inc.cogs))
                                    Row2(Lang.t("Gross profit", "إجمالي الربح"), "", cents(inc.grossProfit), bold = true)
                                    if (inc.stockLoss != 0L) Row2(Lang.t("Stock losses and wastage", "خسائر المخزون"), "", cents(-inc.stockLoss))
                                    inc.expenses.forEach { Row2(it.name, "", cents(-it.cents)) }
                                    Row2(Lang.t("Net profit", "صافي الربح"), "", "$c ${cents(inc.netProfit)}", bold = true, color = if (inc.netProfit < 0) DT.Red else DT.Green)
                                }
                            }
                            item {
                                Box1 {
                                    Text(Lang.t("Balance sheet", "الميزانية"), color = DT.OnSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    Text(Lang.t("Everything posted up to the end of this period.", "كل ما سُجّل حتى نهاية هذه الفترة."), color = DT.SubText, fontSize = 11.sp)
                                    Text(Lang.t("What the shop owns", "ما يملكه المحل"), color = DT.SubText, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                    sheet.assets.forEach { Row2(it.name, "", cents(it.cents)) }
                                    Row2(Lang.t("Total owned", "إجمالي الممتلكات"), "", cents(sheet.totalAssets), bold = true)
                                    Text(Lang.t("What the shop owes", "ما على المحل"), color = DT.SubText, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                    sheet.liabilities.forEach { Row2(it.name, "", cents(it.cents)) }
                                    Row2(Lang.t("Total owed", "إجمالي الالتزامات"), "", cents(sheet.totalLiabilities), bold = true)
                                    Text(Lang.t("Owner's share", "حصة المالك"), color = DT.SubText, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                    sheet.equity.forEach { Row2(it.name, "", cents(it.cents)) }
                                    Row2(Lang.t("Total owner's share", "إجمالي حصة المالك"), "", cents(sheet.totalEquity), bold = true)
                                    Row2(if (sheet.balanced) Lang.t("Owned = owed + owner's share", "الممتلكات = الالتزامات + حصة المالك") else Lang.t("Does not balance: difference", "غير متوازن: الفرق"), "", if (sheet.balanced) "✓" else cents(sheet.difference), bold = true, color = if (sheet.balanced) DT.Green else DT.Red)
                                }
                            }
                        }
                    }
                    AcctTab.CHECKS -> {
                        item {
                            Box1 {
                                Text(Lang.t("Month end", "نهاية الشهر"), color = DT.OnSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text(Lang.t("Closing a month locks it. Nothing new can be booked into it, and a late record is booked on the first open day with its real date in the note. A closed month cannot be reopened.", "إقفال الشهر يثبّته. لا يمكن تسجيل شيء جديد فيه، والسجل المتأخر يُسجَّل في أول يوم مفتوح مع تاريخه الحقيقي. لا يمكن إعادة فتح شهر مُقفل."), color = DT.SubText, fontSize = 11.sp)
                                ui.closed.forEach { Row2(it.month, "", "$c ${cents(it.netProfitCents)}") }
                                if (ui.closed.isNotEmpty()) Text(Lang.t("Net profit of each closed month", "صافي ربح كل شهر مُقفل"), color = DT.SubText, fontSize = 11.sp)
                                val next = ui.nextClose
                                if (next == null) Text(Lang.t("No finished month is waiting to be closed.", "لا يوجد شهر منتهٍ بانتظار الإقفال."), color = DT.SubText, fontSize = 12.sp)
                                else if (isOwner) Button(onClick = { confirmClose = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = DT.Teal)) {
                                    Text(Lang.t("Close $next", "إقفال $next"), fontWeight = FontWeight.Bold, color = Color.White)
                                } else Text(Lang.t("$next is ready to close. Only the owner can close a month.", "$next جاهز للإقفال. المالك فقط يستطيع إقفال الشهر."), color = DT.Amber, fontSize = 12.sp)
                            }
                        }
                        item { Text(Lang.t("The ledger is checked against the rest of the app. A difference is not an error to hide: it shows where a record is missing.", "يُقارن الدفتر ببقية التطبيق. الفرق يوضح أين يوجد سجل ناقص."), color = DT.SubText, fontSize = 12.sp) }
                        items(ui.checks) { k ->
                            val ok = LedgerChecks.withinTolerance(k)
                            Box1 {
                                Text(k.title, color = DT.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Row2(Lang.t("Ledger says", "الدفتر"), "$c ${cents(k.ledgerCents)}", "")
                                Row2(Lang.t("App records say", "سجلات التطبيق"), "$c ${cents(k.otherCents)}", "")
                                Text(if (ok) Lang.t("Matches", "متطابق") else Lang.t("Difference: $c ${cents(k.differenceCents)}", "الفرق: $c ${cents(k.differenceCents)}"), color = if (ok) DT.Green else DT.Amber, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(k.explanation, color = DT.SubText, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    reversing?.let { id ->
        AlertDialog(
            onDismissRequest = { reversing = null }, containerColor = DT.Surface,
            title = { Text(Lang.t("Reverse entry #$id", "عكس القيد #$id"), color = DT.OnSurface, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(Lang.t("The entry stays in the books. A new entry with every debit and credit swapped is added today. Then enter the corrected record in the app.", "يبقى القيد في الدفاتر. يُضاف قيد جديد اليوم بعكس كل مدين ودائن. ثم أدخل السجل الصحيح في التطبيق."), color = DT.SubText, fontSize = 13.sp)
                    OutlinedTextField(value = reason, onValueChange = { reason = it.take(200) }, label = { Text(Lang.t("Why?", "السبب؟")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { Button(onClick = { vm.reverse(id, reason); reversing = null }, enabled = reason.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = DT.Teal)) { Text(Lang.t("Reverse", "عكس"), color = Color.White, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { reversing = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Cancel", "إلغاء"), color = DT.SubText) } }
        )
    }
    if (confirmClose) {
        AlertDialog(
            onDismissRequest = { confirmClose = false }, containerColor = DT.Surface,
            title = { Text(Lang.t("Close ${ui.nextClose ?: ""}?", "إقفال ${ui.nextClose ?: ""}؟"), color = DT.OnSurface, fontWeight = FontWeight.Bold) },
            text = { Text(Lang.t("This cannot be undone. Make sure every sale, expense and delivery for the month has been entered.", "لا يمكن التراجع عن هذا. تأكد من إدخال كل المبيعات والمصروفات والتوريدات للشهر."), color = DT.SubText, fontSize = 13.sp) },
            confirmButton = { Button(onClick = { confirmClose = false; vm.closeMonth() }, modifier = Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = DT.Teal)) { Text(Lang.t("Close month", "إقفال الشهر"), color = Color.White, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { confirmClose = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Cancel", "إلغاء"), color = DT.SubText) } }
        )
    }
    ui.message?.let { msg ->
        AlertDialog(
            onDismissRequest = { vm.clearMessage() }, containerColor = DT.Surface,
            text = { Text(msg, color = DT.OnSurface, fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = { vm.clearMessage() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK", color = DT.Teal, fontWeight = FontWeight.Bold) } }
        )
    }
}

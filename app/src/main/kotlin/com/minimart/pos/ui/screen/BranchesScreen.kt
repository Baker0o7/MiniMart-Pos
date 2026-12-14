package com.minimart.pos.ui.screen

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minimart.pos.ui.components.Text
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.BranchViewModel
import com.minimart.pos.util.BranchTotals
import com.minimart.pos.util.Lang
import com.minimart.pos.util.Money
import java.util.Locale

private fun money(cents: Long) = String.format(Locale.US, "%,.2f", Money.fromCents(cents).toDouble())

/**
 * Branches without a cloud. Each branch sends a small summary file (totals only); the owner opens the files here and sees
 * every shop side by side. This shop is always included from its own books, live.
 */
@Composable
fun BranchesScreen(onBack: () -> Unit, vm: BranchViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(ui.thisShop) { if (name.isEmpty()) name = ui.thisShop }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.importFile(uri) }

    Column(Modifier.fillMaxSize().background(DT.Bg)) {
        GradientHeader(title = Lang.t("Branches", "الفروع"), subtitle = Lang.t("Every shop side by side, no internet needed", "كل المتاجر جنبًا إلى جنب دون إنترنت"), onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel {
                Text(Lang.t("This shop", "هذا المتجر"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, singleLine = true, colors = dColors(), modifier = Modifier.fillMaxWidth(),
                    label = { Text(Lang.t("Branch name (for example Mombasa)", "اسم الفرع (مثلاً مومباسا)")) })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.saveName(name) }, enabled = name.isNotBlank() && name.trim() != ui.thisShop, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Save name", "حفظ الاسم")) }
                    Button(onClick = {
                        vm.makeOwnFile { f ->
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                                .putExtra(Intent.EXTRA_SUBJECT, "MiniMart summary " + ui.thisShop).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(Intent.createChooser(send, Lang.t("Send to the owner", "إرسال إلى المالك")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Send my summary", "أرسل ملخصي")) }
                }
                Text(Lang.t("Send after closing each day. The file holds totals only: no customers, products or staff.", "أرسله بعد الإغلاق كل يوم. الملف يحتوي على المجاميع فقط: بلا عملاء أو منتجات أو موظفين."), color = DT.SubText, fontSize = 12.sp)
            }
            Panel {
                Text(Lang.t("Other branches", "الفروع الأخرى"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(Lang.t("Open a summary file a branch sent you (from WhatsApp, email or Files). Opening a newer file for the same branch updates it.", "افتح ملف ملخص أرسله لك فرع (من واتساب أو البريد أو الملفات). فتح ملف أحدث لنفس الفرع يحدّثه."), color = DT.SubText, fontSize = 12.sp)
                Button(onClick = { picker.launch("*/*") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(Lang.t("Open a branch file", "فتح ملف فرع")) }
            }
            ui.message?.let { Text(it, color = DT.TealLight, fontSize = 13.sp) }
            ui.error?.let { Text(it, color = DT.Red, fontSize = 13.sp) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7 to Lang.t("7 days", "7 أيام"), 30 to Lang.t("30 days", "30 يومًا")).forEach { (d, label) ->
                    val on = ui.daysBack == d
                    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(20.dp)).background(if (on) DT.Teal else DT.Surface)
                        .border(1.dp, if (on) DT.Teal else DT.Border, RoundedCornerShape(20.dp))
                        .clickable(role = Role.Button) { vm.load(d) }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Text(label, color = if (on) Color.White else DT.SubText, fontSize = 13.sp)
                    }
                }
            }
            if (ui.loading && ui.rows.isEmpty()) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DT.Teal) }
            ui.overall?.let { if (ui.rows.size > 1) Totals(it, ui.currency, highlight = true, behind = null, canRemove = false, onRemove = {}) }
            ui.rows.forEach { r -> Totals(r.totals, ui.currency, false, r.daysBehind, canRemove = !r.isThisShop, onRemove = { vm.remove(r.totals.branchId) }) }
            if (ui.rows.size <= 1 && !ui.loading) Text(Lang.t("No other branch yet. Ask each branch to tap Send my summary, then open the file here.", "لا يوجد فرع آخر بعد. اطلب من كل فرع الضغط على أرسل ملخصي ثم افتح الملف هنا."), color = DT.SubText, fontSize = 12.sp)
            Text(Lang.t("The files are checked for damage, not for who wrote them. Only open files from your own branches.", "تُفحص الملفات للتأكد من سلامتها لا من كاتبها. افتح فقط ملفات فروعك."), color = DT.SubText, fontSize = 11.sp)
        }
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(DT.Surface, RoundedCornerShape(16.dp)).border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun Totals(t: BranchTotals, currency: String, highlight: Boolean, behind: Int?, canRemove: Boolean, onRemove: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(DT.Surface, RoundedCornerShape(16.dp)).border(if (highlight) 2.dp else 1.dp, if (highlight) DT.Teal else DT.Border, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(t.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Pair(Lang.t("Takings", "المقبوضات"), "$currency ${money(t.takingsCents)}").let { Row2(it.first, it.second, Color.White, true) }
        Row2(Lang.t("Gross profit", "إجمالي الربح") + if (!t.costKnown) " *" else "", "$currency ${money(t.grossProfitCents)}", DT.Green, false)
        Row2(Lang.t("Expenses", "المصروفات"), "$currency ${money(t.expensesCents)}", DT.OnSurface, false)
        Row2(Lang.t("Profit after expenses", "الربح بعد المصروفات"), "$currency ${money(t.netProfitCents)}", if (t.netProfitCents < 0) DT.Red else DT.Green, true)
        Row2(Lang.t("Sales", "المبيعات"), "${t.sales}", DT.OnSurface, false)
        if (!t.costKnown) Text(Lang.t("* Some products had no cost price, so profit is understated.", "* بعض المنتجات بلا سعر تكلفة، لذا الربح أقل من الحقيقي."), color = DT.Amber, fontSize = 11.sp)
        if (behind != null && behind >= 2) Text(Lang.t("Last report is $behind days old.", "آخر تقرير عمره $behind أيام."), color = DT.Amber, fontSize = 12.sp)
        if (canRemove) TextButton(onClick = onRemove, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Remove this branch's figures", "إزالة أرقام هذا الفرع"), color = DT.Red) }
    }
}

@Composable
private fun Row2(label: String, value: String, color: Color, bold: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = DT.SubText, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = color, fontSize = 14.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }
}

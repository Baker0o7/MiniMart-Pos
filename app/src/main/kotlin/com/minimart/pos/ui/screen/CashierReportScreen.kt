package com.minimart.pos.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minimart.pos.ui.components.Text
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.CashierPeriod
import com.minimart.pos.ui.viewmodel.CashierReportViewModel
import com.minimart.pos.util.CashierFlag
import com.minimart.pos.util.CashierPerformance
import com.minimart.pos.util.Lang
import com.minimart.pos.util.Money
import java.util.Locale

private fun money(m: Money) = String.format(Locale.US, "%,.2f", m.toDouble())

private fun periodLabel(p: CashierPeriod) = when (p) {
    CashierPeriod.TODAY -> Lang.t("Today", "اليوم"); CashierPeriod.YESTERDAY -> Lang.t("Yesterday", "أمس")
    CashierPeriod.WEEK -> Lang.t("7 days", "7 أيام"); CashierPeriod.MONTH -> Lang.t("30 days", "30 يومًا")
}

private fun flagText(f: CashierFlag) = when (f) {
    CashierFlag.CASH_SHORT -> Lang.t("Cash is short", "النقد ناقص")
    CashierFlag.CASH_OVER -> Lang.t("Cash is over", "النقد زائد")
    CashierFlag.HIGH_DISCOUNTS -> Lang.t("High discounts", "خصومات عالية")
    CashierFlag.MANY_REFUNDS -> Lang.t("Many refunds or voids", "استرجاعات أو إلغاءات كثيرة")
    CashierFlag.MANY_NO_SALES -> Lang.t("Drawer opened often without a sale", "فتح الدرج كثيرًا بلا بيع")
}

/** Owner and manager view of each cashier's day. Flags are prompts to look, not accusations. */
@Composable
fun CashierReportScreen(onBack: () -> Unit, vm: CashierReportViewModel = hiltViewModel()) {
    val ui by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(DT.Bg)) {
        GradientHeader(title = Lang.t("Cashier report", "تقرير الكاشير"), subtitle = periodLabel(ui.period), onBack = onBack)
        LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(CashierPeriod.values().toList()) { p ->
                val picked = p == ui.period
                Box(
                    Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(20.dp)).background(if (picked) DT.Teal else DT.Surface)
                        .border(1.dp, if (picked) DT.Teal else DT.Border, RoundedCornerShape(20.dp))
                        .clickable(role = Role.Button) { vm.load(p) }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) { Text(periodLabel(p), color = if (picked) Color.White else DT.SubText, fontSize = 13.sp) }
            }
        }
        val s = ui.summary
        when {
            ui.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DT.Teal) }
            ui.error != null -> Text(ui.error ?: "", color = DT.Red, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
            s == null || ui.rows.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(Lang.t("No cashier activity in this period", "لا نشاط للكاشير في هذه الفترة"), color = DT.SubText, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            else -> LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
                item {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${ui.currency} ${money(s.sales)}", color = DT.OnSurface, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Text(Lang.t("${s.cashiers} cashiers • discounts ${money(s.discounts)} • refunds and voids ${money(s.refundsAndVoids)}", "${s.cashiers} كاشير • خصومات ${money(s.discounts)} • استرجاع وإلغاء ${money(s.refundsAndVoids)}"), color = DT.SubText, fontSize = 12.sp)
                        Text(Lang.t("Cash over or short: ${money(s.cashVariance)}", "فرق النقد: ${money(s.cashVariance)}"), color = if (s.cashVariance.isNegative()) DT.Red else DT.SubText, fontSize = 12.sp)
                        if (s.flagged > 0) Text(Lang.t("${s.flagged} cashiers to look at", "${s.flagged} كاشير يحتاجون مراجعة"), color = DT.Amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                items(ui.rows, key = { it.input.cashierId }) { CashierCard(it, ui.currency) }
                item { Text(Lang.t("Flags are prompts to check, not proof of anything wrong.", "العلامات للتنبيه والمراجعة فقط وليست دليلًا على خطأ."), color = DT.SubText, fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun CashierCard(p: CashierPerformance, currency: String) {
    val i = p.input
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DT.Surface).border(1.dp, if (p.flags.isEmpty()) DT.Border else DT.Amber.copy(0.6f), RoundedCornerShape(16.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(i.name, color = DT.OnSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("$currency ${money(i.salesTotal)}", color = DT.TealLight, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Text(Lang.t("${i.sales} sales • average ${money(p.averageBasket)} • ${i.shifts} shifts", "${i.sales} عملية بيع • المتوسط ${money(p.averageBasket)} • ${i.shifts} ورديات"), color = DT.SubText, fontSize = 12.sp)
        Text(Lang.t(
            "Discounts ${money(i.discountTotal)}${p.discountPercent?.let { String.format(Locale.US, " (%.1f%%)", it) } ?: ""} • refunds ${i.refunds} • voids ${i.voids} • drawer opens ${i.noSaleOpens}",
            "خصومات ${money(i.discountTotal)} • استرجاع ${i.refunds} • إلغاء ${i.voids} • فتح الدرج ${i.noSaleOpens}"), color = DT.SubText, fontSize = 12.sp)
        Text(Lang.t("Cash over or short: ${money(i.cashVariance)}", "فرق النقد: ${money(i.cashVariance)}"), color = if (i.cashVariance.isNegative()) DT.Red else DT.SubText, fontSize = 12.sp)
        p.flags.forEach { Text("• ${flagText(it)}", color = DT.Amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
    }
}

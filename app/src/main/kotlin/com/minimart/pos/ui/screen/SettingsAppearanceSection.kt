package com.minimart.pos.ui.screen

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minimart.pos.ui.components.Text
import com.minimart.pos.util.Lang
import android.bluetooth.BluetoothDevice
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minimart.pos.data.entity.UserRole
import com.minimart.pos.data.repository.SettingsRepository
import com.minimart.pos.printer.PrintResult
import com.minimart.pos.printer.ThermalPrinter
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.SyncViewModel
import com.minimart.pos.util.RoleManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Accent colour picker. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceSettingsSection(settingsRepo: SettingsRepository) {
    val scope = rememberCoroutineScope()
    DSection(tr(com.minimart.pos.R.string.set_appearance), Icons.Default.Palette, summary = com.minimart.pos.ui.theme.DT.accent.label) {
        Text(tr(com.minimart.pos.R.string.appearance_help),
            color = DT.SubText, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.minimart.pos.ui.theme.ThemeMode.entries.forEach { m ->
                val on = DT.themeMode == m
                Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (on) DT.Teal else DT.Surface2)
                    .border(1.dp, if (on) DT.Teal else DT.Border, RoundedCornerShape(12.dp))
                    .selectable(selected = on, role = androidx.compose.ui.semantics.Role.RadioButton) {
                        DT.themeMode = m                                      // instant
                        scope.launch { settingsRepo.setThemeMode(m.name) }    // remembered
                    }
                    .semantics { contentDescription = Lang.t("${m.label} theme", "المظهر: ${m.label}") },
                    contentAlignment = Alignment.Center) {
                    Text(m.label, color = if (on) Color.White else DT.OnSurface, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            com.minimart.pos.ui.theme.AppAccent.entries.forEach { a ->
                val picked = com.minimart.pos.ui.theme.DT.accent == a
                Box(
                    Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(a.palette.accent)
                        .border(if (picked) 3.dp else 1.dp, if (picked) Color.White else DT.Border,
                            androidx.compose.foundation.shape.CircleShape)
                        .selectable(selected = picked, role = androidx.compose.ui.semantics.Role.RadioButton) {
                            com.minimart.pos.ui.theme.DT.accent = a            // instant
                            scope.launch { settingsRepo.setAccent(a.name) }   // remembered
                        }
                        .semantics { contentDescription = Lang.t("${a.label} colour", "اللون: ${a.label}") },
                    contentAlignment = Alignment.Center
                ) { if (picked) Icon(Icons.Default.Check, null, tint = DT.Ink, modifier = Modifier.size(22.dp)) }
            }
        }
        Spacer(Modifier.height(14.dp))
        ThemeSwitch(Lang.t("Deep black", "أسود عميق"),
            Lang.t("Dark theme only. Near-black backgrounds. Easier on the eyes at night and saves battery on OLED screens.", "للوضع الداكن فقط. خلفيات شبه سوداء. أريح للعين ليلًا وتوفّر البطارية على شاشات OLED.") +
                if (DT.light) Lang.t(" Not showing now, because the light theme is on.", " غير ظاهر الآن لأن الوضع الفاتح مفعّل.") else "",
            DT.amoled) { on -> DT.amoled = on; scope.launch { settingsRepo.setAmoled(on) } }
        ThemeSwitch(Lang.t("High contrast", "تباين عالٍ"), Lang.t("Whiter text, brighter secondary text and stronger borders.", "نص أوضح، ونص ثانوي أسطع، وحدود أقوى."),
            DT.highContrast) { on -> DT.highContrast = on; scope.launch { settingsRepo.setHighContrast(on) } }
        val simpleHome by settingsRepo.simpleCashierHome.collectAsStateWithLifecycle(true)
        ThemeSwitch(Lang.t("Simple home for cashiers", "شاشة رئيسية مبسّطة للكاشير"),
            Lang.t("A cashier sees only the few buttons needed at the till (history, low stock, M-Pesa, customers). Owners and managers are not affected.",
                "يرى الكاشير الأزرار القليلة اللازمة عند الصندوق فقط (السجل، المخزون المنخفض، إم-بيسا، العملاء). لا يتأثر المالك والمدير."),
            simpleHome) { on -> scope.launch { settingsRepo.setSimpleCashierHome(on) } }
    }
}

@Composable
private fun ThemeSwitch(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // The whole row toggles and reads as one labelled switch, so a screen reader announces "Deep black, switch, off".
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp)
        .toggleable(value = checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = DT.OnSurface, fontWeight = FontWeight.SemiBold)
            Text(hint, color = DT.SubText, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = DT.Teal, uncheckedTrackColor = DT.Border,
                uncheckedThumbColor = DT.SubText, uncheckedBorderColor = DT.SubText.copy(0.6f)))
    }
}

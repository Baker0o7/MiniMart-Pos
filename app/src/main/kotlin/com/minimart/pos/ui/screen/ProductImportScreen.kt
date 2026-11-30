package com.minimart.pos.ui.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minimart.pos.ui.components.Text
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.ProductImportViewModel
import com.minimart.pos.util.AccountingFiles
import com.minimart.pos.util.Lang
import com.minimart.pos.util.ProductCsv
import java.io.ByteArrayOutputStream

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(14.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
private fun Btn(label: String, color: Color, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Button(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White, disabledContainerColor = color.copy(0.35f), disabledContentColor = Color.White.copy(0.7f))) {
        Text(label, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }

/** Bulk product CSV: export what you have, download a template, load a file, check the preview, then confirm. */
@Composable
fun ProductImportScreen(onBack: () -> Unit, userName: String = "", vm: ProductImportViewModel = hiltViewModel()) {
    val ui by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.load {
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = ByteArrayOutputStream(); val buf = ByteArray(8192); var total = 0
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        total += n; if (total > ProductCsv.MAX_CHARS) return@use null
                        out.write(buf, 0, n)
                    }
                    String(out.toByteArray(), Charsets.UTF_8)
                }
            } catch (e: Exception) { null }
        }
    }
    LaunchedEffect(ui.file) {
        ui.file?.let { AccountingFiles.share(context, listOf(it), "Products"); vm.clearFile() }
    }

    Column(Modifier.fillMaxSize().background(DT.Bg)) {
        GradientHeader(title = Lang.t("Import and export products", "استيراد وتصدير المنتجات"), subtitle = null, onBack = onBack)
        val preview = ui.preview
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            ui.message?.let { m -> item { Text(m, color = if (ui.error) DT.Red else DT.Green, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DT.Surface).padding(12.dp)) } }
            if (ui.busy) item { Box(Modifier.fillMaxWidth().padding(8.dp)) { CircularProgressIndicator(color = DT.Teal, modifier = Modifier.size(28.dp)) } }
            if (preview == null) {
                item {
                    Panel {
                        Text(Lang.t("Add many products at once", "أضف منتجات كثيرة دفعة واحدة"), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(Lang.t("Download the template, fill it in a spreadsheet, save as CSV, then choose the file. You will see a check before anything is saved.", "نزّل القالب واملأه في جدول بيانات واحفظه بصيغة CSV ثم اختر الملف. سترى فحصًا قبل حفظ أي شيء."), color = DT.SubText, fontSize = 12.sp)
                        Text(Lang.t("Only name and price are required. Products that already have the same barcode are updated, but their stock is not changed.", "الاسم والسعر فقط مطلوبان. المنتجات ذات الباركود نفسه تُحدَّث لكن لا يتغير مخزونها."), color = DT.SubText, fontSize = 12.sp)
                        Btn(Lang.t("Choose a CSV file", "اختر ملف CSV"), DT.Teal, !ui.busy, Modifier.fillMaxWidth()) { picker.launch("*/*") }
                        OutlinedButton(onClick = { vm.template(context) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) { Text(Lang.t("Download the template", "تنزيل القالب"), color = DT.TealLight, fontSize = 13.sp) }
                    }
                }
                item {
                    Panel {
                        Text(Lang.t("Export", "تصدير"), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(Lang.t("Send every product to a spreadsheet. You can edit prices there and import the file back.", "أرسل كل المنتجات إلى جدول بيانات. يمكنك تعديل الأسعار ثم استيراد الملف مجددًا."), color = DT.SubText, fontSize = 12.sp)
                        OutlinedButton(onClick = { vm.exportAll(context) }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) { Text(Lang.t("Export all products", "تصدير كل المنتجات"), color = DT.TealLight, fontSize = 13.sp) }
                    }
                }
            } else {
                item {
                    Panel {
                        Text(Lang.t("Check before saving", "افحص قبل الحفظ"), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(Lang.t("${preview.parse.rows} rows read", "تمت قراءة ${preview.parse.rows} صفًا"), color = DT.SubText, fontSize = 12.sp)
                        Text(Lang.t("${preview.create.size} new products", "${preview.create.size} منتجًا جديدًا"), color = DT.Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(Lang.t("${preview.update.size} existing products to update", "${preview.update.size} منتجًا موجودًا سيُحدَّث"), color = DT.TealLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        if (preview.parse.problems.isNotEmpty()) Text(Lang.t("${preview.parse.problems.size} rows have problems and will be skipped", "${preview.parse.problems.size} صفوف بها مشاكل وسيتم تخطيها"), color = DT.Amber, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Btn(Lang.t("Import", "استيراد"), DT.Teal, !ui.busy && (preview.create.isNotEmpty() || preview.update.isNotEmpty()), Modifier.weight(1f)) { vm.confirm(userName) }
                            OutlinedButton(onClick = { vm.cancelPreview() }, modifier = Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) { Text(Lang.t("Cancel", "إلغاء"), color = DT.SubText, fontSize = 13.sp) }
                        }
                    }
                }
                if (preview.parse.problems.isNotEmpty()) {
                    item { Text(Lang.t("Problems (first 50)", "المشاكل (أول 50)"), color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                    items(preview.parse.problems.take(50)) { p ->
                        Text((if (p.row > 0) Lang.t("Line ${p.row}: ", "السطر ${p.row}: ") else "") + p.message, color = DT.Amber, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DT.Surface).padding(10.dp))
                    }
                }
            }
        }
    }
}

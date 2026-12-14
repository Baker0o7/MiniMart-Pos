package com.minimart.pos.ui.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minimart.pos.ui.components.Text
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.AssistantViewModel
import com.minimart.pos.util.AnswerFormat
import com.minimart.pos.util.Lang

/**
 * "Ask your shop": a question box answered by a language model that runs on this phone. The app supplies every figure from
 * the books; if the model quotes a number that is not in the books the answer is replaced by the plain facts.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(onBack: () -> Unit, vm: AssistantViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var question by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.addModel(uri) }

    Column(Modifier.fillMaxSize().background(DT.Bg)) {
        GradientHeader(title = Lang.t("Ask your shop", "اسأل متجرك"), subtitle = Lang.t("Runs on this phone, no internet needed", "يعمل على هذا الهاتف دون إنترنت"), onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().background(DT.Surface, RoundedCornerShape(16.dp)).border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(Lang.t("Assistant model", "نموذج المساعد"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    if (ui.modelMb <= 0) Text(Lang.t("Setup: 1) get a .litertlm model file onto this phone, 2) tap Add model file, 3) ask a question.", "الإعداد: ١) ضع ملف نموذج .litertlm على هذا الهاتف، ٢) اضغط إضافة ملف النموذج، ٣) اسأل."), color = DT.TealLight, fontSize = 12.sp)
                    Text(
                        if (ui.modelMb > 0 && ui.blocker == null) Lang.t("Ready · ${ui.modelMb} MB on this phone", "جاهز · ${ui.modelMb} ميغابايت على هذا الهاتف")
                        else if (ui.modelMb > 0) Lang.t("Added: ${ui.modelMb} MB", "تمت الإضافة: ${ui.modelMb} ميغابايت")
                        else Lang.t("Not added yet. Pick a .litertlm model file from this phone (for example a Gemma model from the LiteRT Community on Hugging Face). It is several hundred MB and stays on this phone.",
                            "لم تتم الإضافة بعد. اختر ملف نموذج .litertlm من هذا الهاتف. حجمه مئات الميغابايت ويبقى على هذا الهاتف."),
                        color = DT.SubText, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = !ui.busy, onClick = { picker.launch("*/*") }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (ui.modelMb > 0) Lang.t("Replace model", "استبدال النموذج") else Lang.t("Add model file", "إضافة ملف النموذج"), color = DT.TealLight)
                        }
                        if (ui.modelMb > 0) TextButton(enabled = !ui.busy, onClick = { vm.removeModel() }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(Lang.t("Remove", "إزالة"), color = DT.Red)
                        }
                    }
                }
            }
            ui.blocker?.let { Text(it, color = DT.Amber, fontSize = 13.sp) }
            OutlinedTextField(
                value = question, onValueChange = { question = it.take(300) }, enabled = ui.blocker == null && !ui.busy,
                label = { Text(Lang.t("Ask about sales, profit, best sellers or low stock", "اسأل عن المبيعات أو الربح أو الأكثر مبيعاً أو المخزون المنخفض")) },
                colors = dColors(), modifier = Modifier.fillMaxWidth(),
                singleLine = false, maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (question.isNotBlank() && ui.blocker == null && !ui.busy) { vm.ask(question); question = "" } })
            )
            Button(enabled = ui.blocker == null && !ui.busy && question.isNotBlank(), onClick = { vm.ask(question); question = "" }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(Lang.t("Ask", "اسأل"))
            }
            if (ui.busy) Row(Modifier.fillMaxWidth().background(DT.Surface, RoundedCornerShape(16.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = DT.Teal, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                Column {
                    ui.pending?.let { Text(it, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    Text(ui.note ?: Lang.t("Reading your records and thinking… this can take up to a minute on this phone.", "جارٍ قراءة سجلاتك والتفكير… قد يستغرق دقيقة على هذا الهاتف."), color = DT.SubText, fontSize = 12.sp)
                }
            } else ui.note?.let { Text(it, color = DT.SubText, fontSize = 12.sp) }

            if (ui.blocker == null && !ui.busy) {
                val next = AnswerFormat.nextQuestions(ui.turns.map { it.question }, if (ui.turns.isEmpty()) 5 else 3)
                if (next.isNotEmpty()) {
                    Text(if (ui.turns.isEmpty()) Lang.t("Try asking", "جرّب أن تسأل") else Lang.t("Ask next", "اسأل بعد ذلك"), color = DT.SubText, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        next.forEach { (en, ar) ->
                            val text = Lang.t(en, ar)
                            Box(Modifier.heightIn(min = 48.dp)
                                .background(DT.Surface, RoundedCornerShape(24.dp)).border(1.dp, DT.Border, RoundedCornerShape(24.dp))
                                .clickable(role = Role.Button) { vm.ask(text) }
                                .padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text(text, color = DT.TealLight, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            ui.turns.forEach { t ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(t.question, color = DT.SubText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Box(Modifier.fillMaxWidth().background(DT.Surface, RoundedCornerShape(16.dp)).border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (t.fromModel) Text(t.answer, color = Color.White, fontSize = 15.sp, lineHeight = 21.sp)
                            else AnswerFormat.rows(t.answer).forEach { r ->
                                Column {
                                    Text(r.label, color = DT.SubText, fontSize = 11.sp)
                                    if (r.value.isNotEmpty()) Text(r.value, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            t.note?.let { Text(it, color = DT.Amber, fontSize = 11.sp) }
                            Text(
                                if (t.fromModel) Lang.t("Written by the on-device assistant from your records. Check important figures in Reports.", "كتبه المساعد على الهاتف من سجلاتك. راجع الأرقام المهمة في التقارير.")
                                else Lang.t("Facts from your records.", "حقائق من سجلاتك."),
                                color = DT.SubText, fontSize = 11.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("answer", t.answer))
                                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Copy", "نسخ"), color = DT.TealLight) }
                                TextButton(onClick = {
                                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t.question + "\n" + t.answer)
                                    context.startActivity(Intent.createChooser(send, null))
                                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Share", "مشاركة"), color = DT.TealLight) }
                            }
                        }
                    }
                }
            }
            if (ui.turns.size > 1) TextButton(onClick = { vm.clearHistory() }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(Lang.t("Clear answers", "مسح الإجابات"), color = DT.SubText)
            }
        }
    }
}

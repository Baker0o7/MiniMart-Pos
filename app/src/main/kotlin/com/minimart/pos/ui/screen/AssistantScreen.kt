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
import com.minimart.pos.util.AssistantSuggestions
import com.minimart.pos.util.Lang

/**
 * "Ask your shop": a question box answered by a language model that runs on this phone. The app supplies every figure from
 * the books; if the model quotes a number that is not in the books the answer is replaced by the plain facts.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(onBack: () -> Unit, vm: AssistantViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var question by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.addModel(uri) }

    Column(Modifier.fillMaxSize().background(DT.Bg)) {
        GradientHeader(title = Lang.t("Ask your shop", "اسأل متجرك"), subtitle = Lang.t("Runs on this phone, no internet needed", "يعمل على هذا الهاتف دون إنترنت"), onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().background(DT.Surface, RoundedCornerShape(16.dp)).border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(Lang.t("Assistant model", "نموذج المساعد"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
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
                keyboardActions = KeyboardActions(onSend = { if (question.isNotBlank() && ui.blocker == null && !ui.busy) vm.ask(question) })
            )
            if (ui.blocker == null && !ui.busy) {
                Text(Lang.t("Try asking", "جرّب أن تسأل"), color = DT.SubText, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistantSuggestions.all.forEach { (en, ar) ->
                        val text = Lang.t(en, ar)
                        Box(Modifier.heightIn(min = 48.dp)
                            .background(DT.Surface, RoundedCornerShape(24.dp)).border(1.dp, DT.Border, RoundedCornerShape(24.dp))
                            .clickable(role = Role.Button) { question = text; vm.ask(text) }
                            .padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(text, color = DT.TealLight, fontSize = 13.sp)
                        }
                    }
                }
            }
            Button(enabled = ui.blocker == null && !ui.busy && question.isNotBlank(), onClick = { vm.ask(question) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(Lang.t("Ask", "اسأل"))
            }
            if (ui.busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = DT.Teal, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                Text(ui.note ?: Lang.t("Thinking… this can take up to a minute on this phone.", "جارٍ التفكير… قد يستغرق دقيقة على هذا الهاتف."), color = DT.SubText, fontSize = 12.sp)
            } else ui.note?.let { Text(it, color = DT.SubText, fontSize = 12.sp) }
            ui.answer?.let { a ->
                ui.asked?.let { Text(it, color = DT.SubText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                Box(Modifier.fillMaxWidth().background(DT.Surface, RoundedCornerShape(16.dp)).border(1.dp, DT.Border, RoundedCornerShape(16.dp)).padding(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(a, color = Color.White, fontSize = 14.sp)
                        Text(
                            if (ui.fromModel) Lang.t("Written by the on-device assistant from your records. Check important figures in Reports.", "كتبه المساعد على الهاتف من سجلاتك. راجع الأرقام المهمة في التقارير.")
                            else Lang.t("Facts from your records.", "حقائق من سجلاتك."),
                            color = DT.SubText, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

package com.minimart.pos.ui.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minimart.pos.ui.components.Text
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.AssistantTurn
import com.minimart.pos.ui.viewmodel.AssistantViewModel
import com.minimart.pos.util.AnswerFormat
import com.minimart.pos.util.Lang

private val AskBubble = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 4.dp, bottomStart = 18.dp)
private val AnswerBubble = RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 18.dp)

/**
 * "Ask your shop", laid out like a chat: your questions on the right, the assistant's answers on the left, newest at the
 * bottom next to the keyboard. The app supplies every figure from the books; if the model quotes a number that is not in
 * the books the answer is replaced by the plain facts.
 */
@Composable
fun AssistantScreen(onBack: () -> Unit, vm: AssistantViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var question by rememberSaveable { mutableStateOf("") }
    var manage by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.addModel(uri) }
    val ready = ui.modelMb > 0 && ui.blocker == null
    val canAsk = ready && !ui.busy
    fun send(text: String) { if (text.isNotBlank() && canAsk) { vm.ask(text); question = "" } }

    Column(Modifier.fillMaxSize().background(DT.Bg).imePadding()) {
        GradientHeader(title = Lang.t("Ask your shop", "اسأل متجرك"), subtitle = Lang.t("Runs on this phone, no internet needed", "يعمل على هذا الهاتف دون إنترنت"), onBack = onBack)

        // Model status: one calm line when all is well; the controls open only when needed.
        val open = manage || ui.modelMb <= 0
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(DT.Surface)
                .border(1.dp, DT.Border, RoundedCornerShape(24.dp))
                .clickable(enabled = ui.modelMb > 0, role = Role.Button) { manage = !manage }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (ready) DT.Green else DT.Amber))
                Text(
                    when {
                        ready -> Lang.t("Assistant ready · ${ui.modelMb} MB", "المساعد جاهز · ${ui.modelMb} ميغابايت")
                        ui.modelMb > 0 -> Lang.t("Assistant needs attention", "المساعد يحتاج انتباهك")
                        else -> Lang.t("Assistant not set up yet", "المساعد غير مُعدّ بعد")
                    }, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (ui.modelMb > 0) Text(if (open) Lang.t("Hide", "إخفاء") else Lang.t("Manage", "إدارة"), color = DT.TealLight, fontSize = 12.sp)
            }
            if (open) Column(Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (ui.modelMb <= 0) Text(Lang.t("Setup: 1) put a .litertlm model file on this phone, 2) tap Add model file, 3) ask a question. The file is several hundred MB and stays on this phone.", "الإعداد: ١) ضع ملف نموذج .litertlm على هذا الهاتف، ٢) اضغط إضافة ملف النموذج، ٣) اسأل. حجم الملف مئات الميغابايت ويبقى على هذا الهاتف."), color = DT.SubText, fontSize = 12.sp)
                else ui.blocker?.let { Text(it, color = DT.Amber, fontSize = 12.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = !ui.busy, onClick = { picker.launch("*/*") }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (ui.modelMb > 0) Lang.t("Replace model", "استبدال النموذج") else Lang.t("Add model file", "إضافة ملف النموذج"), color = DT.TealLight)
                    }
                    if (ui.modelMb > 0) TextButton(enabled = !ui.busy, onClick = { vm.removeModel() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Remove", "إزالة"), color = DT.Red) }
                    if (ui.turns.isNotEmpty()) TextButton(onClick = { vm.clearHistory() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Clear chat", "مسح المحادثة"), color = DT.SubText) }
                }
            }
            ui.note?.let { if (!ui.busy) Text(it, color = DT.SubText, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp, start = 4.dp)) }
        }

        // Newest at the bottom: the list runs from the bottom up, so the first item is the lowest.
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (ui.busy) item(key = "typing") { Typing(ui.pending, ui.note) }
            items(ui.turns) { t -> Turn(t, context) }
            if (ui.turns.isEmpty() && !ui.busy) item(key = "welcome") { Welcome(ready) }
        }

        // Next questions, one swipeable row right above the keyboard.
        if (canAsk) {
            val next = AnswerFormat.nextQuestions(ui.turns.map { it.question }, 5)
            if (next.isNotEmpty()) LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(next, key = { it.first }) { (en, ar) ->
                    val text = Lang.t(en, ar)
                    Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(DT.Surface).border(1.dp, DT.Border, RoundedCornerShape(24.dp))
                        .clickable(role = Role.Button) { send(text) }.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.AutoAwesome, null, tint = DT.TealLight, modifier = Modifier.size(14.dp))
                        Text(text, color = DT.TealLight, fontSize = 13.sp)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = question, onValueChange = { question = it.take(300) }, enabled = ready && !ui.busy, shape = RoundedCornerShape(24.dp),
                placeholder = { Text(Lang.t("Ask about sales, profit or stock", "اسأل عن المبيعات أو الربح أو المخزون"), fontSize = 14.sp) },
                colors = dColors(), modifier = Modifier.weight(1f), maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send(question) })
            )
            val can = canAsk && question.isNotBlank()
            Box(Modifier.size(52.dp).clip(CircleShape).background(if (can) DT.Teal else DT.Surface)
                .clickable(enabled = can, role = Role.Button) { send(question) }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = Lang.t("Send question", "إرسال السؤال"), tint = if (can) Color.White else DT.SubText, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun Avatar() {
    Box(Modifier.size(32.dp).clip(CircleShape).background(DT.Teal.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.AutoAwesome, null, tint = DT.TealLight, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Welcome(ready: Boolean) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(DT.Teal.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.AutoAwesome, null, tint = DT.TealLight, modifier = Modifier.size(34.dp))
        }
        Text(Lang.t("Ask anything about your shop", "اسأل أي شيء عن متجرك"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(
            if (ready) Lang.t("Answers come from your own records, on this phone. Tap a question below or type your own.", "الإجابات من سجلاتك أنت، على هذا الهاتف. اضغط سؤالاً أدناه أو اكتب سؤالك.")
            else Lang.t("Set up the assistant above, then ask about sales, profit, best sellers and stock.", "أعدّ المساعد أعلاه ثم اسأل عن المبيعات والربح والأكثر مبيعاً والمخزون."),
            color = DT.SubText, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
    }
}

@Composable
private fun Typing(pending: String?, note: String?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        pending?.let { QuestionBubble(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Avatar()
            Row(Modifier.background(DT.Surface, AnswerBubble).border(1.dp, DT.Border, AnswerBubble).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = DT.Teal, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(note ?: Lang.t("Reading your records… up to a minute on this phone.", "جارٍ قراءة سجلاتك… قد يستغرق دقيقة على هذا الهاتف."), color = DT.SubText, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun QuestionBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(Modifier.widthIn(max = 300.dp).background(DT.Teal.copy(alpha = 0.22f), AskBubble).border(1.dp, DT.Teal.copy(alpha = 0.5f), AskBubble).padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(text, color = Color.White, fontSize = 14.sp)
        }
    }
}

@Composable
private fun Turn(t: AssistantTurn, context: Context) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QuestionBubble(t.question)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Avatar()
            Column(Modifier.weight(1f).background(DT.Surface, AnswerBubble).border(1.dp, DT.Border, AnswerBubble).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (t.fromModel) Text(t.answer, color = Color.White, fontSize = 15.sp, lineHeight = 22.sp)
                else AnswerFormat.rows(t.answer).forEach { r ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(r.label, color = DT.SubText, fontSize = 11.sp)
                        if (r.value.isNotEmpty()) Text(r.value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                t.note?.let { Text(it, color = DT.Amber, fontSize = 11.sp) }
                com.minimart.pos.util.AssistantMemory.peakNote(t.peakMb)?.let { Text(it, color = DT.SubText, fontSize = 11.sp) }
                Text(
                    if (t.fromModel) Lang.t("Written by the on-device assistant from your records. Check important figures in Reports.", "كتبه المساعد على الهاتف من سجلاتك. راجع الأرقام المهمة في التقارير.")
                    else Lang.t("Facts from your records.", "حقائق من سجلاتك."), color = DT.SubText, fontSize = 11.sp)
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

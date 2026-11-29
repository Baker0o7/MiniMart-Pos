package com.minimart.pos.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minimart.pos.ui.components.Text
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.ApprovalViewModel
import com.minimart.pos.util.Lang
import com.minimart.pos.util.SensitiveAction

/** The supervisor types their own PIN on the cashier's device. [detail] is written to the activity log with the approval. */
@Composable
fun SupervisorApprovalDialog(
    action: SensitiveAction, detail: String,
    onApproved: () -> Unit, onDismiss: () -> Unit,
    vm: ApprovalViewModel = hiltViewModel()
) {
    var pin by remember { mutableStateOf("") }
    val error by vm.error.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val what = when (action) {
        SensitiveAction.DISCOUNT -> Lang.t("a discount", "خصم")
        SensitiveAction.REFUND -> Lang.t("a refund", "استرجاع")
        SensitiveAction.VOID -> Lang.t("cancelling this sale", "إلغاء هذا البيع")
    }
    AlertDialog(
        onDismissRequest = { vm.clearError(); onDismiss() },
        containerColor = DT.Surface,
        title = { Text(Lang.t("Supervisor approval", "موافقة المشرف"), color = DT.OnSurface, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(Lang.t("An owner or manager must approve $what. Ask them to type their PIN.", "يجب أن يوافق المالك أو المدير على $what. اطلب منه كتابة رمزه."), color = DT.SubText, fontSize = 13.sp)
                OutlinedTextField(
                    value = pin, onValueChange = { pin = it.filter { c -> c.isDigit() }.take(8); vm.clearError() },
                    label = { Text(Lang.t("Supervisor PIN", "رمز المشرف"), color = DT.SubText, fontSize = 12.sp) },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = dColors()
                )
                error?.let { Text(it, color = DT.Red, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.approve(pin, action, detail) { pin = ""; onApproved() } }, enabled = pin.length >= 4 && !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(Lang.t("Approve", "موافقة"), color = if (pin.length >= 4 && !busy) DT.Teal else DT.SubText, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = { vm.clearError(); onDismiss() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(Lang.t("Cancel", "إلغاء"), color = DT.SubText) } }
    )
}

package com.minimart.pos.ui.screen

import androidx.compose.animation.animateContentSize
import androidx.compose.ui.draw.rotate
import com.minimart.pos.ui.components.Text
import android.bluetooth.BluetoothDevice
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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


// ─── Helpers ─────────────────────────────────────────────────────────────────

/**
 * What the owner typed in the Settings search box. Sections whose title or summary do not contain it hide themselves
 * and matching ones open, so no section needs to know about searching. Cleared when the screen is left.
 */
internal object SettingsSearch {
    var query by mutableStateOf("")

    fun matches(title: String, summary: String?): Boolean =
        query.isBlank() || title.contains(query.trim(), ignoreCase = true) || summary?.contains(query.trim(), ignoreCase = true) == true
}

@Composable
internal fun DSection(
    title: String,
    icon: ImageVector,
    summary: String? = null,
    initiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    // Remembered per title so a rotation doesn't snap every section back to its default.
    var openByHand by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    val searching = SettingsSearch.query.isNotBlank()
    if (!SettingsSearch.matches(title, summary)) return
    // While searching, a match is shown open; the saved open/closed choice comes back when the search is cleared.
    val expanded = openByHand || searching
    Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(DT.Surface)
        .border(1.dp, DT.Border.copy(alpha = 0.7f), RoundedCornerShape(20.dp)).animateContentSize()) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(
                        role = androidx.compose.ui.semantics.Role.Button,
                        onClickLabel = if (expanded) com.minimart.pos.util.Lang.t("Collapse $title", "طيّ $title") else com.minimart.pos.util.Lang.t("Expand $title", "توسيع $title")
                    ) { openByHand = !openByHand }
                    .semantics(mergeDescendants = true) { stateDescription = if (expanded) com.minimart.pos.util.Lang.t("Expanded", "موسّع") else com.minimart.pos.util.Lang.t("Collapsed", "مطوي") },
                verticalAlignment = Alignment.CenterVertically
            ) {
                // A soft tinted tile behind the icon makes each section easy to find while scrolling.
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(DT.Teal.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = DT.Teal, modifier = Modifier.size(21.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = DT.OnSurface, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                        modifier = Modifier.semantics { heading() })
                    if (!expanded && summary != null) {
                        Text(summary, color = DT.SubText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val turn by androidx.compose.animation.core.animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
                Icon(Icons.Default.ExpandMore,
                    if (expanded) com.minimart.pos.util.Lang.t("Collapse", "طيّ") else com.minimart.pos.util.Lang.t("Expand", "توسيع"),
                    tint = DT.SubText, modifier = Modifier.size(24.dp).rotate(turn))
            }
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(bottom = 8.dp)) {
                    Box(Modifier.fillMaxWidth().padding(bottom = 10.dp).height(1.dp).background(DT.Border.copy(alpha = 0.6f)))
                    content()
                }
            }
        }
    }
}

/** The search box at the top of Settings. */
@Composable
internal fun SettingsSearchBar() {
    val hint = com.minimart.pos.util.Lang.t("Search settings", "ابحث في الإعدادات")
    OutlinedTextField(
        value = SettingsSearch.query, onValueChange = { SettingsSearch.query = it.take(40) },
        placeholder = { Text(hint, color = DT.SubText) },
        leadingIcon = { Icon(Icons.Default.Search, null, tint = DT.SubText) },
        trailingIcon = {
            if (SettingsSearch.query.isNotEmpty()) {
                IconButton(onClick = { SettingsSearch.query = "" }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, com.minimart.pos.util.Lang.t("Clear search", "مسح البحث"), tint = DT.SubText)
                }
            }
        },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        shape = RoundedCornerShape(28.dp), colors = dColors()
    )
}

@Composable
internal fun DField(value: String, onValueChange: (String) -> Unit, label: String, icon: ImageVector? = null, numeric: Boolean = false, isText: Boolean = false) {
    OutlinedTextField(value = value, onValueChange = onValueChange,
        label = { Text(label, color = DT.SubText, style = MaterialTheme.typography.labelSmall) },
        leadingIcon = icon?.let { { Icon(it, null, tint = DT.SubText, modifier = Modifier.size(18.dp)) } },
        // Next moves to the following field instead of closing the keyboard. Names get capital letters and spell-check;
        // keys and codes (isText = false) get neither, so a pasted or typed key is never "corrected".
        keyboardOptions = KeyboardOptions(
            keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
            capitalization = if (isText) androidx.compose.ui.text.input.KeyboardCapitalization.Words else androidx.compose.ui.text.input.KeyboardCapitalization.None,
            autoCorrectEnabled = isText,
            imeAction = androidx.compose.ui.text.input.ImeAction.Next),
        singleLine = true, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp), colors = dColors())
}

/** Full-width save button that is only live when something changed and confirms with "✓ Saved". */
@Composable
internal fun SaveButton(label: String, enabled: Boolean, color: Color, icon: ImageVector? = null, onSave: () -> Unit) {
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(saved) { if (saved) { kotlinx.coroutines.delay(2500); saved = false } }
    Button(
        onClick = { onSave(); saved = true },
        enabled = enabled || saved,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color, contentColor = Color.White,
            disabledContainerColor = color.copy(0.35f), disabledContentColor = DT.Ink.copy(0.7f)
        )
    ) {
        if (!saved && icon != null) {
            Icon(icon, null, tint = DT.Ink, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(if (saved) "✓ Saved" else label, fontWeight = FontWeight.Bold)
    }
}

@Composable internal fun SSubTitle(text: String) {
    Text(text, color = DT.SubText, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = 4.dp))
}

@Composable internal fun HDivider() = HorizontalDivider(color = DT.Border, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 4.dp))

@Composable internal fun DMenuRow(label: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(label, color = color, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ChevronRight, null, tint = DT.SubText, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable internal fun dColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = DT.Teal, unfocusedBorderColor = DT.Border,
    focusedTextColor = DT.OnSurface, unfocusedTextColor = DT.OnSurface,
    cursorColor = DT.Teal, focusedContainerColor = DT.Bg, unfocusedContainerColor = DT.Bg
)

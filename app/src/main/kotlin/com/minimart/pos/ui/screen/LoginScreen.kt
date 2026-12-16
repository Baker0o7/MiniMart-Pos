package com.minimart.pos.ui.screen

import com.minimart.pos.ui.components.Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import com.minimart.pos.ui.theme.DT
import com.minimart.pos.ui.viewmodel.AuthViewModel
import kotlinx.coroutines.delay

private const val MAX_ATTEMPTS = 3

@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit,
    vm: AuthViewModel = hiltViewModel()
) {
    val state   = vm.uiState.collectAsStateWithLifecycle().value
    val context = LocalContext.current

    var username       by remember { mutableStateOf("admin") }
    var pin            by remember { mutableStateOf("") }
    var showPin        by remember { mutableStateOf(false) }
    // Bug fix: lockout used to be local `remember {}` state, wiped on process death —
    // force-closing the app trivially reset the "3 failed attempts" lockout. Now sourced
    // from AuthViewModel, which persists it via DataStore (see SettingsRepository).
    val lockedOut      = state.isLockedOut
    val lockoutSeconds = state.lockoutRemainingSeconds

    LaunchedEffect(state.isLoggedIn) { if (state.isLoggedIn) onLoginSuccess() }
    LaunchedEffect(pin) {
        if (pin.length == 6) {
            kotlinx.coroutines.delay(50)
            vm.login(username, pin); pin = ""
        }
    }
    LaunchedEffect(lockedOut) { if (lockedOut) pin = "" }
    // A wrong PIN gives a firm buzz as well as the message, so it is felt even when the screen is not being watched.
    val errorHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(state.failedAttempts) {
        if (state.failedAttempts > 0) errorHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
    }

    // Biometric
    val bioTitle = tr(com.minimart.pos.R.string.login_bio_title)
    val bioSubtitle = tr(com.minimart.pos.R.string.login_bio_subtitle)
    val bioUsePin = tr(com.minimart.pos.R.string.login_bio_use_pin)
    fun launchBiometric() {
        // Bug fix: previously showed the prompt for ANY device with biometric hardware
        // enrolled, regardless of whether any account had opted in — and on success,
        // logged in as whatever username happened to be typed in the field. Now gated
        // on a specific user having explicitly bound biometric login via Settings.
        if (!state.biometricEnabled) return
        try {
            val activity = context as? FragmentActivity ?: return
            val bio = BiometricManager.from(context)
            if (bio.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) != BiometricManager.BIOMETRIC_SUCCESS) return
            val executor = ContextCompat.getMainExecutor(context)
            val prompt = BiometricPrompt(activity, executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) {
                        vm.loginWithBiometric()
                    }
                })
            prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
                .setTitle(bioTitle).setSubtitle(bioSubtitle)
                .setNegativeButtonText(bioUsePin).build())
        } catch (_: Exception) {}
    }
    LaunchedEffect(state.biometricEnabled) { if (state.biometricEnabled) launchBiometric() }


    // Emerald "glass" palette for this screen
    // On the light theme the same screen uses the app's light palette, so it matches the rest of the app
    // (and the light status and navigation bars) instead of staying a dark island.
    val light   = DT.light
    val ink     = DT.Ink
    val bgTop   = if (light) DT.DashTop else Color(0xFF04201A)
    val bgMid   = if (light) DT.Bg else Color(0xFF031612)
    val bgBot   = if (light) DT.Bg else Color(0xFF020E0B)
    val emerald = if (light) DT.TealLight else Color(0xFF1DE9A6)
    val glassHi = if (light) DT.Surface else Color(0xFF0F4338)
    val glassLo = if (light) DT.Surface2 else Color(0xFF0A2E27)
    val glassBd = if (light) DT.Border else Color(0xFF1E7A63)
    val fieldBg = if (light) DT.Surface else Color(0xFF051C17)
    val emptyBox = if (light) DT.Surface2 else Color(0xFF082923)

    Box(modifier = Modifier.fillMaxSize()
        .background(Brush.verticalGradient(listOf(bgTop, bgMid, bgBot)))) {

        // Decorative arcs: top-left and bottom
        Box(modifier = Modifier.size(280.dp).offset(x = (-150).dp, y = (-170).dp)
            .clip(CircleShape).background(emerald.copy(0.05f))
            .border(1.5.dp, emerald.copy(0.35f), CircleShape).align(Alignment.TopStart))
        Box(modifier = Modifier.size(520.dp).offset(x = (-60).dp, y = 380.dp)
            .clip(CircleShape).background(emerald.copy(0.04f))
            .border(1.5.dp, emerald.copy(0.25f), CircleShape).align(Alignment.BottomStart))

        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {

            // Logo tile with glow
            Box(modifier = Modifier.size(76.dp)
                .shadow(24.dp, RoundedCornerShape(24.dp), ambientColor = emerald, spotColor = emerald)
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF16C79A), Color(0xFF07654F))))
                .border(1.5.dp, emerald.copy(0.6f), RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Default.ShoppingCart, null, tint = Color.White, modifier = Modifier.size(40.dp))
            }
            Spacer(Modifier.height(10.dp))
            Row {
                Text("MiniMart ", color = ink, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp)
                Text("POS", color = emerald, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp)
            }
            Text(tr(com.minimart.pos.R.string.login_tagline), color = ink.copy(0.85f), fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            Box(Modifier.width(44.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(emerald))
            Spacer(Modifier.height(12.dp))

            // Login card
            Box(modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(Brush.verticalGradient(if (light) listOf(DT.CardTop, DT.CardBottom) else listOf(Color(0xFF0B3B31), Color(0xFF082A24))))
                .border(1.2.dp, emerald.copy(0.45f), RoundedCornerShape(26.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {

                    Text(tr(com.minimart.pos.R.string.login_welcome), color = ink,
                        fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)

                    // Username (pill)
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr(com.minimart.pos.R.string.login_username), color = emerald, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 6.dp))
                        OutlinedTextField(value = username, onValueChange = { username = it },
                            leadingIcon = { Icon(Icons.Default.Person, null, tint = emerald) },
                            singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None, imeAction = androidx.compose.ui.text.input.ImeAction.Next), modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(50),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = emerald, unfocusedBorderColor = glassBd,
                                focusedTextColor = ink, unfocusedTextColor = ink,
                                cursorColor = emerald,
                                focusedContainerColor = fieldBg, unfocusedContainerColor = fieldBg))
                    }

                    // PIN label + boxes
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(tr(com.minimart.pos.R.string.login_pin), color = ink.copy(0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 6.dp))
                            TextButton(onClick = { showPin = !showPin },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                                Icon(if (showPin) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    null, tint = emerald, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (showPin) tr(com.minimart.pos.R.string.hide) else tr(com.minimart.pos.R.string.show), color = emerald, fontSize = 13.sp)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            repeat(6) { i ->
                                val filled = i < pin.length
                                Box(modifier = Modifier.weight(1f).aspectRatio(1.05f).clip(RoundedCornerShape(16.dp))
                                    .background(if (filled) emerald.copy(0.18f) else emptyBox)
                                    .border(1.5.dp, if (filled) emerald else glassBd, RoundedCornerShape(16.dp)),
                                    contentAlignment = Alignment.Center) {
                                    if (showPin && filled) {
                                        Text(pin[i].toString(), color = emerald,
                                            fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                                    } else if (filled) {
                                        Box(Modifier.size(11.dp).clip(CircleShape).background(emerald))
                                    }
                                }
                            }
                        }
                    }

                    // Lockout banner
                    AnimatedVisibility(visible = lockedOut) {
                        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(DT.Red.copy(0.12f)).border(1.dp, DT.Red.copy(0.3f), RoundedCornerShape(12.dp))
                            .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Lock, null, tint = DT.Red, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(tr(com.minimart.pos.R.string.login_locked, lockoutSeconds), color = DT.Red, fontSize = 13.sp)
                        }
                    }

                    // Error banner
                    AnimatedVisibility(visible = state.error != null && !lockedOut) {
                        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(DT.Red.copy(0.1f)).border(1.dp, DT.Red.copy(0.25f), RoundedCornerShape(12.dp))
                            .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ErrorOutline, null, tint = DT.Red, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(state.error ?: "", color = DT.Red, fontSize = 12.sp)
                        }
                    }

                    // Attempts warning
                    if (state.failedAttempts in 1 until MAX_ATTEMPTS && !lockedOut) {
                        val remaining = MAX_ATTEMPTS - state.failedAttempts
                        Text(androidx.compose.ui.res.pluralStringResource(com.minimart.pos.R.plurals.login_attempts_left, remaining, remaining),
                            color = DT.Amber, fontSize = 12.sp)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Numeric keypad (its own composable so a key tap does not redraw the whole screen)
            val onKey = remember {
                { key: String ->
                    when (key) {
                        "⌫" -> { if (pin.isNotEmpty()) pin = pin.dropLast(1) }
                        "✓" -> { if (pin.isNotEmpty()) { vm.login(username, pin); pin = "" } }
                        else -> { if (pin.length < 6) pin += key }
                    }
                }
            }
            LoginKeypad(light = light, glassHi = glassHi, glassLo = glassLo, glassBd = glassBd, ink = ink, enabled = !lockedOut && !state.isLoading, onKey = onKey)

            Spacer(Modifier.height(8.dp))

            // Biometric + loading row
            Row(horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                if (state.isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = emerald, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(tr(com.minimart.pos.R.string.login_signing_in), color = ink.copy(0.7f), fontSize = 13.sp)
                } else if (state.biometricEnabled) {
                    Box(modifier = Modifier.size(48.dp).clip(CircleShape)
                        .background(glassLo)
                        .border(1.dp, glassBd, CircleShape)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }) { launchBiometric() },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Fingerprint, tr(com.minimart.pos.R.string.login_use_biometric), tint = emerald, modifier = Modifier.size(26.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(tr(com.minimart.pos.R.string.login_use_biometric), color = ink.copy(0.7f), fontSize = 13.sp)
                }
            }
        }
    }
}

/**
 * The PIN keypad. It always reads left to right, even in Arabic: a phone keypad has 1 2 3 on the top row everywhere, and
 * mirroring it would put 3 2 1 there. Brushes are built once, and the keys read out as "delete" and "sign in" for TalkBack.
 */
@Composable
private fun LoginKeypad(
    light: Boolean, glassHi: Color, glassLo: Color, glassBd: Color, ink: Color,
    enabled: Boolean, onKey: (String) -> Unit
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓")
    val brushes = remember(light, glassHi, glassLo) {
        mapOf(
            "✓" to Brush.verticalGradient(if (light) listOf(DT.Teal, DT.HeaderMid) else listOf(Color(0xFF2BE08A), Color(0xFF0E8A4E))),
            "⌫" to Brush.verticalGradient(if (light) listOf(Color(0xFFFFE4E4), Color(0xFFFFCFCF)) else listOf(Color(0xFF5A1414), Color(0xFF330A0A))),
            "" to Brush.verticalGradient(listOf(glassHi, glassLo))
        )
    }
    val deleteLabel = tr(com.minimart.pos.R.string.delete)
    val signInLabel = com.minimart.pos.util.Lang.t("Sign in", "دخول")
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            keys.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { key ->
                        val keyBorder = when (key) {
                            "✓" -> if (light) DT.Teal else Color(0xFF6BF5B0)
                            "⌫" -> if (light) Color(0xFFB71C1C) else Color(0xFFE5484D)
                            else -> glassBd
                        }
                        Box(modifier = Modifier.weight(1f).aspectRatio(2.2f).alpha(if (enabled) 1f else 0.45f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(brushes[key] ?: brushes.getValue(""))
                            .border(1.2.dp, keyBorder.copy(0.8f), RoundedCornerShape(16.dp))
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, enabled = enabled,
                                indication = null, interactionSource = remember { MutableInteractionSource() }) {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                onKey(key)
                            }, contentAlignment = Alignment.Center) {
                            when (key) {
                                "⌫" -> Icon(Icons.AutoMirrored.Filled.Backspace, deleteLabel, tint = if (light) Color(0xFFB71C1C) else Color(0xFFFF6B6B), modifier = Modifier.size(28.dp))
                                "✓" -> Icon(Icons.Default.Check, signInLabel, tint = Color.White, modifier = Modifier.size(34.dp))
                                else -> Text(key, color = ink, fontWeight = FontWeight.Bold, fontSize = 26.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}

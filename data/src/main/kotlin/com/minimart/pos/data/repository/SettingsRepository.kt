package com.minimart.pos.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "minimart_settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @com.minimart.pos.di.SecurePrefs private val securePrefs: android.content.SharedPreferences
) {
    companion object {
        val KEY_STORE_NAME       = stringPreferencesKey("store_name")
        val KEY_CURRENCY         = stringPreferencesKey("currency")
        val KEY_TAX_RATE         = floatPreferencesKey("tax_rate")
        val KEY_HIDDEN_ACTIONS    = stringPreferencesKey("hidden_actions")
        val KEY_ACTION_ORDER      = stringPreferencesKey("action_order")
        val KEY_ACTION_COLUMNS    = intPreferencesKey("action_columns")
        val KEY_SIMPLE_CASHIER_HOME = booleanPreferencesKey("simple_cashier_home")
        val KEY_EXPIRY_ALERT_MONTHS = intPreferencesKey("expiry_alert_months")
        val KEY_CASH_DRAWER_ADDRESS = stringPreferencesKey("cash_drawer_address")
        val KEY_CASH_DRAWER_ON_SALE = booleanPreferencesKey("cash_drawer_on_sale")
        val KEY_CASH_DRAWER_PIN = intPreferencesKey("cash_drawer_pin")
        val KEY_BLIND_CLOSE = booleanPreferencesKey("blind_close")
        val KEY_CUSTOMER_DISPLAY = booleanPreferencesKey("customer_display_second_screen")
        val KEY_MPESA_SMS_TRACKING = booleanPreferencesKey("mpesa_sms_tracking")
        val KEY_SETUP_DONE = booleanPreferencesKey("setup_wizard_done")
        val KEY_MPESA_STRICT = booleanPreferencesKey("mpesa_strict")
        val KEY_MPESA_SAFARICOM_ONLY = booleanPreferencesKey("mpesa_safaricom_only")
        val KEY_SYNC_SERVER = booleanPreferencesKey("sync_server_enabled")
        val KEY_HELD_CARTS = stringPreferencesKey("held_carts")
        val KEY_CART_DRAFT = stringPreferencesKey("cart_draft")
        val KEY_BRANCH_ID = stringPreferencesKey("branch_id")
        val KEY_BRANCH_NAME = stringPreferencesKey("branch_name")
        val KEY_ACCENT = stringPreferencesKey("accent")
        val KEY_BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots")
        val KEY_TELEMETRY = booleanPreferencesKey("telemetry_opt_in")
        val KEY_KIOSK = booleanPreferencesKey("kiosk_mode")
        val KEY_DAILY_REPORT = booleanPreferencesKey("daily_report_on")
        val KEY_DAILY_REPORT_HOUR = intPreferencesKey("daily_report_hour")
        val KEY_OWNER_PHONE = stringPreferencesKey("owner_report_phone")
        val KEY_AMOLED = booleanPreferencesKey("theme_amoled")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_HIGH_CONTRAST = booleanPreferencesKey("theme_high_contrast")
        val KEY_PRINTER_ADDRESS     = stringPreferencesKey("printer_address")
        val KEY_PRINTER_NAME     = stringPreferencesKey("printer_name")
        val KEY_PAPER_WIDTH_MM   = intPreferencesKey("paper_width_mm")
        val KEY_RECEIPT_FOOTER   = stringPreferencesKey("receipt_footer")
        val KEY_STORE_ADDRESS    = stringPreferencesKey("store_address")
        val KEY_STORE_PHONE      = stringPreferencesKey("store_phone")
        val KEY_STORE_TAX_PIN    = stringPreferencesKey("store_tax_pin")
        val KEY_RECEIPT_NOTE     = stringPreferencesKey("receipt_note")
        val KEY_DARK_MODE        = booleanPreferencesKey("dark_mode")
        val KEY_LOGGED_IN_USER   = longPreferencesKey("logged_in_user_id")
        val KEY_REQUIRE_PIN      = booleanPreferencesKey("require_pin_on_open")
        val KEY_MPESA_PAYBILL    = stringPreferencesKey("mpesa_paybill")
        val KEY_MPESA_TILL       = stringPreferencesKey("mpesa_till")
        val KEY_MPESA_WITHDRAW   = stringPreferencesKey("mpesa_withdraw_number")
        val KEY_MPESA_NAME       = stringPreferencesKey("mpesa_account_name")
        val KEY_RECEIPT_COUNTER  = intPreferencesKey("receipt_counter")
        // Bug fix: PIN-attempt lockout used to live only in LoginScreen's `remember {}`
        // state, which is wiped on process death — force-closing the app (or the OS
        // killing it under memory pressure, common on budget devices) instantly reset
        // the lockout, making the "3 failed attempts" security feature trivially
        // bypassable. Now persisted via DataStore so it survives app restarts.
        val KEY_FAILED_ATTEMPTS  = intPreferencesKey("failed_pin_attempts")
        val KEY_LOCKOUT_UNTIL    = longPreferencesKey("lockout_until_epoch_ms")
        val KEY_LOCKOUT_ROUNDS   = intPreferencesKey("lockout_rounds")
        val KEY_LOCKOUT_DURATION = longPreferencesKey("lockout_duration_ms")
        val KEY_LOCKOUT_ELAPSED  = longPreferencesKey("lockout_start_elapsed_ms")
        // Bug fix: SyncServer had ZERO authentication — any device on the same WiFi
        // network could read pending sync data or inject arbitrary fabricated entries
        // with no barrier at all. This key holds a per-device, auto-generated shared
        // secret that must be entered on every device being paired for sync.
        val KEY_SYNC_SECRET      = stringPreferencesKey("sync_pairing_secret")
        // Bug fix: biometric login used to resolve whatever username string was typed
        // into the LoginScreen text field with NO verification that the fingerprint/face
        // used actually belonged to that account — any biometric enrolled on a shared
        // device could authenticate as ANY user, including admin by default. This key
        // binds biometric unlock to exactly one specific, explicitly-opted-in user ID.
        val KEY_BIOMETRIC_USER_ID = longPreferencesKey("biometric_bound_user_id")
    }

    val storeName: Flow<String>         = context.dataStore.data.map { it[KEY_STORE_NAME] ?: "My MiniMart" }
    val currency: Flow<String>          = context.dataStore.data.map { it[KEY_CURRENCY] ?: "KES" }
    val taxRate: Flow<Float>            = context.dataStore.data.map { it[KEY_TAX_RATE] ?: 0.16f }
    // expiry alert threshold in months (1, 2, or 3)
    val expiryAlertMonths: Flow<Int> = context.dataStore.data.map { it[KEY_EXPIRY_ALERT_MONTHS] ?: 1 }
    suspend fun setExpiryAlertMonths(months: Int) = context.dataStore.edit { it[KEY_EXPIRY_ALERT_MONTHS] = months }

    // comma-separated list of hidden action ids
    val hiddenActions: Flow<String> = context.dataStore.data.map { it[KEY_HIDDEN_ACTIONS] ?: "" }
    suspend fun setHiddenActions(ids: String) = context.dataStore.edit { it[KEY_HIDDEN_ACTIONS] = ids }

    /** Comma-separated tile ids in the order the owner arranged the Home quick actions. */
    val actionOrder: Flow<String> = context.dataStore.data.map { it[KEY_ACTION_ORDER] ?: "" }
    suspend fun setActionOrder(ids: String) = context.dataStore.edit { it[KEY_ACTION_ORDER] = ids }

    /** How many Home tiles sit side by side: 1 to 4, and 4 until the owner picks otherwise. */
    /** On by default: a cashier's Home shows only the few tiles needed at the till (see HomeTiles). */
    val simpleCashierHome: Flow<Boolean> = context.dataStore.data.map { it[KEY_SIMPLE_CASHIER_HOME] ?: true }
    suspend fun setSimpleCashierHome(v: Boolean) = context.dataStore.edit { it[KEY_SIMPLE_CASHIER_HOME] = v }
    val actionColumns: Flow<Int> = context.dataStore.data.map { (it[KEY_ACTION_COLUMNS] ?: 4).coerceIn(1, 4) }
    suspend fun setActionColumns(n: Int) = context.dataStore.edit { it[KEY_ACTION_COLUMNS] = n.coerceIn(1, 4) }

    val printerAddress: Flow<String?>   = context.dataStore.data.map { it[KEY_PRINTER_ADDRESS] }
    val printerName: Flow<String?>      = context.dataStore.data.map { it[KEY_PRINTER_NAME] }
    /** Receipt paper width: 58 (small printers, the default) or 80 (full-width receipts). */
    val paperWidthMm: Flow<Int>         = context.dataStore.data.map { if ((it[KEY_PAPER_WIDTH_MM] ?: 58) >= 80) 80 else 58 }
    suspend fun setPaperWidthMm(mm: Int) = context.dataStore.edit { it[KEY_PAPER_WIDTH_MM] = if (mm >= 80) 80 else 58 }
    val receiptFooter: Flow<String>     = context.dataStore.data.map { it[KEY_RECEIPT_FOOTER] ?: "Thank you for shopping with us!" }
    val darkMode: Flow<Boolean>         = context.dataStore.data.map { it[KEY_DARK_MODE] ?: false }
    val loggedInUserId: Flow<Long?>     = context.dataStore.data.map { it[KEY_LOGGED_IN_USER] }
    val requirePin: Flow<Boolean>       = context.dataStore.data.map { it[KEY_REQUIRE_PIN] ?: true }
    val mpesaPaybill: Flow<String>      = context.dataStore.data.map { it[KEY_MPESA_PAYBILL] ?: "" }
    val mpesaTill: Flow<String>         = context.dataStore.data.map { it[KEY_MPESA_TILL] ?: "" }
    val mpesaWithdraw: Flow<String>     = context.dataStore.data.map { it[KEY_MPESA_WITHDRAW] ?: "" }
    val mpesaAccountName: Flow<String>  = context.dataStore.data.map { it[KEY_MPESA_NAME] ?: "" }
    val storeAddress: Flow<String> = context.dataStore.data.map { it[KEY_STORE_ADDRESS] ?: "" }
    val storePhone: Flow<String>   = context.dataStore.data.map { it[KEY_STORE_PHONE] ?: "" }
    val storeTaxPin: Flow<String>  = context.dataStore.data.map { it[KEY_STORE_TAX_PIN] ?: "" }
    val receiptNote: Flow<String>  = context.dataStore.data.map { it[KEY_RECEIPT_NOTE] ?: "" }
    val receiptCounter: Flow<Int>       = context.dataStore.data.map { it[KEY_RECEIPT_COUNTER] ?: 0 }

    suspend fun setStoreName(name: String) = context.dataStore.edit { it[KEY_STORE_NAME] = name }
    suspend fun setCurrency(c: String) = context.dataStore.edit { it[KEY_CURRENCY] = c }
    suspend fun setTaxRate(r: Float) = context.dataStore.edit { it[KEY_TAX_RATE] = r }
    suspend fun setPrinterAddress(addr: String, name: String) = context.dataStore.edit {
        it[KEY_PRINTER_ADDRESS] = addr; it[KEY_PRINTER_NAME] = name
    }

    val cashDrawerAddress: Flow<String> = context.dataStore.data.map { it[KEY_CASH_DRAWER_ADDRESS] ?: "" }
    val cashDrawerOnSale:  Flow<Boolean> = context.dataStore.data.map { it[KEY_CASH_DRAWER_ON_SALE] ?: true }
    val mpesaSmsTracking: Flow<Boolean> = context.dataStore.data.map { it[KEY_MPESA_SMS_TRACKING] ?: false }
    suspend fun setMpesaSmsTracking(v: Boolean) = context.dataStore.edit { it[KEY_MPESA_SMS_TRACKING] = v }

    /** True once the first-launch wizard was finished or skipped (never shown again). */
    val setupWizardDone: Flow<Boolean> = context.dataStore.data.map { it[KEY_SETUP_DONE] ?: false }
    suspend fun setSetupWizardDone() = context.dataStore.edit { it[KEY_SETUP_DONE] = true }
    /** Name of the chosen accent colour (TEAL, BLUE, …); the app maps it to a palette. */
    val accent: Flow<String> = context.dataStore.data.map { it[KEY_ACCENT] ?: "TEAL" }
    suspend fun setAccent(name: String) = context.dataStore.edit { it[KEY_ACCENT] = name }

    /** Blocks screenshots and hides the app's preview in the recent-apps list (FLAG_SECURE). */
    val blockScreenshots: Flow<Boolean> = context.dataStore.data.map { it[KEY_BLOCK_SCREENSHOTS] ?: false }
    suspend fun setBlockScreenshots(on: Boolean) = context.dataStore.edit { it[KEY_BLOCK_SCREENSHOTS] = on }

    /** Owner agreed to send crash and speed reports to the developer. Off until they switch it on. */
    val telemetryOptIn: Flow<Boolean> = context.dataStore.data.map { it[KEY_TELEMETRY] ?: false }
    suspend fun setTelemetryOptIn(on: Boolean) = context.dataStore.edit { it[KEY_TELEMETRY] = on }

    /** Till is locked to MiniMart (screen pinning) and the screen stays on, for a counter tablet staff share. */
    val kioskMode: Flow<Boolean> = context.dataStore.data.map { it[KEY_KIOSK] ?: false }
    suspend fun setKioskMode(on: Boolean) = context.dataStore.edit { it[KEY_KIOSK] = on }

    /** The owner's end-of-day summary, posted as a notification at [dailyReportHour] (0-23). Off until the owner turns it on. */
    val dailyReport: Flow<Boolean> = context.dataStore.data.map { it[KEY_DAILY_REPORT] ?: false }
    suspend fun setDailyReport(on: Boolean) = context.dataStore.edit { it[KEY_DAILY_REPORT] = on }
    val dailyReportHour: Flow<Int> = context.dataStore.data.map { (it[KEY_DAILY_REPORT_HOUR] ?: 20).coerceIn(0, 23) }
    suspend fun setDailyReportHour(h: Int) = context.dataStore.edit { it[KEY_DAILY_REPORT_HOUR] = h.coerceIn(0, 23) }
    /** Where the "Send to owner" button on the report sends the text (SMS or WhatsApp). Digits and a leading + only. */
    val ownerReportPhone: Flow<String> = context.dataStore.data.map { it[KEY_OWNER_PHONE] ?: "" }
    suspend fun setOwnerReportPhone(p: String) = context.dataStore.edit { it[KEY_OWNER_PHONE] = p.filterIndexed { i, c -> c.isDigit() || (i == 0 && c == '+') }.take(16) }

    /** "Deep black" backgrounds and the high-contrast option (see Palette.adapt in the app module). */
    val amoled: Flow<Boolean> = context.dataStore.data.map { it[KEY_AMOLED] ?: false }
    suspend fun setAmoled(on: Boolean) = context.dataStore.edit { it[KEY_AMOLED] = on }
    /** "DARK", "LIGHT" or "SYSTEM"; dark until the owner chooses otherwise. */
    val themeMode: Flow<String> = context.dataStore.data.map { it[KEY_THEME_MODE] ?: "DARK" }
    suspend fun setThemeMode(name: String) = context.dataStore.edit { it[KEY_THEME_MODE] = name }
    val highContrast: Flow<Boolean> = context.dataStore.data.map { it[KEY_HIGH_CONTRAST] ?: false }
    suspend fun setHighContrast(on: Boolean) = context.dataStore.edit { it[KEY_HIGH_CONTRAST] = on }
    /** Whether this phone is meant to be the main device; the app restarts the sync server on launch if so. */
    val syncServerEnabled: Flow<Boolean> = context.dataStore.data.map { it[KEY_SYNC_SERVER] ?: false }
    suspend fun setSyncServerEnabled(v: Boolean) = context.dataStore.edit { it[KEY_SYNC_SERVER] = v }

    /** Parked sales as JSON; the format lives in the app module (HeldCarts). */
    val heldCartsJson: Flow<String> = context.dataStore.data.map { it[KEY_HELD_CARTS] ?: "" }
    suspend fun setHeldCartsJson(json: String) = context.dataStore.edit { it[KEY_HELD_CARTS] = json }

    /** The sale being rung right now, saved as it changes so a dead battery does not lose it (see CartRecovery). */
    val cartDraftJson: Flow<String> = context.dataStore.data.map { it[KEY_CART_DRAFT] ?: "" }
    /** This shop's branch name for the summary files; empty means "use the store name". */
    val branchName: Flow<String> = context.dataStore.data.map { it[KEY_BRANCH_NAME] ?: "" }
    suspend fun setBranchName(name: String) = context.dataStore.edit { it[KEY_BRANCH_NAME] = name }

    /** A random code that names this shop in the files it sends, made once and kept. */
    suspend fun branchId(): String {
        context.dataStore.data.first()[KEY_BRANCH_ID]?.let { return it }
        val fresh = java.util.UUID.randomUUID().toString()
        context.dataStore.edit { if (it[KEY_BRANCH_ID] == null) it[KEY_BRANCH_ID] = fresh }
        return context.dataStore.data.first()[KEY_BRANCH_ID] ?: fresh
    }

    suspend fun setCartDraftJson(json: String) = context.dataStore.edit { if (json.isEmpty()) it.remove(KEY_CART_DRAFT) else it[KEY_CART_DRAFT] = json }
    /** When on, an M-Pesa sale needs a code that matches a payment this phone received. */
    val mpesaStrict: Flow<Boolean> = context.dataStore.data.map { it[KEY_MPESA_STRICT] ?: true }
    suspend fun setMpesaStrict(v: Boolean) = context.dataStore.edit { it[KEY_MPESA_STRICT] = v }
    /** Off by default: shops without instant M-Pesa only ever see SMS payments, so this would stop every M-Pesa sale. */
    val mpesaSafaricomOnly: Flow<Boolean> = context.dataStore.data.map { it[KEY_MPESA_SAFARICOM_ONLY] ?: false }
    suspend fun setMpesaSafaricomOnly(v: Boolean) = context.dataStore.edit { it[KEY_MPESA_SAFARICOM_ONLY] = v }
    suspend fun setCashDrawerAddress(addr: String) = context.dataStore.edit { it[KEY_CASH_DRAWER_ADDRESS] = addr }
    suspend fun setCashDrawerOnSale(v: Boolean) = context.dataStore.edit { it[KEY_CASH_DRAWER_ON_SALE] = v }

    /** ESC/POS kick connector pin: 0 = pin 2 (most drawers), 1 = pin 5. */
    val cashDrawerPin: Flow<Int> = context.dataStore.data.map { (it[KEY_CASH_DRAWER_PIN] ?: 0).coerceIn(0, 1) }
    suspend fun setCashDrawerPin(pin: Int) = context.dataStore.edit { it[KEY_CASH_DRAWER_PIN] = pin.coerceIn(0, 1) }

    /** Blind close: the cashier counts the till without seeing the expected amount or the variance. */
    val blindClose: Flow<Boolean> = context.dataStore.data.map { it[KEY_BLIND_CLOSE] ?: true }
    suspend fun setBlindClose(v: Boolean) = context.dataStore.edit { it[KEY_BLIND_CLOSE] = v }

    /** Mirror the live cart on a second (HDMI / dual-screen POS) display when one is attached. */
    val customerDisplayEnabled: Flow<Boolean> = context.dataStore.data.map { it[KEY_CUSTOMER_DISPLAY] ?: false }
    suspend fun setCustomerDisplayEnabled(v: Boolean) = context.dataStore.edit { it[KEY_CUSTOMER_DISPLAY] = v }

    /** How many times the drawer was opened without a sale during a shift (shown on the Z-report). */
    suspend fun noSaleOpens(shiftId: Long): Int =
        context.dataStore.data.first()[intPreferencesKey("no_sale_$shiftId")] ?: 0
    suspend fun recordNoSaleOpen(shiftId: Long) {
        val key = intPreferencesKey("no_sale_$shiftId")
        context.dataStore.edit { it[key] = (it[key] ?: 0) + 1 }
    }
    suspend fun setReceiptFooter(f: String) = context.dataStore.edit { it[KEY_RECEIPT_FOOTER] = f }

    /** The shop details printed at the top of receipts. Each is cleaned and length-limited here, whatever the screen sent. */
    suspend fun setReceiptHeader(address: String, phone: String, taxPin: String, note: String) = context.dataStore.edit {
        it[KEY_STORE_ADDRESS] = com.minimart.pos.util.ReceiptLayout.clean(address)
        it[KEY_STORE_PHONE] = com.minimart.pos.util.ReceiptLayout.clean(phone)
        it[KEY_STORE_TAX_PIN] = com.minimart.pos.util.ReceiptLayout.clean(taxPin)
        it[KEY_RECEIPT_NOTE] = com.minimart.pos.util.ReceiptLayout.clean(note)
    }

    /** Everything the receipt header and tax line need, as one value. */
    val receiptProfile: Flow<com.minimart.pos.util.ReceiptProfile> = kotlinx.coroutines.flow.combine(storeAddress, storePhone, storeTaxPin, receiptNote, taxRate) { a, p, t, n, r ->
        com.minimart.pos.util.ReceiptProfile(a, p, t, n, r * 100.0)
    }
    suspend fun setDarkMode(dark: Boolean) = context.dataStore.edit { it[KEY_DARK_MODE] = dark }
    suspend fun setLoggedInUser(userId: Long?) = context.dataStore.edit {
        if (userId == null) it.remove(KEY_LOGGED_IN_USER) else it[KEY_LOGGED_IN_USER] = userId
    }
    suspend fun setMpesaPaybill(pb: String)    = context.dataStore.edit { it[KEY_MPESA_PAYBILL] = pb }
    suspend fun setMpesaTill(t: String)        = context.dataStore.edit { it[KEY_MPESA_TILL] = t }
    suspend fun setMpesaWithdraw(n: String)    = context.dataStore.edit { it[KEY_MPESA_WITHDRAW] = n }
    suspend fun setMpesaAccountName(n: String) = context.dataStore.edit { it[KEY_MPESA_NAME] = n }
    // DataStore.edit() is itself serialized and exclusive — only one edit block can run
    // at a time per DataStore instance, and the block runs atomically (the value is
    // either written completely or not at all). The var/capture pattern below is the
    // idiomatic DataStore way to read the new value back from an edit block.
    suspend fun incrementReceiptCounter(): Int {
        var newVal = 0
        context.dataStore.edit { prefs ->
            newVal = (prefs[KEY_RECEIPT_COUNTER] ?: 0) + 1
            prefs[KEY_RECEIPT_COUNTER] = newVal
        }
        return newVal
    }

    // ── PIN lockout (persisted — survives process death / force-close) ─────────
    val failedAttempts: Flow<Int>     = context.dataStore.data.map { it[KEY_FAILED_ATTEMPTS] ?: 0 }
    val lockoutUntilMs: Flow<Long>    = context.dataStore.data.map { it[KEY_LOCKOUT_UNTIL] ?: 0L }

    suspend fun recordFailedAttempt(maxAttempts: Int, lockoutDurationMs: Long): Int {
        var newCount = 0
        context.dataStore.edit { prefs ->
            newCount = (prefs[KEY_FAILED_ATTEMPTS] ?: 0) + 1
            prefs[KEY_FAILED_ATTEMPTS] = newCount
            if (newCount >= maxAttempts) {
                // Each lockout in a row doubles (30s, 1m, 2m, 4m ... capped at 15 min). A flat 30s let
                // someone guess a 4-digit PIN at 3 tries per 30s, i.e. all 10,000 in about a day.
                val rounds = prefs[KEY_LOCKOUT_ROUNDS] ?: 0
                val duration = (lockoutDurationMs * (1L shl rounds.coerceIn(0, 5))).coerceAtMost(15 * 60_000L)
                prefs[KEY_LOCKOUT_UNTIL] = System.currentTimeMillis() + duration
                prefs[KEY_LOCKOUT_DURATION] = duration
                prefs[KEY_LOCKOUT_ELAPSED] = android.os.SystemClock.elapsedRealtime()
                prefs[KEY_LOCKOUT_ROUNDS] = rounds + 1
            }
        }
        return newCount
    }

    /** Milliseconds of lockout left. Uses the since-boot clock so changing the phone's date cannot shorten it (see LockoutClock). */
    suspend fun lockoutRemainingMs(): Long {
        val p = context.dataStore.data.first()
        return com.minimart.pos.util.LockoutClock.remainingMs(
            p[KEY_LOCKOUT_UNTIL] ?: 0L, p[KEY_LOCKOUT_DURATION] ?: 0L, p[KEY_LOCKOUT_ELAPSED] ?: -1L,
            System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime())
    }

    /** A correct PIN: forgive the escalation too, not just the current attempt count. */
    suspend fun resetLockoutHistory() {
        context.dataStore.edit { prefs ->
            prefs[KEY_FAILED_ATTEMPTS] = 0
            prefs[KEY_LOCKOUT_UNTIL] = 0L
            prefs[KEY_LOCKOUT_ROUNDS] = 0
        }
    }

    suspend fun clearLockout() {
        context.dataStore.edit { prefs ->
            prefs[KEY_FAILED_ATTEMPTS] = 0
            prefs[KEY_LOCKOUT_UNTIL] = 0L
        }
    }

    // ── Sync pairing secret ─────────────────────────────────────────────────────
    /** Returns this device's sync secret, generating one on first use. Shown to the
     * owner when enabling "Act as Sync Server" so it can be typed into other devices.
     *
     * Bug fix: this was previously stored as plaintext in Preferences DataStore —
     * despite SyncServer's auth check being hardened with rate limiting and
     * constant-time comparison in an earlier round, the secret itself sat in an
     * unencrypted file readable via a rooted device, adb backup extraction, or app-data
     * access. Preferences DataStore has no first-party encrypted variant, so this now
     * stores the secret in a dedicated EncryptedSharedPreferences file instead (see
     * DatabaseModule.provideSecurePreferences — Android-Keystore-backed AES-256-GCM).
     * The one-time migration below moves any already-generated plaintext secret from
     * the old DataStore location into the new encrypted store on first read, so a
     * device that's already been paired with another one keeps the SAME secret rather
     * than generating a fresh one that no longer matches what the other device
     * remembers (which would silently break sync until manually re-paired). */
    private val securePrefsKeySecret = "sync_pairing_secret"

    /** Replaces the pairing code (for example to upgrade an old 6-digit one). Tills must then enter the new code. */
    /** The stored code, or null when there is none or it is not strong (nothing is generated). */
    fun currentSyncSecretIsStrong(): Boolean =
        com.minimart.pos.util.PairingCode.isStrong(securePrefs.getString(securePrefsKeySecret, null).orEmpty())

    fun rotateSyncSecret(): String {
        val fresh = com.minimart.pos.util.PairingCode.generate()
        securePrefs.edit().putString(securePrefsKeySecret, fresh).apply()
        return fresh
    }

    suspend fun getOrCreateSyncSecret(): String {
        // Already migrated (or freshly generated straight into the encrypted store) —
        // fast path, no DataStore touch needed.
        // Only a strong code is ever used; a short or guessable one left by an old version is replaced.
        securePrefs.getString(securePrefsKeySecret, null)?.let {
            if (com.minimart.pos.util.PairingCode.isStrong(it)) return it
            if (it.isNotBlank()) return rotateSyncSecret()
        }

        // Migration: an existing plaintext secret from before this fix — move it into
        // the encrypted store, then clear the plaintext copy, preserving the exact
        // same value so already-paired devices don't break.
        val legacyPlaintext = context.dataStore.data.map { it[KEY_SYNC_SECRET] }.first()
        if (!legacyPlaintext.isNullOrBlank() && com.minimart.pos.util.PairingCode.isStrong(legacyPlaintext)) {
            securePrefs.edit().putString(securePrefsKeySecret, legacyPlaintext).apply()
            context.dataStore.edit { it.remove(KEY_SYNC_SECRET) }
            return legacyPlaintext
        }
        if (!legacyPlaintext.isNullOrBlank()) context.dataStore.edit { it.remove(KEY_SYNC_SECRET) }

        // Fresh generation. 6-digit numeric code: easy to read off one screen and type
        // on another, while still being far too large to brute-force over a handful of
        // LAN requests (also now rate-limited server-side regardless).
        val generated = com.minimart.pos.util.PairingCode.generate()
        securePrefs.edit().putString(securePrefsKeySecret, generated).apply()
        return generated
    }

    // ── Biometric login binding ─────────────────────────────────────────────────
    /** The exact user ID biometric unlock is allowed to log in as, or null if no one
     * has opted in. Deliberately NOT resolved from a typed username — see KEY_BIOMETRIC_USER_ID. */
    val biometricUserId: Flow<Long?> = context.dataStore.data.map { it[KEY_BIOMETRIC_USER_ID] }

    /** Bind biometric unlock to this user. Caller MUST have already verified the
     * user's PIN in this same session before calling this — biometric opt-in itself
     * must never be reachable without proving you know the account's PIN first. */
    suspend fun setBiometricUser(userId: Long) {
        context.dataStore.edit { it[KEY_BIOMETRIC_USER_ID] = userId }
    }

    suspend fun clearBiometricUser() {
        context.dataStore.edit { it.remove(KEY_BIOMETRIC_USER_ID) }
    }

    // ── Daraja (M-Pesa STK Push) credentials ──────────────────────────────────
    // Stored in KeystorePrefs (Keystore-backed AES-256-GCM), not
    // DataStore, because these are live API credentials — Consumer Secret and
    // Passkey in particular — that must never appear in a plaintext file, even
    // one scoped to this app's private data directory.
    private object DarajaKeys {
        const val CONSUMER_KEY    = "daraja_consumer_key"
        const val CONSUMER_SECRET = "daraja_consumer_secret"
        const val PASSKEY         = "daraja_passkey"
        const val SHORTCODE       = "daraja_shortcode"
        const val SANDBOX         = "daraja_sandbox"
        const val CALLBACK        = "daraja_callback_url"
    }

    data class DarajaConfig(
        val consumerKey: String    = "",
        val consumerSecret: String = "",
        val passkey: String        = "",
        val shortcode: String      = "",
        val sandbox: Boolean       = true,
        val callbackUrl: String    = ""
    ) {
        /** Never prints the secrets, so a stray log line or crash report cannot leak them. */
        override fun toString() = "DarajaConfig(shortcode=$shortcode, sandbox=$sandbox, key=***, secret=***, passkey=***)"
        val isConfigured: Boolean get() =
            consumerKey.isNotBlank() && consumerSecret.isNotBlank() &&
            passkey.isNotBlank() && shortcode.isNotBlank()
    }

    /** False when the phone's Keystore could not be used, so credentials can only be held in memory. */
    val secureStorageAvailable: Boolean get() = securePrefs !is com.minimart.pos.data.security.InMemoryPrefs

    fun getDarajaConfig(): DarajaConfig = try {
        DarajaConfig(
            consumerKey    = securePrefs.getString(DarajaKeys.CONSUMER_KEY, "") ?: "",
            consumerSecret = securePrefs.getString(DarajaKeys.CONSUMER_SECRET, "") ?: "",
            passkey        = securePrefs.getString(DarajaKeys.PASSKEY, "") ?: "",
            shortcode      = securePrefs.getString(DarajaKeys.SHORTCODE, "") ?: "",
            sandbox        = securePrefs.getBoolean(DarajaKeys.SANDBOX, true),
            callbackUrl    = securePrefs.getString(DarajaKeys.CALLBACK, "") ?: ""
        )
    } catch (_: Exception) {
        DarajaConfig()   // an unreadable store counts as "not set up" instead of crashing checkout
    }

    /** Whether a secret is already saved, so the screen can say so without ever loading the secret into the UI. */
    fun darajaSecretsSaved(): Pair<Boolean, Boolean> = getDarajaConfig().let { it.consumerSecret.isNotBlank() to it.passkey.isNotBlank() }

    /** Result of [saveDarajaConfig]. */
    enum class DarajaSave { SAVED, NO_SECURE_STORAGE, FAILED }

    /**
     * Saves the credentials. A blank [DarajaConfig.consumerSecret] or [DarajaConfig.passkey] keeps the stored one
     * (the screen never shows saved secrets, so blank means "unchanged"). Refuses to save at all when the
     * phone cannot encrypt them.
     */
    fun saveDarajaConfig(cfg: DarajaConfig): DarajaSave {
        if (!secureStorageAvailable) return DarajaSave.NO_SECURE_STORAGE
        val current = getDarajaConfig()
        val ok = try {
            securePrefs.edit()
                .putString(DarajaKeys.CONSUMER_KEY,    cfg.consumerKey)
                .putString(DarajaKeys.CONSUMER_SECRET, cfg.consumerSecret.ifBlank { current.consumerSecret })
                .putString(DarajaKeys.PASSKEY,         cfg.passkey.ifBlank { current.passkey })
                .putString(DarajaKeys.SHORTCODE,       cfg.shortcode)
                .putBoolean(DarajaKeys.SANDBOX,        cfg.sandbox)
                .putString(DarajaKeys.CALLBACK,        cfg.callbackUrl.trim())
                .commit()
        } catch (_: Exception) { false }
        return if (ok) DarajaSave.SAVED else DarajaSave.FAILED
    }
}

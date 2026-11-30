package com.minimart.pos.printer

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.annotation.SuppressLint
import android.util.Log
import com.minimart.pos.util.hasBluetoothConnectPermission
import com.minimart.pos.data.entity.CartItem
import com.minimart.pos.data.entity.PaymentMethod
import com.minimart.pos.data.entity.Sale
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject
import javax.inject.Singleton

// ─── ESC/POS command constants ────────────────────────────────────────────────
object EscPos {
    val INIT            = byteArrayOf(0x1B, 0x40)
    val NEWLINE         = byteArrayOf(0x0A)
    val CUT             = byteArrayOf(0x1D, 0x56, 0x41, 0x05)
    val BOLD_ON         = byteArrayOf(0x1B, 0x45, 0x01)
    val BOLD_OFF        = byteArrayOf(0x1B, 0x45, 0x00)
    val ALIGN_LEFT      = byteArrayOf(0x1B, 0x61, 0x00)
    val ALIGN_CENTER    = byteArrayOf(0x1B, 0x61, 0x01)
    val ALIGN_RIGHT     = byteArrayOf(0x1B, 0x61, 0x02)
    val FONT_NORMAL     = byteArrayOf(0x1B, 0x21, 0x00)
    val FONT_LARGE      = byteArrayOf(0x1B, 0x21, 0x30)   // double width + height
    val FONT_MEDIUM     = byteArrayOf(0x1B, 0x21, 0x10)   // double height
    val UNDERLINE_ON    = byteArrayOf(0x1B, 0x2D, 0x01)
    val UNDERLINE_OFF   = byteArrayOf(0x1B, 0x2D, 0x00)
    val DRAWER_KICK     = byteArrayOf(0x1B, 0x70, 0x00, 0x19, 0xFA.toByte()) // cash drawer
    /** Characters per line: 32 on 58mm paper, 48 on 80mm. Set from the Paper width setting. */
    @Volatile var lineChars = 32
    fun charsForPaper(widthMm: Int) = if (widthMm >= 80) 48 else 32

    fun text(s: String) = PrinterText.ascii(s).toByteArray(Charsets.US_ASCII)
    fun divider(char: Char = '-') = text(char.toString().repeat(lineChars)) + NEWLINE
}

/** One product's barcode label job. */
data class LabelSpec(val name: String, val barcode: String, val price: Double, val copies: Int)

sealed class PrintResult {
    object Success : PrintResult()
    data class Error(val message: String) : PrintResult()
}

@Singleton
class ThermalPrinter @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "ThermalPrinter"
        private const val MAX_LABELS_PER_JOB = 300
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private val SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    private var socket: BluetoothSocket? = null
    private var outputStream: OutputStream? = null
    private var connectedAddress: String? = null
    /** The last printer that connected, kept after a drop so one automatic reconnect is possible. */
    private var lastAddress: String? = null

    private val historyPrefs by lazy { context.getSharedPreferences("printer_history", Context.MODE_PRIVATE) }

    /** When the printer last worked and when it recently failed (see [com.minimart.pos.util.PrinterHistory]). */
    fun history(): com.minimart.pos.util.PrinterRecord =
        try { com.minimart.pos.util.PrinterHistory.decode(historyPrefs.getString("record", null)) } catch (_: Exception) { com.minimart.pos.util.PrinterRecord() }

    private fun note(ok: Boolean) {
        try {
            val now = System.currentTimeMillis(); val r = history()
            val next = if (ok) com.minimart.pos.util.PrinterHistory.onSuccess(r, now) else com.minimart.pos.util.PrinterHistory.onFailure(r, now)
            historyPrefs.edit().putString("record", com.minimart.pos.util.PrinterHistory.encode(next)).apply()
        } catch (_: Exception) { /* a note about printing must never break printing */ }
    }

    // ── Connection ────────────────────────────────────────────────────────────

    @SuppressLint("MissingPermission") // guarded by hasBluetoothConnectPermission() below
    suspend fun connect(address: String): PrintResult = withContext(Dispatchers.IO) {
        if (!context.hasBluetoothConnectPermission()) {
            return@withContext PrintResult.Error("Bluetooth permission not granted. Allow it in the phone's app settings.")
        }
        try {
            disconnect()
            val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            val adapter = bluetoothManager.adapter
                ?: return@withContext PrintResult.Error("Bluetooth not available")

            val device: BluetoothDevice = adapter.getRemoteDevice(address)
            adapter.cancelDiscovery()
            // Many cheap printers only accept the "insecure" kind of link and some phones refuse the secure one, so if the
            // first attempt fails the second kind is tried before giving up. Each attempt is cut off after 10 s: Android's
            // own connect can hang for a long time on a printer that is off or out of range, and the till would freeze.
            val s = try { openAndConnect(device, insecure = false) }
                    catch (e: Exception) { Log.w(TAG, "Secure link failed, trying the other kind", e); openAndConnect(device, insecure = true) }
            socket = s
            outputStream = s.outputStream
            connectedAddress = address
            lastAddress = address
            Log.d(TAG, "Connected to $address")
            PrintResult.Success
        } catch (e: Exception) {
            Log.e(TAG, "Connection failed", e)
            PrintResult.Error("Could not connect to the printer. Make sure it is switched on, paired in the phone's Bluetooth settings and close by, then try again.")
        }
    }

    /** Opens one Bluetooth link; closes it again if it does not connect within [CONNECT_TIMEOUT_MS]. */
    @SuppressLint("MissingPermission") // only called after hasBluetoothConnectPermission() in connect()
    private suspend fun openAndConnect(device: BluetoothDevice, insecure: Boolean): BluetoothSocket = kotlinx.coroutines.coroutineScope {
        val s = if (insecure) device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) else device.createRfcommSocketToServiceRecord(SPP_UUID)
        // Closing the socket is the only way to interrupt a blocked connect(); it then throws.
        val watchdog = launch { kotlinx.coroutines.delay(CONNECT_TIMEOUT_MS); runCatching { s.close() } }
        try { s.connect(); s } catch (e: Exception) { runCatching { s.close() }; throw e } finally { watchdog.cancel() }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        try {
            outputStream?.close()
            socket?.close()
        } catch (_: Exception) {}
        socket = null
        outputStream = null
        connectedAddress = null
    }

    val isConnected: Boolean get() = socket?.isConnected == true

    /** Send raw bytes — used by CashDrawerManager for ESC/POS drawer kick */
    suspend fun sendRaw(bytes: ByteArray): PrintResult = withContext(Dispatchers.IO) {
        try { write(bytes); PrintResult.Success }
        catch (e: Exception) { PrintResult.Error(com.minimart.pos.util.ErrorAdvice.explain(e, "Sending to the printer")) }
    }

    // ── Low-level write ───────────────────────────────────────────────────────

    private suspend fun write(vararg chunks: ByteArray) = withContext(Dispatchers.IO) {
        val os = outputStream ?: throw IllegalStateException("Printer not connected")
        chunks.forEach { os.write(it) }
        os.flush()
    }

    // ── High-level receipt printing ────────────────────────────────────────────

    suspend fun printReceipt(
        storeName: String,
        sale: Sale,
        items: List<CartItem>,
        currency: String,
        footerMessage: String,
        cashierName: String,
        mpesaPaybill: String = "",
        profile: com.minimart.pos.util.ReceiptProfile = com.minimart.pos.util.ReceiptProfile()
    ): PrintResult {
        if (!isConnected) return PrintResult.Error("Printer not connected")
        return try {
            val df = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
            val dateStr = df.format(Date(sale.createdAt))

            write(EscPos.INIT)

            // ── Header ──
            write(EscPos.ALIGN_CENTER, EscPos.BOLD_ON, EscPos.FONT_LARGE)
            write(EscPos.text(storeName.uppercase()), EscPos.NEWLINE)
            write(EscPos.FONT_NORMAL, EscPos.BOLD_OFF)
            for (line in com.minimart.pos.util.ReceiptLayout.headerLines(profile)) write(EscPos.text(line), EscPos.NEWLINE)
            write(EscPos.text("SALES RECEIPT"), EscPos.NEWLINE)
            write(EscPos.text(dateStr), EscPos.NEWLINE)
            write(EscPos.text("Receipt: ${sale.receiptNumber}"), EscPos.NEWLINE)
            write(EscPos.text("Cashier: $cashierName"), EscPos.NEWLINE)
            write(EscPos.divider())

            // ── Items ──
            write(EscPos.ALIGN_LEFT)
            items.forEach { item ->
                // Weighed items: product.price holds the line total (see CartViewModel
                // .addWeighedItem), so print the weight and the per-kg rate instead of "x1".
                val weighed  = item.product.isWeighed && item.weightKg > 0
                val qtyCol   = (if (weighed) String.format(java.util.Locale.US, "%.2fkg", item.weightKg) else "x${item.quantity}").padStart(7)
                val totalCol = formatMoney(item.lineTotal, currency).padStart(10)
                write(EscPos.text("${item.product.name.take(15).padEnd(15)}$qtyCol$totalCol"), EscPos.NEWLINE)
                val unitPrice = if (weighed) "  @ ${formatMoney(item.product.pricePerKg, currency)}/kg"
                                else "  @ ${formatMoney(item.product.price, currency)}/unit"
                write(EscPos.text(unitPrice), EscPos.NEWLINE)
            }
            write(EscPos.divider())

            // ── Totals ──
            write(EscPos.ALIGN_RIGHT)
            if (sale.discountAmount > 0) {
                write(EscPos.text(padLR("Subtotal:", formatMoney(sale.subtotal, currency))), EscPos.NEWLINE)
                write(EscPos.text(padLR("Discount:", "-${formatMoney(sale.discountAmount, currency)}")), EscPos.NEWLINE)
            }
            if (sale.taxAmount > 0) {
                write(EscPos.text(padLR("Tax (${com.minimart.pos.util.ReceiptLayout.vatLabel(profile.vatRatePercent)}):", formatMoney(sale.taxAmount, currency))), EscPos.NEWLINE)
            }
            write(EscPos.BOLD_ON, EscPos.FONT_MEDIUM)
            write(EscPos.text(padLR("TOTAL:", formatMoney(sale.totalAmount, currency))), EscPos.NEWLINE)
            write(EscPos.FONT_NORMAL, EscPos.BOLD_OFF)
            write(EscPos.divider())

            // ── Payment ──
            write(EscPos.ALIGN_LEFT)
            write(EscPos.text(padLR("Payment:", sale.paymentMethod.name)), EscPos.NEWLINE)
            val mpesaRef = sale.mpesaRef   // local copy: smart cast isn't allowed on a property from another module
            if (sale.paymentMethod == PaymentMethod.MPESA && mpesaRef != null) {
                write(EscPos.text(padLR("M-Pesa Ref:", mpesaRef)), EscPos.NEWLINE)
            }
            if (sale.paymentMethod == PaymentMethod.CASH) {
                write(EscPos.text(padLR("Cash Paid:", formatMoney(sale.amountPaid, currency))), EscPos.NEWLINE)
                write(EscPos.text(padLR("Change:", formatMoney(sale.changeGiven, currency))), EscPos.NEWLINE)
            }
            if (mpesaPaybill.isNotBlank() && sale.paymentMethod != PaymentMethod.MPESA) {
                write(EscPos.NEWLINE)
                write(EscPos.ALIGN_CENTER)
                write(EscPos.text("M-Pesa Paybill: $mpesaPaybill"), EscPos.NEWLINE)
            }

            // ── Footer ──
            write(EscPos.divider('='))
            write(EscPos.ALIGN_CENTER)
            write(EscPos.text(footerMessage), EscPos.NEWLINE)
            write(EscPos.NEWLINE, EscPos.NEWLINE, EscPos.NEWLINE)

            // ── Cut ──
            write(EscPos.CUT)

            PrintResult.Success
        } catch (e: Exception) {
            Log.e(TAG, "Print failed", e)
            PrintResult.Error(com.minimart.pos.util.ErrorAdvice.explainDevice(e, "Printing", "printer"))
        }
    }

    /** Print a simple low-stock alert list */
    suspend fun printLowStockReport(
        storeName: String,
        items: List<Pair<String, Int>>,  // name to stock
        currency: String
    ): PrintResult {
        if (!isConnected) return PrintResult.Error("Printer not connected")
        return try {
            write(EscPos.INIT, EscPos.ALIGN_CENTER, EscPos.BOLD_ON)
            write(EscPos.text(storeName), EscPos.NEWLINE)
            write(EscPos.text("LOW STOCK REPORT"), EscPos.NEWLINE)
            write(EscPos.text(SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())), EscPos.NEWLINE)
            write(EscPos.BOLD_OFF, EscPos.divider(), EscPos.ALIGN_LEFT)
            items.forEach { (name, stock) ->
                write(EscPos.text(name.take(22).padEnd(22) + "Qty: $stock".padStart(10)), EscPos.NEWLINE)
            }
            write(EscPos.divider(), EscPos.NEWLINE, EscPos.NEWLINE, EscPos.CUT)
            PrintResult.Success
        } catch (e: Exception) {
            PrintResult.Error(com.minimart.pos.util.ErrorAdvice.explainDevice(e, "Printing", "printer"))
        }
    }

    /** Prints already laid-out monospace text (32 columns) and cuts — used for the Z-report. */
    suspend fun printPlainText(text: String): PrintResult {
        var r = tryPlainText(text)
        // A printer that went to sleep or drifted out of range often works on a second try: reconnect once.
        val again = lastAddress   // read once: it can change while we wait for the connection
        if (r is PrintResult.Error && again != null && connect(again) is PrintResult.Success) r = tryPlainText(text)
        note(r is PrintResult.Success)
        return r
    }

    private suspend fun tryPlainText(text: String): PrintResult {
        if (!isConnected) return PrintResult.Error("Printer not connected")
        return try {
            write(EscPos.INIT, EscPos.ALIGN_LEFT, EscPos.text(text), EscPos.NEWLINE, EscPos.NEWLINE, EscPos.NEWLINE, EscPos.CUT)
            PrintResult.Success
        } catch (e: Exception) {
            PrintResult.Error(com.minimart.pos.util.ErrorAdvice.explainDevice(e, "Printing", "printer"))
        }
    }

    /**
     * Prints barcode labels with the printer's built-in barcode generator (EAN-13 when the code is
     * a valid 13-digit EAN, otherwise Code 128). Returns an error naming any products skipped because
     * their code cannot be encoded.
     */
    suspend fun printLabels(labels: List<LabelSpec>, showPrice: Boolean, currency: String): PrintResult {
        if (!isConnected) return PrintResult.Error("Printer not connected")
        return try {
            var printed = 0
            val skipped = mutableListOf<String>()
            write(EscPos.INIT)
            for (l in labels) {
                val code = barcodeCommand(l.barcode)
                if (code == null) { skipped += l.name; continue }
                repeat(l.copies.coerceIn(1, 99)) {
                    if (printed >= MAX_LABELS_PER_JOB) return@repeat
                    write(EscPos.ALIGN_CENTER, EscPos.BOLD_ON, EscPos.text(l.name.take(EscPos.lineChars)), EscPos.NEWLINE, EscPos.BOLD_OFF)
                    if (showPrice) write(EscPos.FONT_MEDIUM, EscPos.text(formatMoney(l.price, currency)), EscPos.NEWLINE, EscPos.FONT_NORMAL)
                    write(
                        byteArrayOf(0x1D, 0x68, 70),   // barcode height
                        byteArrayOf(0x1D, 0x77, 2),    // module width
                        byteArrayOf(0x1D, 0x48, 2),    // human-readable digits below
                        byteArrayOf(0x1D, 0x66, 0),    // HRI font A
                        code, EscPos.NEWLINE, EscPos.NEWLINE
                    )
                    printed++
                }
            }
            write(EscPos.NEWLINE, EscPos.CUT)
            when {
                printed == 0 -> PrintResult.Error("Nothing printed: no printable barcodes")
                skipped.isNotEmpty() -> PrintResult.Error("Printed $printed. Skipped (bad barcode): ${skipped.take(3).joinToString()}")
                else -> PrintResult.Success
            }
        } catch (e: Exception) {
            PrintResult.Error(com.minimart.pos.util.ErrorAdvice.explainDevice(e, "Printing", "printer"))
        }
    }

    private fun barcodeCommand(raw: String): ByteArray? {
        val c = raw.trim()
        if (c.isEmpty()) return null
        if (c.length == 13 && c.all { it in '0'..'9' } && ean13Valid(c))
            return byteArrayOf(0x1D, 0x6B, 67, 13) + c.toByteArray(Charsets.US_ASCII)
        if (c.length > 40 || c.any { it.code !in 32..126 }) return null
        val data = "{B$c".toByteArray(Charsets.US_ASCII)   // Code 128, subset B
        return byteArrayOf(0x1D, 0x6B, 73, data.size.toByte()) + data
    }

    private fun ean13Valid(c: String): Boolean {
        val sum = (0 until 12).sumOf { (c[it] - '0') * if (it % 2 == 0) 1 else 3 }
        return (10 - sum % 10) % 10 == c[12] - '0'
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun formatMoney(amount: Double, currency: String) =
        "$currency ${String.format(java.util.Locale.US, "%.2f", amount)}"

    private fun padLR(left: String, right: String): String {
        val total = EscPos.lineChars
        val padding = total - left.length - right.length
        return if (padding > 0) left + " ".repeat(padding) + right
        else left.take(total - right.length - 1) + " " + right
    }

    /** Paired printers. Without the BLUETOOTH_CONNECT permission (Android 12+) Android throws
     *  SecurityException from bondedDevices and from device.name, which used to crash the app. */
    fun getPairedPrinters(context: Context): List<BluetoothDevice> = try {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        bm?.adapter?.bondedDevices?.filter { device ->
            device.name?.contains("printer", ignoreCase = true) == true ||
            device.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.IMAGING
        } ?: emptyList()
    } catch (_: SecurityException) {
        emptyList()
    }
}

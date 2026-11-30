package com.minimart.pos.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.repository.ImportPreview
import com.minimart.pos.data.repository.ProductImportRepository
import com.minimart.pos.util.AuditEvent
import com.minimart.pos.util.AuditLogger
import com.minimart.pos.util.ErrorAdvice
import com.minimart.pos.util.Lang
import com.minimart.pos.util.ProductCsv
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class ProductImportState(
    val busy: Boolean = false, val preview: ImportPreview? = null, val message: String? = null, val error: Boolean = false,
    /** A file ready to share (export or template). */
    val file: File? = null
)

/** Product CSV import and export. Nothing is saved until the preview has been checked and confirmed. */
@HiltViewModel
class ProductImportViewModel @Inject constructor(
    private val repo: ProductImportRepository,
    private val audit: AuditLogger
) : ViewModel() {
    private val _state = MutableStateFlow(ProductImportState())
    val state: StateFlow<ProductImportState> = _state.asStateFlow()
    private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    fun clearFile() { _state.value = _state.value.copy(file = null) }
    private fun fail(doing: String, e: Throwable) { _state.value = _state.value.copy(busy = false, message = ErrorAdvice.explain(e, doing), error = true) }

    /** [read] returns the file's text, or null if it could not be read or was too big. */
    fun load(read: suspend () -> String?) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, message = null, preview = null)
            try {
                val text = withContext(Dispatchers.IO) { read() }
                if (text == null) { _state.value = _state.value.copy(busy = false, message = Lang.t("That file could not be read, or it is bigger than 2 MB.", "تعذرت قراءة الملف أو أنه أكبر من 2 ميغابايت."), error = true); return@launch }
                _state.value = _state.value.copy(busy = false, preview = repo.preview(text))
            } catch (e: Exception) { fail(Lang.t("reading the file", "قراءة الملف"), e) }
        }
    }

    fun cancelPreview() { _state.value = _state.value.copy(preview = null) }

    fun confirm(actor: String) {
        val p = _state.value.preview ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            try {
                val out = repo.apply(p)
                runCatching { audit.log(AuditEvent.PRODUCT_CREATED, actor, "CSV import: ${out.created} created, ${out.updated} updated") }
                _state.value = ProductImportState(message = Lang.t("Done: ${out.created} products added, ${out.updated} updated.", "تم: أُضيف ${out.created} منتجًا وحُدّث ${out.updated}."))
            } catch (e: Exception) { fail(Lang.t("importing products", "استيراد المنتجات"), e) }
        }
    }

    private fun writeFile(context: Context, name: String, csv: String): File {
        val dir = File(context.filesDir, "archives/exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return File(dir, "${name}_$stamp.csv").also { it.writeBytes(BOM + csv.toByteArray(Charsets.UTF_8)) }
    }

    fun exportAll(context: Context) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, message = null)
            try {
                val lines = repo.exportLines()
                val f = withContext(Dispatchers.IO) { writeFile(context, "products", ProductCsv.export(lines)) }
                _state.value = _state.value.copy(busy = false, file = f, message = Lang.t("${lines.size} products exported.", "تم تصدير ${lines.size} منتجًا."), error = false)
            } catch (e: Exception) { fail(Lang.t("exporting products", "تصدير المنتجات"), e) }
        }
    }

    fun template(context: Context) {
        viewModelScope.launch {
            try {
                val f = withContext(Dispatchers.IO) { writeFile(context, "product_template", ProductCsv.template()) }
                _state.value = _state.value.copy(file = f, message = null)
            } catch (e: Exception) { fail(Lang.t("making the template", "إنشاء القالب"), e) }
        }
    }
}

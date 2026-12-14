package com.minimart.pos.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.repository.BranchRepository
import com.minimart.pos.data.repository.SettingsRepository
import com.minimart.pos.util.BranchFile
import com.minimart.pos.util.BranchReport
import com.minimart.pos.util.BranchTotals
import com.minimart.pos.util.ErrorAdvice
import com.minimart.pos.util.Lang
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject

data class BranchRowUi(val totals: BranchTotals, val isThisShop: Boolean, val daysBehind: Int?)

data class BranchUi(
    val loading: Boolean = true, val currency: String = "KES", val daysBack: Int = 7,
    val thisShop: String = "", val rows: List<BranchRowUi> = emptyList(), val overall: BranchTotals? = null,
    val message: String? = null, val error: String? = null
)

/** Branch summaries: send this shop's file, read the other branches' files, and show every shop side by side. */
@HiltViewModel
class BranchViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: BranchRepository,
    private val settings: SettingsRepository
) : ViewModel() {
    private val _ui = MutableStateFlow(BranchUi())
    val ui: StateFlow<BranchUi> = _ui.asStateFlow()

    init { load() }

    fun load(daysBack: Int = _ui.value.daysBack) {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, daysBack = daysBack, error = null) }
            try {
                val own = repo.ownBranchId()
                val totals = repo.report(daysBack)
                val today = LocalDate.now()
                val rows = totals.map { BranchRowUi(it, it.branchId == own, BranchReport.daysBehind(it.lastDay, today)) }
                _ui.update { it.copy(loading = false, currency = settings.currency.first(), thisShop = repo.branchName(), rows = rows, overall = BranchReport.overall(totals)) }
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = ErrorAdvice.explain(e, Lang.t("loading the branch report", "تحميل تقرير الفروع"))) }
            }
        }
    }

    fun saveName(name: String) {
        viewModelScope.launch {
            settings.setBranchName(BranchFile.cleanName(name))
            _ui.update { it.copy(message = Lang.t("Branch name saved.", "تم حفظ اسم الفرع.")) }
            load()
        }
    }

    /** Writes this shop's summary to a file under the folder the app already shares from, and hands it back to be sent. */
    fun makeOwnFile(onReady: (File) -> Unit) {
        viewModelScope.launch {
            try {
                val text = repo.ownFile()
                val file = withContext(Dispatchers.IO) {
                    val dir = File(context.filesDir, "archives/exports").apply { mkdirs() }
                    val safe = repo.branchName().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(30).ifEmpty { "shop" }
                    File(dir, "branch_${safe}_${LocalDate.now()}.txt").also { it.writeText(text, Charsets.UTF_8) }
                }
                onReady(file)
            } catch (e: Exception) {
                _ui.update { it.copy(error = ErrorAdvice.explain(e, Lang.t("preparing this shop's summary", "تجهيز ملخص هذا المتجر"))) }
            }
        }
    }

    fun importFile(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { s ->
                        // Read a little over the limit so an oversized file is refused, not silently cut and half-read.
                        val buf = ByteArray(200_001); var n = 0
                        while (n < buf.size) { val r = s.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                        String(buf, 0, n, Charsets.UTF_8)
                    }
                } ?: ""
                val msg = when (val r = repo.import(text)) {
                    is BranchRepository.ImportResult.Done -> Lang.t("Added ${r.name}: ${r.days} days.", "تمت إضافة ${r.name}: ${r.days} يومًا.")
                    is BranchRepository.ImportResult.Failed -> r.why
                }
                _ui.update { it.copy(message = msg) }
                load()
            } catch (e: Exception) {
                _ui.update { it.copy(error = ErrorAdvice.explain(e, Lang.t("reading the branch file", "قراءة ملف الفرع"))) }
            }
        }
    }

    fun remove(branchId: String) { viewModelScope.launch { repo.remove(branchId); load() } }
}

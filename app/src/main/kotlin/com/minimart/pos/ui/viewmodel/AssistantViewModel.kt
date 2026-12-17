package com.minimart.pos.ui.viewmodel

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.ai.AssistantModelStore
import com.minimart.pos.ai.LiteRtAnswerer
import com.minimart.pos.data.repository.AssistantFactsRepository
import com.minimart.pos.util.AnswerGuard
import com.minimart.pos.util.AssistantPrompt
import com.minimart.pos.util.FactPicker
import com.minimart.pos.util.AssistantReadiness
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

data class AssistantUi(
    val modelMb: Long = 0,
    val blocker: String? = null,
    val busy: Boolean = false,
    /** The question being worked on right now, shown while the assistant thinks. */
    val pending: String? = null,
    /** Newest first; kept only while the screen is open. */
    val turns: List<AssistantTurn> = emptyList(),
    val note: String? = null,
    /** Highest memory the app used while this answer was written, in MB; 0 when no model ran. */
    val peakMb: Long = 0
)

data class AssistantTurn(
    val question: String,
    val answer: String,
    /** True when the model's own wording was kept; false when the plain facts were shown instead. */
    val fromModel: Boolean,
    val note: String? = null,
    /** Highest memory the app used while this answer was written, in MB; 0 when no model ran. */
    val peakMb: Long = 0
)

@HiltViewModel
class AssistantViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: AssistantModelStore,
    private val answerer: LiteRtAnswerer,
    private val factsRepo: AssistantFactsRepository
) : ViewModel() {
    private val _ui = MutableStateFlow(AssistantUi())
    val ui: StateFlow<AssistantUi> = _ui.asStateFlow()

    init { refresh() }

    private fun totalRamMb(): Long {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return info.totalMem / (1024 * 1024)
    }

    fun refresh() {
        _ui.update { it.copy(modelMb = store.sizeMb, blocker = AssistantReadiness.problem(totalRamMb(), store.sizeMb, store.freeStorageMb)) }
    }

    fun addModel(uri: Uri) {
        _ui.update { it.copy(busy = true, note = "Copying the model… this can take a few minutes.") }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { store.import(uri) }
            _ui.update { it.copy(busy = false, note = when (r) { is AssistantModelStore.Import.Done -> "Model added (${r.mb} MB)."; is AssistantModelStore.Import.Failed -> r.why }) }
            refresh()
        }
    }

    fun removeModel() { store.remove(); refresh() }

    fun clearHistory() { _ui.update { it.copy(turns = emptyList()) } }

    fun ask(question: String) {
        val q = question.trim()
        if (q.isEmpty() || _ui.value.busy || _ui.value.blocker != null) return
        _ui.update { it.copy(busy = true, pending = q, note = null) }
        viewModelScope.launch {
            // A follow-up like "and yesterday?" borrows the topic of the question before it.
            val asked = FactPicker.withContext(q, _ui.value.turns.firstOrNull()?.question)
            val facts = factsRepo.gather(question = asked)
            val low = com.minimart.pos.util.AssistantMemory.isLowMemory(totalRamMb(), answerer.availableMb())
            val prompt = AssistantPrompt.build(q, com.minimart.pos.util.AssistantMemory.trim(FactPicker.prioritise(asked, facts), low), LocalDate.now().toString())
            val turn = when (val reply = answerer.ask(prompt)) {
                is LiteRtAnswerer.Reply.Failed -> AssistantTurn(q, AnswerGuard.plainAnswer(facts, question = asked), false, reply.why)
                is LiteRtAnswerer.Reply.Text -> when (val v = AnswerGuard.check(reply.text, facts, q)) {
                    is AnswerGuard.Verdict.Ok -> AssistantTurn(q, v.text, true, peakMb = reply.peakMb)
                    is AnswerGuard.Verdict.Rejected -> AssistantTurn(q, AnswerGuard.plainAnswer(facts, question = asked), false,
                        "The assistant's answer used a figure that is not in your records, so it was not shown. Here are the facts instead.")
                }
            }
            _ui.update { it.copy(busy = false, pending = null, turns = (listOf(turn) + it.turns).take(10)) }
        }
    }
}

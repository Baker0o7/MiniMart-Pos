package com.minimart.pos.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs one question through Google LiteRT-LM, entirely on the phone. The engine is created for each question and closed
 * straight after, so the model's memory (hundreds of MB) is given back to the till instead of being held all day.
 * CPU only: it is slower than GPU but does not crash on the many different graphics drivers in shop phones.
 */
@Singleton
class LiteRtAnswerer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: AssistantModelStore
) {
    sealed class Reply { data class Text(val text: String) : Reply(); data class Failed(val why: String) : Reply() }

    suspend fun ask(prompt: String): Reply = withContext(Dispatchers.Default) {
        if (!store.file.isFile) return@withContext Reply.Failed("No assistant model has been added yet.")
        try {
            withTimeout(TIMEOUT_MS) {
                val engine = Engine(EngineConfig(modelPath = store.file.path, backend = Backend.CPU(), cacheDir = context.cacheDir.path))
                try {
                    engine.initialize()
                    engine.createConversation().use { conversation ->
                        val out = StringBuilder()
                        conversation.sendMessageAsync(prompt).collect { out.append(it.toString()) }
                        Reply.Text(out.toString().trim())
                    }
                } finally { runCatching { engine.close() } }
            }
        } catch (_: TimeoutCancellationException) {
            Reply.Failed("The assistant took too long. This phone may be too slow for this model.")
        } catch (e: Exception) {
            Reply.Failed("The assistant could not run (${e.javaClass.simpleName}). The model file may be damaged or not suited to this phone.")
        } catch (e: UnsatisfiedLinkError) {
            Reply.Failed("This phone cannot run the assistant.")
        }
    }

    private companion object { const val TIMEOUT_MS = 120_000L }
}

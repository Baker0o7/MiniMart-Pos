package com.minimart.pos.ai

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import com.minimart.pos.util.AssistantMemory
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    sealed class Reply { data class Text(val text: String, val peakMb: Long = 0) : Reply(); data class Failed(val why: String) : Reply() }

    private val activityManager get() = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    /** Memory the system says is free right now, in MB. */
    fun availableMb(): Long = ActivityManager.MemoryInfo().also { activityManager.getMemoryInfo(it) }.availMem / (1024 * 1024)

    /** This app's own memory (proportional set size, which counts the mapped model file), in MB. */
    private fun appMemoryMb(): Long =
        runCatching { activityManager.getProcessMemoryInfo(intArrayOf(Process.myPid())).firstOrNull()?.totalPss?.toLong()?.div(1024) ?: 0L }.getOrDefault(0L)

    suspend fun ask(prompt: String): Reply = withContext(Dispatchers.Default) {
        if (!store.file.isFile) return@withContext Reply.Failed("No assistant model has been added yet.")
        // Refuse before loading rather than let the system kill the till when memory is short.
        AssistantMemory.problem(availableMb(), store.sizeMb)?.let { return@withContext Reply.Failed(it) }
        try {
            withTimeout(TIMEOUT_MS) {
                coroutineScope {
                    // Watches the app's memory while the model works and keeps the highest figure.
                    var peak = appMemoryMb()
                    val watcher = launch { while (true) { delay(SAMPLE_MS); peak = maxOf(peak, appMemoryMb()) } }
                    val engine = Engine(EngineConfig(modelPath = store.file.path, backend = Backend.CPU(), cacheDir = context.cacheDir.path))
                    try {
                        engine.initialize()
                        engine.createConversation().use { conversation ->
                            val out = StringBuilder()
                            conversation.sendMessageAsync(prompt).collect { out.append(it.toString()); peak = maxOf(peak, appMemoryMb()) }
                            watcher.cancel()
                            Reply.Text(out.toString().trim(), peak)
                        }
                    } finally { watcher.cancel(); runCatching { engine.close() } }
                }
            }
        } catch (_: TimeoutCancellationException) {
            Reply.Failed("The assistant took too long. This phone may be too slow for this model.")
        } catch (e: Exception) {
            Reply.Failed("The assistant could not run (${e.javaClass.simpleName}). The model file may be damaged or not suited to this phone.")
        } catch (e: UnsatisfiedLinkError) {
            Reply.Failed("This phone cannot run the assistant.")
        } catch (e: OutOfMemoryError) {
            Reply.Failed("This phone ran out of memory. Close other apps and try again.")
        }
    }

    private companion object { const val TIMEOUT_MS = 120_000L; const val SAMPLE_MS = 500L }
}

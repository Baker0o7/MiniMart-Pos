package com.minimart.pos.ai

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the language-model file in the app's private storage. The model is several hundred MB, far too big to ship in the
 * app, so the owner adds it once (copied from a file picked on the phone). It never leaves the phone.
 */
@Singleton
class AssistantModelStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val dir get() = File(context.filesDir, "assistant_model").apply { mkdirs() }
    val file: File get() = File(dir, "model.litertlm")

    val sizeMb: Long get() = if (file.isFile) file.length() / (1024 * 1024) else 0L
    val freeStorageMb: Long get() = context.filesDir.usableSpace / (1024 * 1024)

    sealed class Import { data class Done(val mb: Long) : Import(); data class Failed(val why: String) : Import() }

    /** Copies the picked file in, through a temporary name, so a half-copied model is never mistaken for a good one. */
    fun import(uri: Uri): Import {
        val tmp = File(dir, "model.part")
        return try {
            val declared = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
            } ?: -1L
            if (declared in 0 until MIN_BYTES) return Import.Failed("That file is too small to be an assistant model.")
            if (declared > 0 && context.filesDir.usableSpace < declared + 64L * 1024 * 1024)
                return Import.Failed("There is not enough free space on this phone for that file.")
            context.contentResolver.openInputStream(uri)?.use { ins -> tmp.outputStream().use { outs -> ins.copyTo(outs) } }
                ?: return Import.Failed("Could not open that file.")
            if (tmp.length() < MIN_BYTES) { tmp.delete(); return Import.Failed("That file is too small to be an assistant model.") }
            file.delete()
            if (!tmp.renameTo(file)) { tmp.delete(); return Import.Failed("Could not save the model.") }
            Import.Done(sizeMb)
        } catch (e: Exception) {
            tmp.delete()
            Import.Failed(com.minimart.pos.util.ErrorAdvice.explain(e, "Adding the assistant model"))
        }
    }

    fun remove() { file.delete() }

    private companion object { const val MIN_BYTES = 50L * 1024 * 1024 }
}

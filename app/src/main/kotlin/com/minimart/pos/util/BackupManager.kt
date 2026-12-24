package com.minimart.pos.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.core.content.FileProvider
import com.minimart.pos.data.db.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

sealed class BackupResult {
    data class Success(val file: File, val message: String) : BackupResult()
    data class Error(val message: String) : BackupResult()
}

object BackupManager {

    private val df = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US)

    /**
     * Free bytes where [dir] is or would be. A folder that does not exist yet (the first backup ever) reports 0 free
     * through File.usableSpace, which would wrongly say "not enough space", so ask the nearest folder that exists.
     */
    internal fun freeBytes(dir: File?): Long {
        var d = dir
        while (d != null && !d.exists()) d = d.parentFile
        return if (d == null) 0L else runCatching { android.os.StatFs(d.path).availableBytes }.getOrDefault(d.usableSpace)
    }

    /** Back up the Room DB to the app's external files dir (backups/). */
    suspend fun backup(context: Context, passphrase: String): BackupResult = withContext(Dispatchers.IO) {
        // A backup in the shared folder can be copied or shared off the phone, so it is never written without a passphrase.
        // (Daily automatic backups stay private to this phone: see [autoBackup].)
        if (passphrase.isEmpty()) return@withContext BackupResult.Error(
            Lang.t("A backup that can leave this phone needs a passphrase.", "النسخة التي قد تغادر الهاتف تحتاج إلى عبارة مرور."))
        try {
            val dbFile = context.getDatabasePath(AppDatabase.DATABASE_NAME)
            if (!dbFile.exists()) return@withContext BackupResult.Error("Database file not found")
            StorageGuard.problem(dbFile.length(), minOf(freeBytes(context.cacheDir), freeBytes(backupDir(context))), StorageGuard.Job.BACKUP)
                ?.let { return@withContext BackupResult.Error(it) }

            // The shop database is encrypted on the phone, and an encrypted file only opens with this phone's key.
            // A manual backup is meant to be restorable anywhere, so it is written from a complete plain snapshot.
            val snapshot = File(context.cacheDir, "backup_snapshot.db")
            try {
                DbEncryption.snapshotPlain(context, snapshot)
            } catch (e: Exception) {
                snapshot.delete()
                recordFailure(context, e.message ?: "snapshot failed")
                return@withContext BackupResult.Error(com.minimart.pos.util.ErrorAdvice.explain(e, "Backup"))
            }
            try {

            val timestamp = df.format(Date())
            // App-specific external storage: needs no storage permission (so the app no longer
            // requests all-files access) and is not world-readable. Use "Share Latest Backup"
            // to copy a backup off the device — app-specific files are removed on uninstall.
            val backupDir = backupDir(context).apply { mkdirs() }

            // The backup is written as an encrypted .mmbak file (portable to any device, unreadable without the
            // passphrase). The -wal/-shm copies are skipped: the checkpoint above already flushed everything into the
            // main file, and the companions would otherwise sit next to it in plaintext.
            val enc = File(backupDir, "minimart_backup_$timestamp.mmbak")
            // The encrypted file cannot be opened without the passphrase, so check the data first.
            verify(context, snapshot)?.let { problem ->
                recordFailure(context, problem)
                return@withContext BackupResult.Error("Backup was not saved: $problem")
            }
            snapshot.inputStream().use { ins -> enc.outputStream().use { outs -> BackupCrypto.encrypt(ins, outs, passphrase) } }
            // Open the finished file again with the passphrase and compare it with the snapshot, so a copy cut short by a
            // full phone or a bad write is caught now, not on the day it is needed.
            roundTripProblem(context, enc, snapshot, passphrase)?.let { problem ->
                enc.delete()
                recordFailure(context, problem)
                return@withContext BackupResult.Error("Backup was not saved: $problem")
            }
            recordSuccess(context)
            return@withContext BackupResult.Success(enc, "Encrypted backup saved: ${enc.name}\nKeep the passphrase — it cannot be recovered.")
            } finally { snapshot.delete() }
        } catch (e: Exception) {
            BackupResult.Error(com.minimart.pos.util.ErrorAdvice.explain(e, "Backup"))
        }
    }

    /** Decrypts [enc] to a scratch file and checks it is byte for byte the [original]; returns the problem, or null. */
    private fun roundTripProblem(context: Context, enc: File, original: File, passphrase: String): String? {
        val tmp = File(context.cacheDir, "backup_roundtrip.db")
        return try {
            enc.inputStream().use { ins -> tmp.outputStream().use { outs -> BackupCrypto.decrypt(ins, outs, passphrase) } }
            if (tmp.length() != original.length() || sha256(tmp) != sha256(original)) "the saved copy did not match the original"
            else null
        } catch (e: Exception) {
            "the saved copy could not be opened again (${e.message})"
        } finally { tmp.delete() }
    }

    private fun sha256(file: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { ins -> val buf = ByteArray(64 * 1024); while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { b -> String.format(Locale.ROOT, "%02x", b) }
    }

    /**
     * Opens [backupFile] (decrypting a .mmbak with [passphrase] first) and says what restoring it would replace.
     * Nothing is changed. Returns the lines to show, or an error message.
     */
    suspend fun preview(context: Context, backupFile: File, passphrase: String?): PreviewResult = withContext(Dispatchers.IO) {
        val tmp = File(context.cacheDir, "preview_tmp.db")
        try {
            val readable = if (BackupCrypto.isEncrypted(backupFile)) {
                if (passphrase.isNullOrEmpty()) return@withContext PreviewResult.Failed("Enter the passphrase to look inside this backup.")
                try {
                    backupFile.inputStream().use { ins -> tmp.outputStream().use { outs -> BackupCrypto.decrypt(ins, outs, passphrase) } }
                } catch (_: BackupCrypto.WrongPassphraseException) {
                    return@withContext PreviewResult.Failed("Wrong passphrase, or the backup is damaged.")
                }
                tmp
            } else backupFile
            val live = context.getDatabasePath(AppDatabase.DATABASE_NAME)
            try { DbEncryption.checkpoint(context) } catch (_: Exception) { }
            val verdict = BackupCompare.compare(DbEncryption.facts(context, readable), DbEncryption.facts(context, live), System.currentTimeMillis())
            PreviewResult.Ready(verdict.lines, verdict.losesNewerData)
        } catch (e: Exception) {
            PreviewResult.Failed("Could not look inside this backup (${e.message}).")
        } finally { tmp.delete() }
    }

    sealed class PreviewResult {
        data class Ready(val lines: List<String>, val losesNewerData: Boolean) : PreviewResult()
        data class Failed(val message: String) : PreviewResult()
    }

    // ── Verification, automatic backups and status ───────────────────────────────

    private const val STATUS_PREFS = "minimart_backup_status"
    private const val KEEP_AUTO = 7
    private const val AUTO_PREFIX = "minimart_auto_"
    private const val STALE_AFTER_MS = 3L * 24 * 60 * 60 * 1000

    /** Returns a description of the problem, or null if [file] is a complete, readable MiniMart database. */
    fun verify(context: Context, file: File): String? {
        if (!file.exists() || file.length() < 4096) return "the file is empty or too small"
        return try {
            val info = DbEncryption.inspect(context, file)
            if (info.integrity != "ok") return "database check failed (${info.integrity})"
            val missing = listOf("users", "sales", "products").filter { it !in info.tables }
            if (missing.isNotEmpty()) "missing data: ${missing.joinToString()}" else null
        } catch (e: Exception) {
            "cannot be opened (${e.message})"
        }
    }

    /**
     * Automatic backups are straight copies of the database file, so they are encrypted with this phone's key
     * exactly like the database, and live in the app's private storage, not in the external folder other apps can
     * read. They restore on this phone only. (Manual backups are plain snapshots, optionally passphrase-encrypted,
     * and are meant to leave the phone.)
     */
    private fun autoDir(context: Context): File = File(context.filesDir, "auto_backups")

    /** Daily automatic backup: plain file in private storage, checked, with the oldest ones pruned. */
    suspend fun autoBackup(context: Context): BackupResult = withContext(Dispatchers.IO) {
        try {
            val dbFile = context.getDatabasePath(AppDatabase.DATABASE_NAME)
            if (!dbFile.exists()) return@withContext BackupResult.Error("Database file not found")
            try { DbEncryption.checkpoint(context) } catch (_: Exception) { /* verification below decides whether the copy is usable */ }
            val dir = autoDir(context).apply { mkdirs() }
            val dest = File(dir, "$AUTO_PREFIX${df.format(Date())}.db")
            dbFile.copyTo(dest, overwrite = true)
            verify(context, dest)?.let { problem ->
                dest.delete()
                recordFailure(context, problem)
                return@withContext BackupResult.Error("Automatic backup failed: $problem")
            }
            // Keep only the newest few automatic backups (manual ones are never touched).
            dir.listFiles { f -> f.name.startsWith(AUTO_PREFIX) && f.name.endsWith(".db") }
                ?.sortedByDescending { it.lastModified() }?.drop(KEEP_AUTO)?.forEach { it.delete() }
            // Earlier versions kept these in the external folder; remove those readable plain copies now
            // that a fresh verified one exists.
            backupDir(context).listFiles { f -> f.name.startsWith(AUTO_PREFIX) }?.forEach { it.delete() }
            recordSuccess(context)
            BackupResult.Success(dest, "Automatic backup saved: ${dest.name}")
        } catch (e: Exception) {
            recordFailure(context, e.message ?: "unknown error")
            BackupResult.Error(com.minimart.pos.util.ErrorAdvice.explain(e, "Automatic backup"))
        }
    }

    private fun recordSuccess(context: Context) {
        context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE).edit()
            .putLong("last_ok_at", System.currentTimeMillis()).remove("last_error").apply()
    }

    private fun recordFailure(context: Context, message: String) {
        ProblemRecorder.record(RuntimeException(message), "Backup")
        context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE).edit()
            .putString("last_error", message).putLong("last_error_at", System.currentTimeMillis()).apply()
    }

    /** When the share sheet was last opened for a backup (a proxy for "a copy left the phone"; we cannot see what the owner chose). */
    fun lastSharedAt(context: Context): Long =
        context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE).getLong("last_shared_at", 0L)

    fun lastRemindedAt(context: Context): Long =
        context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE).getLong("last_reminded_at", 0L)

    fun recordReminded(context: Context, at: Long) {
        context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE).edit().putLong("last_reminded_at", at).apply()
    }

    /** Time of the last backup that passed its check, or 0 if there has never been one. */
    fun lastVerifiedBackupAt(context: Context): Long =
        context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE).getLong("last_ok_at", 0L)

    /** (last good backup time, last failure time, whether the latest attempt failed): what the Settings status card needs. */
    fun healthSnapshot(context: Context): Triple<Long, Long, Boolean> {
        val p = context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE)
        return Triple(p.getLong("last_ok_at", 0L), p.getLong("last_error_at", 0L), p.getString("last_error", null) != null)
    }

    /** One line for the Settings screen. */
    fun statusText(context: Context): String {
        val p = context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE)
        val ok = p.getLong("last_ok_at", 0L)
        val err = p.getString("last_error", null)
        val whenText = if (ok > 0) SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(ok)) else null
        return when {
            err != null && whenText != null -> "Last good backup $whenText. Latest attempt failed: $err"
            err != null -> "No good backup yet. Latest attempt failed: $err"
            whenText != null -> "Last good backup: $whenText"
            else -> "No backup yet. The first automatic one runs within a day."
        }
    }

    /** Message for a Home-screen warning, or null when backups are healthy. */
    fun warning(context: Context): String? {
        val p = context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE)
        val ok = p.getLong("last_ok_at", 0L)
        val errAt = p.getLong("last_error_at", 0L)
        val now = System.currentTimeMillis()
        return when {
            p.getString("last_error", null) != null && errAt >= ok -> "The last backup failed. Open Settings → Data & Backup."
            ok == 0L -> null   // brand-new install: the first automatic backup is still due
            now - ok > STALE_AFTER_MS -> "No good backup for ${(now - ok) / 86_400_000L} days. Open Settings → Data & Backup."
            else -> null
        }
    }

    /** Restore from a backup file — replaces current DB.
     *
     * Bug fix: this previously only copied the backup's MAIN .db file over the live
     * database, with no handling of the WAL (-wal) and SHM (-shm) companion files that
     * SQLite uses in WAL mode (the default on Android/Room). Two problems:
     *   1. The OLD -wal/-shm files (left over from BEFORE the restore) stayed in place
     *      next to the freshly-restored main db file. On next open, SQLite's WAL
     *      recovery logic would try to replay those stale frames against data they no
     *      longer correspond to — risking either a failure to open the database at all,
     *      or silent corruption of the just-restored data.
     *   2. backup() saves the WAL/SHM alongside the main file, but restore() never
     *      copied them back — so even a backup taken mid-write (before its own
     *      checkpoint fully flushed) couldn't be restored completely.
     * Also: the comment here used to say "(caller should have closed the DB)" as if
     * that were already handled — it wasn't enforced anywhere. The UI just called
     * restore() and showed a passive "please restart" message with nothing actually
     * forcing a restart, leaving the live (Hilt-singleton) Room connection pointed at
     * a database file that just got swapped out from under it. See restartApp() below,
     * which the UI now calls immediately after a successful restore.
     */
    suspend fun restore(context: Context, backupFile: File, passphrase: String? = null): BackupResult = withContext(Dispatchers.IO) {
        if (!backupFile.exists()) return@withContext BackupResult.Error("Backup file not found")
        if (!BackupCrypto.isEncrypted(backupFile)) return@withContext restorePlain(context, backupFile)
        if (passphrase.isNullOrEmpty()) return@withContext BackupResult.Error("This backup is encrypted — enter its passphrase")
        StorageGuard.problem(backupFile.length(), minOf(freeBytes(context.cacheDir), freeBytes(context.getDatabasePath(AppDatabase.DATABASE_NAME).parentFile)), StorageGuard.Job.RESTORE)
            ?.let { return@withContext BackupResult.Error(it) }
        val tmp = File(context.cacheDir, "restore_tmp.db")
        try {
            try {
                backupFile.inputStream().use { ins -> tmp.outputStream().use { outs -> BackupCrypto.decrypt(ins, outs, passphrase) } }
            } catch (_: BackupCrypto.WrongPassphraseException) {
                return@withContext BackupResult.Error("Wrong passphrase, or the backup is damaged")
            }
            restorePlain(context, tmp)
        } catch (e: Exception) {
            BackupResult.Error(com.minimart.pos.util.ErrorAdvice.explain(e, "Restore"))
        } finally {
            tmp.delete()
        }
    }

    private fun restorePlain(context: Context, backupFile: File): BackupResult {
        return try {
            if (!backupFile.exists()) return BackupResult.Error("Backup file not found")

            val dbFile = context.getDatabasePath(AppDatabase.DATABASE_NAME)

            // Refuse files that are not SQLite databases or come from a newer app version:
            // Room's destructive-migration fallback would otherwise WIPE the data on next launch.
            validateBackup(context, dbFile, backupFile)?.let { return BackupResult.Error(it) }
            // A file that merely has the right header can still be corrupt or hold no shop data;
            // check it fully BEFORE the live database is replaced.
            verify(context, backupFile)?.let { return BackupResult.Error("This backup can't be restored: $it") }

            // Keep a safety copy of the current database so a bad restore can be undone.
            // (A straight copy: encrypted with this phone's key when the database is, like the automatic backups.)
            try {
                DbEncryption.checkpoint(context)
                dbFile.copyTo(File(context.filesDir, "pre_restore_backup.db"), overwrite = true)
            } catch (_: Exception) { /* best effort */ }

            // Copy into a temporary file beside the database and check THAT. If the copy is cut short
            // (full storage, the phone switching off) or the copy does not pass, the live database was
            // never touched, instead of being left half overwritten.
            val staging = File(dbFile.parent, dbFile.name + ".restoring")
            try {
                backupFile.copyTo(staging, overwrite = true)
                if (staging.length() != backupFile.length())
                    return BackupResult.Error("The backup could not be copied completely (is the phone full?). Nothing was changed.")
                verify(context, staging)?.let { return BackupResult.Error("This backup can't be restored: $it. Nothing was changed.") }

                // Remove the CURRENT database's stale -wal/-shm files — they describe pending writes
                // against the database we're about to replace and must never apply to the restored file.
                listOf("-wal", "-shm").forEach { suffix ->
                    File(dbFile.parent, dbFile.name + suffix).let { if (it.exists()) it.delete() }
                }
                java.nio.file.Files.move(staging.toPath(), dbFile.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } finally {
                staging.delete()   // gone already after a successful move
            }

            // If the backup has matching -wal/-shm companions (taken before a full checkpoint completed),
            // restore those too so no committed data is lost.
            listOf("-wal", "-shm").forEach { suffix ->
                val backupCompanion = File(backupFile.parent, backupFile.name + suffix)
                if (backupCompanion.exists()) {
                    backupCompanion.copyTo(File(dbFile.parent, dbFile.name + suffix), overwrite = true)
                }
            }

            BackupResult.Success(dbFile, "Restore successful. Restarting app…")
        } catch (e: Exception) {
            BackupResult.Error(com.minimart.pos.util.ErrorAdvice.explain(e, "Restore"))
        }
    }

    /** Returns an error message if [backupFile] must not be restored, or null if it looks OK. */
    private fun validateBackup(context: Context, liveDb: File, backupFile: File): String? {
        // A backup is either a plain SQLite file (a manual backup) or a copy of the encrypted database
        // (an automatic backup from this phone). Opening it checks which, and that it really is one.
        return try {
            val backupVersion = DbEncryption.inspect(context, backupFile).version
            val liveVersion = if (liveDb.exists()) runCatching { DbEncryption.inspect(context, liveDb).version }.getOrDefault(Int.MAX_VALUE) else Int.MAX_VALUE
            if (backupVersion > liveVersion) "This backup was made by a newer version of the app — update the app first" else null
        } catch (e: Exception) {
            if (DbEncryption.kind(backupFile) == com.minimart.pos.util.DbFormat.Kind.ENCRYPTED)
                "This backup is locked to another phone. Use a manual backup (made with a passphrase) to move shop data between phones."
            else "This file is not a valid MiniMart backup (${e.message})"
        }
    }

    /** Forces a clean process restart — necessary after restore() since the live
     * Room/SQLite connection (a Hilt @Singleton) is still pointed at the database file
     * that just got replaced out from under it. Relaunches the app's own launcher
     * activity in a fresh task, then kills the current process. */
    fun restartApp(context: Context) {
        val packageManager = context.packageManager
        val intent = packageManager.getLaunchIntentForPackage(context.packageName)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            context.startActivity(intent)
        }
        Runtime.getRuntime().exit(0)
    }

    private fun backupDir(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "backups")

    /** List available backups: the app's backup folder plus any older ones left in Downloads. */
    fun listBackups(context: Context): List<File> {
        val legacyDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "MiniMartPOS/backups"
        )
        return listOf(backupDir(context), autoDir(context), legacyDir)
            .flatMap { dir -> dir.listFiles { f -> f.name.endsWith(".db") || f.name.endsWith(".mmbak") }?.toList() ?: emptyList() }
            .sortedByDescending { it.lastModified() }
    }

    /** Share the backup file via intent (USB OTG, cloud, etc.) */
    fun shareBackup(context: Context, file: File): Boolean {
        // Only passphrase-protected backups may leave the phone.
        if (!file.name.endsWith(".mmbak")) return false
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "MiniMart POS Backup — ${file.name}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share Backup").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE).edit().putLong("last_shared_at", System.currentTimeMillis()).apply()
        return true
    }
}

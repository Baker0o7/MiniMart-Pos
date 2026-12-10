package com.minimart.pos.util

import android.content.Context
import android.util.Log
import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.security.KeystoreKey
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.security.SecureRandom

/**
 * Keeps the shop database encrypted on the phone (SQLCipher, AES-256).
 *
 * Why it is built so defensively: a mistake here can cost a shop its sales history, and there is no way to
 * test every phone. So:
 *  - the key is random, kept only in the Android Keystore, and never replaced if it exists but cannot be read;
 *  - an existing plain database is converted into a NEW file, checked (integrity, version, every table's row
 *    count), and only then swapped in; any failure leaves the plain database untouched and the app keeps working
 *    unencrypted, with the reason shown in Settings;
 *  - a plain copy of the old database is kept for [SAFETY_COPY_DAYS] days, then deleted, so a bad conversion can
 *    be undone by support, without leaving readable data behind forever;
 *  - if the Keystore key is lost (for example the phone was reset around the app), the unreadable file is put
 *    aside rather than crashing on every start.
 * Backups are described in BackupManager.
 */
object DbEncryption {
    private const val TAG = "DbEncryption"
    private const val PREFS = "minimart_dbkey"
    private const val KEY_ALIAS = "minimart_db_key_v1"
    private const val ENTRY = "db_key"
    private const val STATUS = "status"
    private const val SAFETY_COPY_DAYS = 3L

    @Volatile private var loaded = false
    private fun load() {
        if (loaded) return
        synchronized(this) { if (!loaded) { System.loadLibrary("sqlcipher"); loaded = true } }
    }

    // ── Key ──────────────────────────────────────────────────────────────────────

    /** The 32-byte database key, or null when it does not exist (and [create] is false) or cannot be trusted. */
    fun key(context: Context, create: Boolean): ByteArray? = try {
        val box = AesGcmBox(KeystoreKey.getOrCreate(KEY_ALIAS))
        // Some phones create a Keystore key but fail when using it; find out now, not after the data is encrypted.
        check(box.open("selftest", box.seal("selftest", byteArrayOf(1, 2, 3)))?.size == 3) { "Keystore self-test failed" }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sealed = prefs.getString(ENTRY, null)
        val existing = sealed?.let { box.open(ENTRY, it) }
        when {
            existing != null && existing.size == 32 -> existing
            sealed != null -> null                         // there is a key but it cannot be opened: never overwrite it
            create -> {
                val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
                prefs.edit().putString(ENTRY, box.seal(ENTRY, fresh)).commit()
                // Only trust a key that reads back; otherwise the data would be encrypted with a key we cannot recover.
                prefs.getString(ENTRY, null)?.let { box.open(ENTRY, it) }?.takeIf { it.contentEquals(fresh) }
            }
            else -> null
        }
    } catch (e: Exception) {
        Log.e(TAG, "Key store unavailable", e); null
    }

    /** The key as text, usable as a passphrase for files that must be readable only on this phone. */
    fun keyPassphrase(context: Context): String? = key(context, create = false)?.let { DbFormat.rawKeyPassphrase(it) }

    // ── Files ────────────────────────────────────────────────────────────────────

    fun kind(file: File): DbFormat.Kind = try {
        if (!file.exists() || file.length() == 0L) DbFormat.Kind.MISSING_OR_EMPTY
        else file.inputStream().use { ins ->
            val b = ByteArray(16); val n = ins.read(b)
            DbFormat.classify(if (n <= 0) null else b.copyOf(n))
        }
    } catch (e: Exception) { DbFormat.Kind.ENCRYPTED }   // unreadable: never treat it as something to convert

    private const val RW = SQLiteDatabase.OPEN_READWRITE
    private const val RO = SQLiteDatabase.OPEN_READONLY

    private fun open(file: File, passphrase: String, flags: Int): SQLiteDatabase {
        load()
        return SQLiteDatabase.openDatabase(file.absolutePath, passphrase, null, flags, null)
    }

    private fun scalarText(db: SQLiteDatabase, sql: String): String? =
        db.rawQuery(sql).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun tableNames(db: SQLiteDatabase): List<String> =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name")
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun databaseList(db: SQLiteDatabase): String =
        db.rawQuery("PRAGMA database_list").use { c -> buildList { while (c.moveToNext()) add(c.getString(1) + "=" + c.getString(2).substringAfterLast('/')) }.joinToString(",") }

    private fun rowCounts(db: SQLiteDatabase): Map<String, Long> =
        tableNames(db).associateWith { t -> scalarText(db, "SELECT COUNT(*) FROM `$t`")?.toLongOrNull() ?: -1L }

    // ── Starting the app ─────────────────────────────────────────────────────────

    /**
     * Called once before Room opens the database. Returns the passphrase bytes Room must use, or null when the
     * database stays plain (no usable key store, or a conversion that could not be verified).
     */
    @Synchronized
    fun prepare(context: Context, name: String = AppDatabase.DATABASE_NAME): ByteArray? {
        val file = context.getDatabasePath(name)
        deleteOldSafetyCopy(file)
        // Room's SQLCipher factory does not load the native library itself, so it must be loaded before any
        // passphrase is handed back. (Found by the emulator test: a new database crashed on first open.)
        val libraryOk = try { load(); true } catch (e: UnsatisfiedLinkError) { Log.e(TAG, "SQLCipher library missing", e); false }
        if (!libraryOk && kind(file) != DbFormat.Kind.ENCRYPTED)
            return plain(context, "Not encrypted: the encryption library could not be loaded on this phone")
        when (kind(file)) {
            DbFormat.Kind.MISSING_OR_EMPTY -> {
                val k = key(context, create = true) ?: return plain(context, "Not encrypted: this phone's secure key store is not available")
                setStatus(context, "Encrypted")
                return DbFormat.rawKeyPassphrase(k).toByteArray()
            }
            DbFormat.Kind.PLAIN -> {
                val k = key(context, create = true) ?: return plain(context, "Not encrypted: this phone's secure key store is not available")
                val problem = convert(file, DbFormat.rawKeyPassphrase(k))
                return if (problem == null) {
                    setStatus(context, "Encrypted")
                    DbFormat.rawKeyPassphrase(k).toByteArray()
                } else {
                    Log.e(TAG, "Conversion failed: $problem")
                    plain(context, "Not encrypted yet: the safety check failed ($problem). Your data is untouched.")
                }
            }
            DbFormat.Kind.ENCRYPTED -> {
                val k = key(context, create = false)
                if (k != null && canOpen(file, DbFormat.rawKeyPassphrase(k))) return DbFormat.rawKeyPassphrase(k).toByteArray()
                // Locked out: put the file aside so the app can start, and say so. Restoring a backup brings the data back.
                val aside = File(file.parentFile, "${file.name}.unreadable-${System.currentTimeMillis()}")
                file.renameTo(aside)
                listOf("-wal", "-shm").forEach { File(file.parentFile, file.name + it).delete() }
                Log.e(TAG, "Database could not be unlocked; moved to ${aside.name}")
                setStatus(context, "The shop data could not be unlocked on this phone, so a new empty shop was started. Restore a backup in Settings. The old file was kept.")
                val fresh = key(context, create = true) ?: return null
                return DbFormat.rawKeyPassphrase(fresh).toByteArray()
            }
        }
    }

    private fun plain(context: Context, why: String): ByteArray? { setStatus(context, why); return null }

    private fun canOpen(file: File, passphrase: String): Boolean = try {
        val db = open(file, passphrase, RO)
        try { scalarText(db, "SELECT COUNT(*) FROM sqlite_master") != null } finally { db.close() }
    } catch (e: Exception) { false }

    /** Plain → encrypted into a new file, verified, then swapped in. Returns null on success, or what went wrong. */
    private fun convert(plain: File, passphrase: String): String? {
        val dir = plain.parentFile
        val tmp = File(dir, plain.name + ".enc.tmp")
        val safety = File(dir, plain.name + ".preenc")
        tmp.delete()
        var stage = "start"
        try {
            stage = "folding the log into the main file"
            // Room keeps the database in write-ahead-log mode. Attaching a second database to a log-mode connection
            // makes the library rebuild its connections, which silently drops the attachment (found by the emulator
            // test), so the old file is first switched to the ordinary journal mode. Room switches it back on open.
            open(plain, "", RW).let { db ->
                try { scalarText(db, "PRAGMA wal_checkpoint(TRUNCATE)"); scalarText(db, "PRAGMA journal_mode=DELETE") } finally { db.close() }
            }
            stage = "making the safety copy"
            plain.copyTo(safety, overwrite = true)

            var sourceCounts: Map<String, Long> = emptyMap(); var version = 0
            var diag = ""
            stage = "reading the old database"
            val old = open(plain, "", RW)
            try { version = old.version; sourceCounts = rowCounts(old) } finally { old.close() }

            // The documented SQLCipher way: create the NEW database as "main" and pull the old one in through an
            // attachment, exporting into main.
            stage = "creating the new file"
            val fresh = open(tmp, passphrase, RW or SQLiteDatabase.CREATE_IF_NECESSARY)
            try {
                stage = "attaching the old file"
                fresh.rawExecSQL("ATTACH DATABASE '${plain.absolutePath}' AS plaintext KEY ''")
                diag = databaseList(fresh)
                stage = "copying the data"
                fresh.rawExecSQL("SELECT sqlcipher_export('main', 'plaintext')")
                stage = "detaching the old file"
                fresh.rawExecSQL("DETACH DATABASE plaintext")
                // sqlcipher_export copies the tables but not the schema version Room checks on every start.
                stage = "carrying over the schema version"
                fresh.version = version
            } finally { fresh.close() }
            stage = "checking the new file [attached: $diag; file exists: ${tmp.exists()}/${tmp.length()}]"

            val check = open(tmp, passphrase, RO)
            try {
                if (scalarText(check, "PRAGMA integrity_check") != "ok") return "integrity check failed"
                if (check.version != version) return "schema version did not carry over (${check.version} instead of $version)"
                val copied = rowCounts(check)
                if (copied != sourceCounts) return "row counts differ"
            } finally { check.close() }

            stage = "swapping the files"
            listOf("-wal", "-shm").forEach { File(dir, plain.name + it).delete() }
            if (!tmp.renameTo(plain)) return "could not replace the database file"
            return null
        } catch (e: Throwable) {
            tmp.delete(); safety.delete()
            return "$stage: " + (e.message ?: e.javaClass.simpleName)
        }
    }

    private fun deleteOldSafetyCopy(db: File) {
        val safety = File(db.parentFile, db.name + ".preenc")
        if (safety.exists() && System.currentTimeMillis() - safety.lastModified() > SAFETY_COPY_DAYS * 86_400_000L) safety.delete()
    }

    // ── For backups and checks ───────────────────────────────────────────────────

    /** Opens any MiniMart database file, plain or encrypted with this phone's key, and reports what is in it. */
    class Inspection(val version: Int, val integrity: String, val tables: Set<String>)

    fun inspect(context: Context, file: File): Inspection {
        val pass = if (kind(file) == DbFormat.Kind.PLAIN) "" else keyPassphrase(context) ?: error("this backup is locked to another phone")
        val db = open(file, pass, RO)
        try {
            return Inspection(db.version, scalarText(db, "PRAGMA integrity_check") ?: "no result", tableNames(db).toSet())
        } finally { db.close() }
    }

    /** The few counts an owner recognises (see [BackupCompare]), read from [file] without changing it. */
    fun facts(context: Context, file: File): BackupFacts {
        val pass = if (kind(file) == DbFormat.Kind.PLAIN) "" else keyPassphrase(context) ?: error("this backup is locked to another phone")
        val db = open(file, pass, RO)
        try {
            fun count(sql: String) = scalarText(db, sql)?.toLongOrNull() ?: 0L
            return BackupFacts(count("SELECT COUNT(*) FROM sales"), count("SELECT COUNT(*) FROM products"),
                count("SELECT COUNT(*) FROM customers"), count("SELECT COALESCE(MAX(createdAt), 0) FROM sales"))
        } finally { db.close() }
    }

    /** Folds the write-ahead log into the main file of the live database, so a plain file copy is complete. */
    fun checkpoint(context: Context, name: String = AppDatabase.DATABASE_NAME) {
        val file = context.getDatabasePath(name)
        val pass = if (kind(file) == DbFormat.Kind.PLAIN) "" else keyPassphrase(context) ?: return
        val db = open(file, pass, RW)
        try { scalarText(db, "PRAGMA wal_checkpoint(TRUNCATE)") } finally { db.close() }
    }

    /**
     * Writes a complete, readable-anywhere plain copy of the live database to [dest]. Manual backups use this,
     * so they can be restored on a different phone (an encrypted file is locked to this phone's key).
     */
    fun snapshotPlain(context: Context, dest: File, name: String = AppDatabase.DATABASE_NAME) {
        val file = context.getDatabasePath(name)
        require(file.exists()) { "Database file not found" }
        dest.delete()
        when (kind(file)) {
            DbFormat.Kind.PLAIN -> { checkpoint(context, name); file.copyTo(dest, overwrite = true) }
            else -> {
                val pass = keyPassphrase(context) ?: error("the database key is not available")
                // Work on a private copy of the live file, not the live file itself: it is in log mode while the app
                // runs (see convert), and the copy can safely be switched to the ordinary journal mode.
                checkpoint(context, name)
                val work = File(dest.parentFile, dest.name + ".work")
                work.delete()
                try {
                    file.copyTo(work, overwrite = true)
                    open(work, pass, RW).let { d -> try { scalarText(d, "PRAGMA journal_mode=DELETE") } finally { d.close() } }
                    exportPlain(work, pass, dest)
                } finally {
                    work.delete(); File(work.path + "-wal").delete(); File(work.path + "-shm").delete()
                }
            }
        }
    }

    private fun exportPlain(from: File, pass: String, dest: File) {
        var version = 0
        val src = open(from, pass, RO)
        try { version = src.version } finally { src.close() }
        val out = open(dest, "", RW or SQLiteDatabase.CREATE_IF_NECESSARY)
        try {
            out.rawExecSQL("ATTACH DATABASE '${from.absolutePath}' AS encrypted KEY \"$pass\"")
            out.rawExecSQL("SELECT sqlcipher_export('main', 'encrypted')")
            out.rawExecSQL("DETACH DATABASE encrypted")
            out.version = version
        } finally { out.close() }
    }

    // ── Status for Settings ──────────────────────────────────────────────────────

    private fun setStatus(context: Context, text: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(STATUS, text).apply()
    }

    fun status(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(STATUS, null) ?: "Not checked yet"

    fun isEncrypted(context: Context, name: String = AppDatabase.DATABASE_NAME): Boolean =
        kind(context.getDatabasePath(name)) == DbFormat.Kind.ENCRYPTED
}

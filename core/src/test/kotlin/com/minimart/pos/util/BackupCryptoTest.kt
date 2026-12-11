package com.minimart.pos.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BackupCryptoTest {
    private val data = ByteArray(100_000) { (it * 31).toByte() }

    private fun enc(pass: String): ByteArray =
        ByteArrayOutputStream().also { BackupCrypto.encrypt(ByteArrayInputStream(data), it, pass) }.toByteArray()

    private fun dec(blob: ByteArray, pass: String): ByteArray =
        ByteArrayOutputStream().also { BackupCrypto.decrypt(ByteArrayInputStream(blob), it, pass) }.toByteArray()

    @Test
    fun `round trip restores the original bytes`() {
        assertArrayEquals(data, dec(enc("correct horse"), "correct horse"))
    }

    @Test
    fun `ciphertext does not contain the plaintext and differs each time`() {
        val a = enc("pw1234"); val b = enc("pw1234")
        assertFalse(a.contentEquals(b))                       // random salt + IV
        assertFalse(String(a, Charsets.ISO_8859_1).contains(String(data.copyOf(64), Charsets.ISO_8859_1)))
    }

    @Test
    fun `wrong passphrase is rejected`() {
        val blob = enc("right-pass")
        try { dec(blob, "wrong-pass"); fail("expected WrongPassphraseException") }
        catch (_: BackupCrypto.WrongPassphraseException) { /* expected */ }
    }

    @Test
    fun `tampered ciphertext is rejected`() {
        val blob = enc("right-pass")
        blob[blob.size / 2] = (blob[blob.size / 2].toInt() xor 0x01).toByte()
        try { dec(blob, "right-pass"); fail("expected WrongPassphraseException") }
        catch (_: BackupCrypto.WrongPassphraseException) { /* expected */ }
    }

    @Test
    fun `non-backup data is rejected`() {
        try { dec("plain sqlite text".toByteArray(), "x"); fail("expected IllegalArgumentException") }
        catch (_: IllegalArgumentException) { /* expected */ }
    }

    @Test
    fun `isEncrypted recognises the header`() {
        val f = java.io.File.createTempFile("backup_test", ".mmbak")
        try {
            f.writeBytes(enc("abcdef"))
            assertTrue(BackupCrypto.isEncrypted(f))
            f.writeBytes("SQLite format 3\u0000".toByteArray())
            assertFalse(BackupCrypto.isEncrypted(f))
        } finally { f.delete() }
    }

    @Test
    fun `a backup cut off anywhere is never accepted as complete`() {
        val blob = enc("right-pass")
        // A phone that dies or fills up mid-write leaves a prefix of the file: no prefix may decrypt "successfully".
        val cuts = (0 until blob.size step maxOf(1, blob.size / 200)).toList() + (blob.size - 1)
        for (n in cuts) {
            val out = ByteArrayOutputStream()
            val accepted = try { BackupCrypto.decrypt(ByteArrayInputStream(blob.copyOf(n)), out, "right-pass"); true } catch (_: Exception) { false }
            assertFalse("a copy cut at $n of ${blob.size} bytes was accepted", accepted)
        }
    }

    @Test
    fun `a large database round trips byte for byte`() {
        val big = java.io.File.createTempFile("big_db", ".bin")
        val enc = java.io.File.createTempFile("big_db", ".mmbak")
        val back = java.io.File.createTempFile("big_db", ".out")
        try {
            val rnd = java.util.Random(7)
            val chunk = ByteArray(1 shl 20)
            big.outputStream().use { o -> repeat(64) { rnd.nextBytes(chunk); o.write(chunk) } }   // 64 MB
            big.inputStream().use { i -> enc.outputStream().use { o -> BackupCrypto.encrypt(i, o, "pass-1234") } }
            enc.inputStream().use { i -> back.outputStream().use { o -> BackupCrypto.decrypt(i, o, "pass-1234") } }
            assertEquals(big.length(), back.length())
            fun sha(f: java.io.File) = java.security.MessageDigest.getInstance("SHA-256").also { md -> f.inputStream().use { i ->
                val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } } }.digest().toList()
            assertEquals(sha(big), sha(back))
        } finally { big.delete(); enc.delete(); back.delete() }
    }
}

package com.minimart.pos.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCompareTest {
    private val day = 86_400_000L
    private val now = 100 * day

    @Test fun `an older backup says what would be lost`() {
        val v = BackupCompare.compare(BackupFacts(100, 40, 10, now - 6 * day), BackupFacts(140, 45, 12, now), now)
        assertTrue(v.losesNewerData)
        assertTrue(v.lines.last().contains("40 sales, 5 products, 2 customers"))
        assertTrue(v.lines.last().contains("6 days"))
    }

    @Test fun `a backup that is current loses nothing`() {
        val f = BackupFacts(50, 20, 5, now - day)
        val v = BackupCompare.compare(f, f, now)
        assertFalse(v.losesNewerData)
        assertEquals("Nothing newer than this backup would be lost.", v.lines.last())
    }

    @Test fun `a fuller backup loses nothing`() {
        assertFalse(BackupCompare.compare(BackupFacts(200, 40, 9, now), BackupFacts(10, 40, 9, now - day), now).losesNewerData)
    }

    @Test fun `a newer last sale counts as loss even with the same sale count`() {
        assertTrue(BackupCompare.compare(BackupFacts(50, 1, 1, now - 3 * day), BackupFacts(50, 1, 1, now), now).losesNewerData)
    }

    @Test fun `an empty shop reads sensibly`() {
        val v = BackupCompare.compare(BackupFacts(0, 0, 0, 0), BackupFacts(0, 0, 0, 0), now)
        assertEquals("Backup holds 0 sales, 0 products and 0 customers.", v.lines[0])
        assertFalse(v.losesNewerData)
    }

    @Test fun `single sale is not pluralised`() {
        assertTrue(BackupCompare.compare(BackupFacts(1, 1, 1, now), BackupFacts(2, 1, 1, now), now).lines.last().contains("1 sale"))
    }
}

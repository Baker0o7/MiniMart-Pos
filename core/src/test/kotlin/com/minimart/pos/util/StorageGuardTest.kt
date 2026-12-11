package com.minimart.pos.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageGuardTest {
    private val mb = 1024L * 1024

    @Test fun `plenty of room is fine`() = assertNull(StorageGuard.problem(50 * mb, 500 * mb, StorageGuard.Job.BACKUP))

    @Test fun `exactly enough is fine`() {
        val need = StorageGuard.needed(10 * mb, StorageGuard.Job.RESTORE)
        assertNull(StorageGuard.problem(10 * mb, need, StorageGuard.Job.RESTORE))
        assertTrue(StorageGuard.problem(10 * mb, need - 1, StorageGuard.Job.RESTORE) != null)
    }

    @Test fun `a full phone is told how much to free`() {
        val m = StorageGuard.problem(100 * mb, 50 * mb, StorageGuard.Job.BACKUP)!!
        assertTrue(m, m.contains("make a backup"))
        assertTrue(m, m.contains("258 MB"))   // 3 x 100 + 8 margin - 50 free
        assertTrue(m, m.contains("Nothing was changed"))
    }

    @Test fun `restore wording differs and negative free space is treated as zero`() {
        assertTrue(StorageGuard.problem(1 * mb, -5, StorageGuard.Job.RESTORE)!!.contains("restore"))
    }

    @Test fun `an empty database still needs the margin`() = assertEquals(8 * mb, StorageGuard.needed(0, StorageGuard.Job.BACKUP))
}

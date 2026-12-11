package com.minimart.pos.util

/**
 * Says whether there is room to back up or restore, BEFORE anything is written. A phone that fills up halfway through
 * leaves a half-written file and a confusing error; a plain "free up some space" message up front is kinder.
 * Sizes are generous on purpose: a backup needs a snapshot plus the encrypted copy plus the test-open copy.
 */
object StorageGuard {
    enum class Job(val copies: Int) { BACKUP(3), RESTORE(3) }

    private const val MARGIN = 8L * 1024 * 1024

    fun needed(dbBytes: Long, job: Job): Long = dbBytes.coerceAtLeast(0) * job.copies + MARGIN

    /** Null when there is enough room, otherwise a sentence for the shop owner. */
    fun problem(dbBytes: Long, freeBytes: Long, job: Job): String? {
        val need = needed(dbBytes, job)
        if (freeBytes >= need) return null
        val shortMb = ((need - freeBytes.coerceAtLeast(0)) / (1024 * 1024)).coerceAtLeast(1)
        val what = if (job == Job.BACKUP) "make a backup" else "restore"
        return "There is not enough free space on this phone to $what. Free up about $shortMb MB (delete photos, videos or old downloads) and try again. Nothing was changed."
    }
}

package com.minimart.pos.util

/**
 * Rules for rescuing a sale that was in progress when the phone died or Android closed the app. The cart is saved a moment
 * after every change and, on the next start, put on hold (not silently resumed), so the cashier decides what to do with it.
 */
object CartRecovery {
    /** Wait this long after the last change before saving, so scanning ten items writes once, not ten times. */
    const val SAVE_DELAY_MS = 800L

    /** A rescued cart older than this is stale (prices and stock will have moved on), so it is dropped. */
    const val MAX_AGE_MS = 24L * 60 * 60 * 1000

    fun shouldRecover(savedAt: Long, lineCount: Int, now: Long): Boolean = lineCount > 0 && now - savedAt in 0..MAX_AGE_MS
}

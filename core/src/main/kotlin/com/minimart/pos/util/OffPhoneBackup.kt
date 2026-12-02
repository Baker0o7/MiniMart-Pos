package com.minimart.pos.util

/**
 * When to nudge the owner to send a backup copy somewhere other than this phone (Drive, WhatsApp, email).
 * Why: the daily automatic backup lives on the phone, so a lost, stolen or broken phone takes it too.
 * Pure so the timing is tested; the notification and share sheet live in `:app`.
 */
object OffPhoneBackup {
    const val INTERVAL_DAYS = 7
    /** Do not nag more often than this, however long the copy has been overdue. */
    const val REMIND_EVERY_DAYS = 2
    private const val DAY = 24L * 60 * 60 * 1000

    enum class State { NEVER, FRESH, DUE }

    /** [lastSharedAt] is 0 when a copy has never been sent. */
    fun state(lastSharedAt: Long, now: Long, intervalDays: Int = INTERVAL_DAYS): State = when {
        lastSharedAt <= 0L -> State.NEVER
        now - lastSharedAt >= intervalDays * DAY -> State.DUE
        else -> State.FRESH
    }

    /**
     * Remind when no copy is fresh and we have not already reminded recently. A brand-new install ([installedAt] within
     * the interval) is left alone so the first week is not spent on a nag for a shop that has no data yet.
     */
    fun shouldRemind(lastSharedAt: Long, lastRemindedAt: Long, installedAt: Long, now: Long): Boolean {
        if (state(lastSharedAt, now) == State.FRESH) return false
        if (lastSharedAt <= 0L && now - installedAt < INTERVAL_DAYS * DAY) return false
        return lastRemindedAt <= 0L || now - lastRemindedAt >= REMIND_EVERY_DAYS * DAY
    }

    /** One line for Settings, naming what the date means: the last time the share sheet was opened for a backup. */
    fun statusLine(lastSharedAt: Long, now: Long): String = when (state(lastSharedAt, now)) {
        State.NEVER -> Lang.t("No backup copy has been sent off this phone yet.", "لم تُرسل أي نسخة احتياطية خارج هذا الهاتف بعد.")
        else -> Lang.t("Last copy sent off this phone: ${BackupAdvice.ago(lastSharedAt, now)}.", "آخر نسخة أُرسلت خارج هذا الهاتف: ${BackupAdvice.ago(lastSharedAt, now)}.")
    }
}

package com.minimart.pos.util

import org.junit.Assert.*
import org.junit.Test

class OffPhoneBackupTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    @Test fun stateFollowsTheAgeOfTheLastCopy() {
        assertEquals(OffPhoneBackup.State.NEVER, OffPhoneBackup.state(0, now))
        assertEquals(OffPhoneBackup.State.FRESH, OffPhoneBackup.state(now - 6 * day, now))
        assertEquals(OffPhoneBackup.State.DUE, OffPhoneBackup.state(now - 7 * day, now))
    }

    @Test fun noReminderWhileACopyIsFresh() {
        assertFalse(OffPhoneBackup.shouldRemind(now - 2 * day, 0, 0, now))
    }

    @Test fun overdueCopyRemindsOnceThenWaitsTwoDays() {
        val last = now - 10 * day
        assertTrue(OffPhoneBackup.shouldRemind(last, 0, 0, now))
        assertFalse(OffPhoneBackup.shouldRemind(last, now - day, 0, now))
        assertTrue(OffPhoneBackup.shouldRemind(last, now - 2 * day, 0, now))
    }

    @Test fun newInstallIsLeftAloneForTheFirstWeek() {
        assertFalse(OffPhoneBackup.shouldRemind(0, 0, now - 3 * day, now))
        assertTrue(OffPhoneBackup.shouldRemind(0, 0, now - 8 * day, now))
    }

    @Test fun statusLineSaysNeverOrHowLongAgo() {
        assertTrue(OffPhoneBackup.statusLine(0, now).contains("No backup copy"))
        assertTrue(OffPhoneBackup.statusLine(now - 3 * day, now).contains("3 days ago"))
    }
}

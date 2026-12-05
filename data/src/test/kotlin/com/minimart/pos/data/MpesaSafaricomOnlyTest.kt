package com.minimart.pos.data

import com.minimart.pos.data.repository.MpesaVerdict
import com.minimart.pos.data.repository.MpesaVerifier
import org.junit.Assert.*
import org.junit.Test

class MpesaSafaricomOnlyTest {
    private fun assess(confirmed: Boolean, amount: Double = 100.0) =
        MpesaVerifier.assess("QGH7XYZ123", 100.0, amount, 0, true, 1000L, 2000L, confirmed)

    @Test fun smsOnlyPassesNormalStrictButNotSafaricomOnly() {
        val a = assess(false)
        assertEquals(MpesaVerdict.VERIFIED, a.verdict)
        assertTrue(a.passesStrict); assertFalse(a.passesSafaricomOnly)
    }

    @Test fun confirmedPassesBoth() { val a = assess(true); assertTrue(a.passesStrict); assertTrue(a.passesSafaricomOnly) }

    @Test fun confirmedButUnderpaidStillFails() {
        val a = assess(true, 40.0)
        assertEquals(MpesaVerdict.UNDERPAID, a.verdict); assertFalse(a.passesSafaricomOnly)
    }

    @Test fun nothingReceivedNeverPasses() {
        val a = MpesaVerifier.assess("QGH7XYZ123", 100.0, null, 0, true, null, 0L, true)
        assertFalse(a.passesSafaricomOnly)
    }
}

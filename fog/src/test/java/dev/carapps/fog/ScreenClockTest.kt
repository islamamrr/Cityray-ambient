package dev.carapps.fog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException

class ScreenClockTest {
    private val hour = 3_600_000L
    private val now = 1_800_000_000_000L

    @Test fun `a zone left on China with the clock set by hand is six hours behind`() {
        val p = ScreenClock.problem(now, now - 6 * hour - 40_000, 8.0, 31.2)!!
        assertTrue(p, p.startsWith("The screen's clock is about 6 hours behind the real time."))
    }

    @Test fun `a right clock is fine`() {
        assertNull(ScreenClock.problem(now, now - 60_000, 2.0, 31.2))
        assertNull(ScreenClock.problem(null, now, 2.0, null))
    }

    @Test fun `a right clock in the wrong zone is named`() {
        assertEquals("The screen's time zone looks wrong for here. Pick yours in the car's settings.",
            ScreenClock.problem(now, now, 8.0, 31.2))
    }

    @Test fun `only the issuer's note being out of date gets a second look`() {
        fun wrap(m: String) = CertificateException("Chain validation failed", CertPathValidatorException(m))
        assertTrue(WebTrust.isNoteOutOfDate(wrap("Response is unreliable: its validity interval is out-of-date")))
        assertTrue(!WebTrust.isNoteOutOfDate(wrap("Certificate has been revoked")))
        assertTrue(!WebTrust.isNoteOutOfDate(wrap("Trust anchor for certification path not found.")))
    }
}

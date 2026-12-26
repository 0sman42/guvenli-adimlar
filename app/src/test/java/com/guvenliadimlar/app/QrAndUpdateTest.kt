package com.guvenliadimlar.app

import com.guvenliadimlar.app.sync.UpdateChecker
import com.guvenliadimlar.app.ui.QrCodeHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrAndUpdateTest {

    @Test
    fun qrPairingUriRoundTripAndPlainCodeFallback() {
        val uri = QrCodeHelper.buildPairingUri("849201736482", "Ela Nur")
        assertTrue(uri.startsWith("guvenliadimlar://pair?"))

        val parsed = QrCodeHelper.parsePairingUri(uri)
        assertNotNull(parsed)
        assertEquals("849201736482", parsed!!.first)
        assertEquals("Ela Nur", parsed.second)

        val plain = QrCodeHelper.parsePairingUri("123456789012")
        assertNotNull(plain)
        assertEquals("123456789012", plain!!.first)
        assertNull(plain.second)

        assertNull(QrCodeHelper.parsePairingUri("https://example.com"))
        assertNull(QrCodeHelper.parsePairingUri("1234"))
    }

    @Test
    fun updateCheckerComparesSemanticVersionsCorrectly() {
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "v3.0.0"))
        assertTrue(UpdateChecker.isNewerVersion("3.0.0", "v3.0.1"))
        assertTrue(UpdateChecker.isNewerVersion("3.0.9", "v3.0.10"))
        assertTrue(UpdateChecker.isNewerVersion("3.0", "v3.1.0"))
        assertFalse(UpdateChecker.isNewerVersion("3.0.0", "v3.0.0"))
        assertFalse(UpdateChecker.isNewerVersion("3.1.0", "v3.0.9"))
    }
}

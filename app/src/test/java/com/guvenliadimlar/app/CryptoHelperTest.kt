package com.guvenliadimlar.app

import com.guvenliadimlar.app.security.CryptoHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoHelperTest {

    @Test
    fun encryptAndDecryptRoundTrip() {
        val code = "849201736482"
        val secret = """{"lat":41.0082,"lon":28.9784,"name":"Ela"}"""
        val enc = CryptoHelper.encrypt(code, secret)
        assertTrue(enc.startsWith("enc1:"))
        assertFalse(enc.contains("Ela"))
        val dec = CryptoHelper.decrypt(code, enc)
        assertEquals(secret, dec)
    }

    @Test
    fun wrongFamilyCodeFailsDecryption() {
        val enc = CryptoHelper.encrypt("111122223333", """{"ok":true}""")
        val dec = CryptoHelper.decrypt("999988887777", enc)
        assertNull(dec)
    }

    @Test
    fun tamperedCiphertextFailsDecryption() {
        val enc = CryptoHelper.encrypt("123456789012", "hello world")
        val tampered = enc.dropLast(2) + if (enc.endsWith("AA")) "BB" else "AA"
        assertNull(CryptoHelper.decrypt("123456789012", tampered))
    }

    @Test
    fun topicDerivationIsDeterministicAndHidesRawCode() {
        val code = "849201736482"
        val t1 = CryptoHelper.deriveTopic(code, "status")
        val t2 = CryptoHelper.deriveTopic(code, "status")
        val t3 = CryptoHelper.deriveTopic(code, "policy")
        assertEquals(t1, t2)
        assertNotEquals(t1, t3)
        assertTrue(t1.startsWith("ga4_"))
        assertFalse(t1.contains(code))
    }

    @Test
    fun pinHashingAndVerification() {
        val salt = CryptoHelper.generateSalt()
        val hash = CryptoHelper.hashPin("1923", salt)
        assertNotNull(hash)
        assertTrue(CryptoHelper.verifyPin("1923", salt, hash))
        assertFalse(CryptoHelper.verifyPin("1924", salt, hash))
        assertFalse(CryptoHelper.verifyPin("1923", "other_salt", hash))
    }

    @Test
    fun generate12DigitCodeProduces12Digits() {
        val code = CryptoHelper.generate12DigitCode()
        assertEquals(12, code.length)
        assertTrue(code.all { it.isDigit() })
    }
}

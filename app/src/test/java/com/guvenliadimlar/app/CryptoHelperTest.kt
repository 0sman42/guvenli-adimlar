package com.guvenliadimlar.app

import com.guvenliadimlar.app.security.CryptoHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class CryptoHelperTest {

    @Test
    fun encryptV2CompressesAndRoundTrips() {
        val code = "849201736482"
        val largeJson = """{"apps":[""" + (1..40).joinToString(",") {
            """{"pkg":"com.example.app$it","name":"Uygulama $it","sec":${it * 60}}"""
        } + "]}"
        val enc = CryptoHelper.encrypt(code, largeJson)
        assertTrue(enc.startsWith("enc2:"))
        assertFalse(enc.contains("Uygulama"))
        assertTrue("Expected GZIP compression to shrink payload", enc.length < largeJson.length)
        assertEquals(largeJson, CryptoHelper.decrypt(code, enc))
    }

    @Test
    fun decryptSupportsLegacyEnc1Format() {
        val code = "849201736482"
        val plaintext = """{"legacy":true,"name":"Ela"}"""
        val spec = PBEKeySpec(code.toCharArray(), "guvenli_adimlar_v4_key_salt".toByteArray(), 10_000, 256)
        val key = SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        val iv = ByteArray(12) { it.toByte() }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val enc = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encodedV1 = "enc1:" + Base64.getEncoder().encodeToString(iv + enc)

        assertEquals(plaintext, CryptoHelper.decrypt(code, encodedV1))
    }

    @Test
    fun wrongFamilyCodeFailsDecryption() {
        val enc = CryptoHelper.encrypt("111122223333", """{"ok":true}""")
        assertNull(CryptoHelper.decrypt("999988887777", enc))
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
        val t3 = CryptoHelper.deriveTopic(code, "alerts")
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

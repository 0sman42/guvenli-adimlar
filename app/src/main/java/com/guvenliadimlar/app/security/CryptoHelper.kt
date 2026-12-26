package com.guvenliadimlar.app.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object CryptoHelper {

    private const val ENC_V1_PREFIX = "enc1:"
    private const val ENC_V2_PREFIX = "enc2:"
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 10_000
    private const val KEY_SALT = "guvenli_adimlar_v4_key_salt"

    private val secureRandom = SecureRandom()
    private val keyCache = ConcurrentHashMap<String, SecretKeySpec>()

    fun deriveTopic(familyCode: String, channel: String): String {
        val normalized = "guvenli_adimlar_v4:${familyCode.trim()}:${channel.trim()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return "ga4_" + bytesToHex(digest).take(24)
    }

    private fun deriveAesKey(familyCode: String): SecretKeySpec {
        val keyId = familyCode.trim()
        return keyCache.getOrPut(keyId) {
            val spec = PBEKeySpec(
                keyId.toCharArray(),
                KEY_SALT.toByteArray(Charsets.UTF_8),
                PBKDF2_ITERATIONS,
                256
            )
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val keyBytes = factory.generateSecret(spec).encoded
            SecretKeySpec(keyBytes, "AES")
        }
    }

    /**
     * GZIP-compresses plaintext before AES-256-GCM encryption ("enc2:") to stay well under ntfy.sh 4 KB limits.
     */
    fun encrypt(familyCode: String, plaintext: String): String {
        val compressed = gzip(plaintext.toByteArray(Charsets.UTF_8))
        val iv = ByteArray(GCM_IV_LENGTH)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveAesKey(familyCode), GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(compressed)
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return ENC_V2_PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    /**
     * Backwards-compatible decryptor supporting both "enc2:" (GZIP+AES-GCM) and legacy "enc1:" (AES-GCM).
     */
    fun decrypt(familyCode: String, encoded: String): String? {
        val isV2 = encoded.startsWith(ENC_V2_PREFIX)
        val isV1 = encoded.startsWith(ENC_V1_PREFIX)
        if (!isV2 && !isV1) return null

        val prefix = if (isV2) ENC_V2_PREFIX else ENC_V1_PREFIX
        return try {
            val raw = Base64.getDecoder().decode(encoded.removePrefix(prefix))
            if (raw.size <= GCM_IV_LENGTH + 16) return null
            val iv = raw.copyOfRange(0, GCM_IV_LENGTH)
            val ciphertext = raw.copyOfRange(GCM_IV_LENGTH, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deriveAesKey(familyCode), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plainBytes = cipher.doFinal(ciphertext)
            if (isV2) {
                String(gunzip(plainBytes), Charsets.UTF_8)
            } else {
                String(plainBytes, Charsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun gzip(input: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream(input.size)
        GZIPOutputStream(bos).use { it.write(input) }
        return bos.toByteArray()
    }

    private fun gunzip(input: ByteArray): ByteArray {
        GZIPInputStream(ByteArrayInputStream(input)).use { gis ->
            return gis.readBytes()
        }
    }

    fun generateSalt(): String {
        val salt = ByteArray(16)
        secureRandom.nextBytes(salt)
        return bytesToHex(salt)
    }

    fun hashPin(pin: String, salt: String): String {
        val input = "ga_pin_v4:$salt:${pin.trim()}".toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(input)
        return bytesToHex(digest)
    }

    fun verifyPin(pin: String, salt: String, expectedHash: String): Boolean {
        if (salt.isBlank() || expectedHash.isBlank()) return false
        val actual = hashPin(pin, salt).toByteArray(Charsets.UTF_8)
        val expected = expectedHash.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(actual, expected)
    }

    fun generate12DigitCode(): String {
        val sb = StringBuilder(12)
        repeat(12) {
            sb.append(secureRandom.nextInt(10))
        }
        return sb.toString()
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val hexChars = CharArray(bytes.size * 2)
        val digits = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hexChars[i * 2] = digits[v ushr 4]
            hexChars[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hexChars)
    }
}

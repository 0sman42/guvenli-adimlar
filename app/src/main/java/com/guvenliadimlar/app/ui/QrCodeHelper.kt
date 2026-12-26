package com.guvenliadimlar.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import java.net.URLDecoder
import java.net.URLEncoder

object QrCodeHelper {

    private const val URI_PREFIX = "guvenliadimlar://pair?"

    fun buildPairingUri(familyCode: String, childName: String = ""): String {
        val code = familyCode.trim()
        val encodedName = URLEncoder.encode(childName.trim(), "UTF-8")
        return if (encodedName.isNotEmpty()) {
            "${URI_PREFIX}code=$code&name=$encodedName"
        } else {
            "${URI_PREFIX}code=$code"
        }
    }

    /**
     * Parses a QR payload produced by buildPairingUri OR a plain 8-16 digit family code.
     * Returns Pair(familyCode, childNameOrNull) or null if invalid.
     */
    fun parsePairingUri(raw: String): Pair<String, String?>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith(URI_PREFIX)) {
            val query = trimmed.removePrefix(URI_PREFIX)
            val params = mutableMapOf<String, String>()
            for (part in query.split("&")) {
                val eq = part.indexOf('=')
                if (eq > 0) {
                    val k = part.substring(0, eq)
                    val v = try {
                        URLDecoder.decode(part.substring(eq + 1), "UTF-8")
                    } catch (_: Exception) {
                        part.substring(eq + 1)
                    }
                    params[k] = v
                }
            }
            val code = params["code"]?.filter(Char::isDigit) ?: ""
            if (code.length < 8) return null
            val name = params["name"]?.trim()?.takeIf { it.isNotEmpty() }
            return Pair(code, name)
        }

        val digitsOnly = trimmed.filter(Char::isDigit)
        if (digitsOnly.length in 8..16 && digitsOnly.length == trimmed.replace(" ", "").length) {
            return Pair(digitsOnly, null)
        }
        return null
    }

    fun generateQrBitmap(content: String, sizePx: Int = 640): Bitmap? {
        return try {
            val matrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
            for (x in 0 until sizePx) {
                for (y in 0 until sizePx) {
                    bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
                }
            }
            bmp
        } catch (_: Exception) {
            null
        }
    }
}

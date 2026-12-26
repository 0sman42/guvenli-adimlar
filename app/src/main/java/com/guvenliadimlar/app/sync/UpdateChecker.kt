package com.guvenliadimlar.app.sync

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseUpdate(
    val tagName: String,
    val title: String,
    val notes: String,
    val apkDownloadUrl: String,
    val releasePageUrl: String
)

object UpdateChecker {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/0sman42/guvenli-adimlar/releases/latest"

    /**
     * Pure semantic version comparator (supports tags like "v3.0.0", "3.1", "v2.0.10").
     */
    fun isNewerVersion(currentVersion: String, latestTag: String): Boolean {
        val cur = parseVersion(currentVersion)
        val lat = parseVersion(latestTag)
        val maxLen = maxOf(cur.size, lat.size)
        for (i in 0 until maxLen) {
            val c = cur.getOrElse(i) { 0 }
            val l = lat.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    private fun parseVersion(raw: String): List<Int> {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
            .split(".")
            .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }

    fun checkLatestRelease(currentVersion: String): ReleaseUpdate? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(LATEST_RELEASE_API)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "GuvenliAdimlar/$currentVersion")
            }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val obj = JSONObject(body)
            val tag = obj.optString("tag_name", "")
            if (tag.isBlank() || !isNewerVersion(currentVersion, tag)) return null

            val pageUrl = obj.optString("html_url", "")
            var apkUrl = pageUrl
            val assets = obj.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name", "")
                    val dl = a.optString("browser_download_url", "")
                    if (name.endsWith(".apk", ignoreCase = true) && dl.isNotBlank()) {
                        apkUrl = dl
                        break
                    }
                }
            }

            ReleaseUpdate(
                tagName = tag,
                title = obj.optString("name", tag),
                notes = obj.optString("body", ""),
                apkDownloadUrl = apkUrl,
                releasePageUrl = pageUrl
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}

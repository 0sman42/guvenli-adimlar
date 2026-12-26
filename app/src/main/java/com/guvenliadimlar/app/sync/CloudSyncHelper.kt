package com.guvenliadimlar.app.sync

import com.guvenliadimlar.app.model.ChildAlert
import com.guvenliadimlar.app.model.ParentCommand
import com.guvenliadimlar.app.security.CryptoHelper
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object CloudSyncHelper {

    const val CHANNEL_STATUS = "status"
    const val CHANNEL_POLICY = "policy"
    const val CHANNEL_CMD = "cmd"
    const val CHANNEL_SOS = "sos"
    const val CHANNEL_GEOFENCE = "geofence"
    const val CHANNEL_ALERTS = "alerts"

    private const val BASE_URL = "https://ntfy.sh"

    fun pushEncrypted(
        familyCode: String,
        channel: String,
        jsonPayload: String,
        cache: Boolean = true
    ): Boolean {
        if (familyCode.trim().length < 8) return false
        val topic = CryptoHelper.deriveTopic(familyCode, channel)
        var conn: HttpURLConnection? = null
        return try {
            val encrypted = CryptoHelper.encrypt(familyCode, jsonPayload)
            val url = URL("$BASE_URL/$topic")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"
                connectTimeout = 10_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "text/plain; charset=UTF-8")
                setRequestProperty("X-Cache", if (cache) "yes" else "no")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(encrypted) }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    fun pullLatestEncrypted(
        familyCode: String,
        channel: String,
        since: String = "12h"
    ): JSONObject? {
        if (familyCode.trim().length < 8) return null
        val topic = CryptoHelper.deriveTopic(familyCode, channel)
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("$BASE_URL/$topic/json?poll=1&since=$since")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
            }
            if (conn.responseCode !in 200..299) return null
            val lines = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readLines() }
            var latestJson: JSONObject? = null
            for (line in lines) {
                val obj = decryptLine(familyCode, line) ?: continue
                latestJson = obj
            }
            latestJson
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun sendCommand(familyCode: String, cmd: ParentCommand): Boolean {
        return pushEncrypted(familyCode, CHANNEL_CMD, cmd.toJson().toString(), cache = true)
    }

    fun pullRecentCommands(familyCode: String, since: String = "10m"): List<ParentCommand> {
        return pullAllEncrypted(familyCode, CHANNEL_CMD, since).mapNotNull { ParentCommand.fromJson(it) }
    }

    fun pushAlert(familyCode: String, alert: ChildAlert): Boolean {
        val withCode = if (alert.familyCode.isBlank()) alert.copy(familyCode = familyCode) else alert
        return pushEncrypted(familyCode, CHANNEL_ALERTS, withCode.toJson().toString(), cache = true)
    }

    fun pullRecentAlerts(familyCode: String, since: String = "2h"): List<ChildAlert> {
        return pullAllEncrypted(familyCode, CHANNEL_ALERTS, since).mapNotNull { ChildAlert.fromJson(it) }
    }

    private fun pullAllEncrypted(
        familyCode: String,
        channel: String,
        since: String
    ): List<JSONObject> {
        if (familyCode.trim().length < 8) return emptyList()
        val topic = CryptoHelper.deriveTopic(familyCode, channel)
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("$BASE_URL/$topic/json?poll=1&since=$since")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val lines = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readLines() }
            lines.mapNotNull { decryptLine(familyCode, it) }
        } catch (_: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    fun streamCommands(
        familyCode: String,
        isActive: () -> Boolean,
        onCommand: (ParentCommand) -> Unit
    ) {
        streamChannel(familyCode, CHANNEL_CMD, isActive) { obj ->
            ParentCommand.fromJson(obj)?.let(onCommand)
        }
    }

    fun streamAlerts(
        familyCode: String,
        isActive: () -> Boolean,
        onAlert: (ChildAlert) -> Unit
    ) {
        streamChannel(familyCode, CHANNEL_ALERTS, isActive) { obj ->
            ChildAlert.fromJson(obj)?.let(onAlert)
        }
    }

    private fun streamChannel(
        familyCode: String,
        channel: String,
        isActive: () -> Boolean,
        onMessage: (JSONObject) -> Unit
    ) {
        val backoffs = longArrayOf(3_000L, 10_000L, 30_000L)
        var attempt = 0
        while (isActive()) {
            if (familyCode.trim().length < 8) {
                sleepSafely(5_000L)
                continue
            }
            var conn: HttpURLConnection? = null
            try {
                val topic = CryptoHelper.deriveTopic(familyCode, channel)
                val url = URL("$BASE_URL/$topic/json")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 90_000
                }
                if (conn.responseCode in 200..299) {
                    attempt = 0
                    BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                        while (isActive()) {
                            val line = reader.readLine() ?: break
                            decryptLine(familyCode, line)?.let(onMessage)
                        }
                    }
                }
            } catch (_: Exception) {
                // Reconnect with backoff
            } finally {
                conn?.disconnect()
            }
            if (!isActive()) break
            val delay = backoffs[attempt.coerceAtMost(backoffs.lastIndex)]
            attempt++
            sleepSafely(delay)
        }
    }

    private fun decryptLine(familyCode: String, line: String): JSONObject? {
        if (line.isBlank()) return null
        val wrapper = try {
            JSONObject(line)
        } catch (_: Exception) {
            return null
        }
        if (wrapper.optString("event") != "message") return null
        val rawMsg = wrapper.optString("message", "")
        val decrypted = CryptoHelper.decrypt(familyCode, rawMsg) ?: return null
        return try {
            JSONObject(decrypted)
        } catch (_: Exception) {
            null
        }
    }

    private fun sleepSafely(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            // Ignored
        }
    }
}

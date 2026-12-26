package com.guvenliadimlar.app.model

import org.json.JSONArray
import org.json.JSONObject

data class AppUsageItem(
    val packageName: String,
    val appName: String,
    val usedSeconds: Long
) {
    val minutes: Long
        get() = if (usedSeconds <= 0L) 0L else usedSeconds / 60L

    val displayMinutes: Long
        get() = if (usedSeconds <= 0L) 0L else ((usedSeconds + 59L) / 60L)

    fun toJson(): JSONObject = JSONObject().apply {
        put("pkg", packageName)
        put("name", appName)
        put("sec", usedSeconds)
    }

    companion object {
        fun fromJson(obj: JSONObject): AppUsageItem {
            val sec = if (obj.has("sec")) {
                obj.optLong("sec", 0L)
            } else {
                obj.optLong("mins", 0L) * 60L
            }
            return AppUsageItem(
                packageName = obj.optString("pkg", ""),
                appName = obj.optString("name", obj.optString("pkg", "")),
                usedSeconds = sec.coerceAtLeast(0L)
            )
        }
    }
}

data class SafeZone(
    val enabled: Boolean = false,
    val name: String = "Ev",
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val radiusMeters: Int = 300
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("name", name)
        put("lat", lat)
        put("lon", lon)
        put("radius", radiusMeters)
    }

    companion object {
        fun fromJson(obj: JSONObject?): SafeZone {
            if (obj == null) return SafeZone()
            return SafeZone(
                enabled = obj.optBoolean("enabled", false),
                name = obj.optString("name", "Ev").ifBlank { "Ev" },
                lat = obj.optDouble("lat", 0.0),
                lon = obj.optDouble("lon", 0.0),
                radiusMeters = obj.optInt("radius", 300).coerceIn(50, 10_000)
            )
        }
    }
}

data class BedtimeSchedule(
    val enabled: Boolean = false,
    val startHour: Int = 22,
    val startMinute: Int = 0,
    val endHour: Int = 7,
    val endMinute: Int = 0
) {
    fun formatRange(): String {
        return "%02d:%02d - %02d:%02d".format(startHour, startMinute, endHour, endMinute)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("sh", startHour)
        put("sm", startMinute)
        put("eh", endHour)
        put("em", endMinute)
    }

    companion object {
        fun fromJson(obj: JSONObject?): BedtimeSchedule {
            if (obj == null) return BedtimeSchedule()
            return BedtimeSchedule(
                enabled = obj.optBoolean("enabled", false),
                startHour = obj.optInt("sh", 22).coerceIn(0, 23),
                startMinute = obj.optInt("sm", 0).coerceIn(0, 59),
                endHour = obj.optInt("eh", 7).coerceIn(0, 23),
                endMinute = obj.optInt("em", 0).coerceIn(0, 59)
            )
        }
    }
}

data class PolicyConfig(
    val version: Long = 0L,
    val appLimitsMinutes: Map<String, Long> = emptyMap(),
    val bedtime: BedtimeSchedule = BedtimeSchedule(),
    val safeZone: SafeZone = SafeZone(),
    val blockedDomains: List<String> = emptyList(),
    val safeSearchDns: Boolean = true,
    val remoteLockUntilMs: Long = 0L,
    val remoteLockIndefinite: Boolean = false
) {
    fun isRemoteLocked(nowMs: Long): Boolean {
        return remoteLockIndefinite || nowMs < remoteLockUntilMs
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("version", version)
        val limitsObj = JSONObject()
        for ((pkg, mins) in appLimitsMinutes) {
            if (mins > 0L) limitsObj.put(pkg, mins)
        }
        put("limits", limitsObj)
        put("bedtime", bedtime.toJson())
        put("safeZone", safeZone.toJson())
        val domainsArr = JSONArray()
        for (d in blockedDomains.distinct()) {
            if (d.isNotBlank()) domainsArr.put(d.trim().lowercase())
        }
        put("blockedDomains", domainsArr)
        put("safeSearchDns", safeSearchDns)
        put("remoteLockUntilMs", remoteLockUntilMs)
        put("remoteLockIndefinite", remoteLockIndefinite)
    }

    companion object {
        fun fromJson(obj: JSONObject?): PolicyConfig {
            if (obj == null) return PolicyConfig()
            val limitsMap = mutableMapOf<String, Long>()
            val limitsObj = obj.optJSONObject("limits")
            if (limitsObj != null) {
                val keys = limitsObj.keys()
                while (keys.hasNext()) {
                    val pkg = keys.next()
                    val mins = limitsObj.optLong(pkg, 0L)
                    if (mins > 0L) limitsMap[pkg] = mins
                }
            }
            val domainsList = mutableListOf<String>()
            val domainsArr = obj.optJSONArray("blockedDomains")
            if (domainsArr != null) {
                for (i in 0 until domainsArr.length()) {
                    val d = domainsArr.optString(i, "").trim().lowercase()
                    if (d.isNotEmpty() && !domainsList.contains(d)) {
                        domainsList.add(d)
                    }
                }
            }
            return PolicyConfig(
                version = obj.optLong("version", 0L),
                appLimitsMinutes = limitsMap,
                bedtime = BedtimeSchedule.fromJson(obj.optJSONObject("bedtime")),
                safeZone = SafeZone.fromJson(obj.optJSONObject("safeZone")),
                blockedDomains = domainsList,
                safeSearchDns = obj.optBoolean("safeSearchDns", true),
                remoteLockUntilMs = obj.optLong("remoteLockUntilMs", 0L),
                remoteLockIndefinite = obj.optBoolean("remoteLockIndefinite", false)
            )
        }
    }
}

data class PermissionHealth(
    val locationFine: Boolean = false,
    val locationBackground: Boolean = false,
    val usageStats: Boolean = false,
    val overlay: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val deviceAdmin: Boolean = false,
    val dnsVpnActive: Boolean = false
) {
    fun grantedCount(): Int {
        var count = 0
        if (locationFine) count++
        if (locationBackground) count++
        if (usageStats) count++
        if (overlay) count++
        if (batteryUnrestricted) count++
        if (deviceAdmin) count++
        if (dnsVpnActive) count++
        return count
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("lf", locationFine)
        put("lb", locationBackground)
        put("us", usageStats)
        put("ov", overlay)
        put("bt", batteryUnrestricted)
        put("da", deviceAdmin)
        put("dns", dnsVpnActive)
    }

    companion object {
        fun fromJson(obj: JSONObject?): PermissionHealth {
            if (obj == null) return PermissionHealth()
            return PermissionHealth(
                locationFine = obj.optBoolean("lf", false),
                locationBackground = obj.optBoolean("lb", false),
                usageStats = obj.optBoolean("us", false),
                overlay = obj.optBoolean("ov", false),
                batteryUnrestricted = obj.optBoolean("bt", false),
                deviceAdmin = obj.optBoolean("da", false),
                dnsVpnActive = obj.optBoolean("dns", false)
            )
        }
    }
}

data class SosAlert(
    val active: Boolean = false,
    val timestampMs: Long = 0L,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val message: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("active", active)
        put("ts", timestampMs)
        put("lat", lat)
        put("lon", lon)
        put("msg", message)
    }

    companion object {
        fun fromJson(obj: JSONObject?): SosAlert {
            if (obj == null) return SosAlert()
            return SosAlert(
                active = obj.optBoolean("active", false),
                timestampMs = obj.optLong("ts", 0L),
                lat = obj.optDouble("lat", 0.0),
                lon = obj.optDouble("lon", 0.0),
                message = obj.optString("msg", "")
            )
        }
    }
}

data class ChildStatus(
    val childName: String = "Çocuğum",
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val locationTimeMs: Long = 0L,
    val updatedAt: String = "-",
    val timestampMs: Long = 0L,
    val batteryPct: Int = -1,
    val isCharging: Boolean = false,
    val currentAppName: String = "",
    val totalScreenMinutes: Long = 0L,
    val settingsLocked: Boolean = false,
    val policyVersion: Long = 0L,
    val safeZoneBreached: Boolean = false,
    val safeZoneDistanceMeters: Int = -1,
    val permissions: PermissionHealth = PermissionHealth(),
    val sos: SosAlert = SosAlert(),
    val apps: List<AppUsageItem> = emptyList(),
    val recentDomains: List<String> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("childName", childName)
        put("lat", lat)
        put("lon", lon)
        put("acc", accuracyMeters.toDouble())
        put("locTs", locationTimeMs)
        put("updatedAt", updatedAt)
        put("ts", timestampMs)
        put("bat", batteryPct)
        put("chg", isCharging)
        put("curApp", currentAppName)
        put("totalMin", totalScreenMinutes)
        put("settingsLocked", settingsLocked)
        put("policyVer", policyVersion)
        put("szBreach", safeZoneBreached)
        put("szDist", safeZoneDistanceMeters)
        put("perms", permissions.toJson())
        put("sos", sos.toJson())

        val appsArr = JSONArray()
        for (a in apps) {
            appsArr.put(a.toJson())
        }
        put("apps", appsArr)

        val domArr = JSONArray()
        for (d in recentDomains.take(20)) {
            domArr.put(d)
        }
        put("domains", domArr)
    }

    companion object {
        fun fromJson(obj: JSONObject?): ChildStatus? {
            if (obj == null) return null
            val appsList = mutableListOf<AppUsageItem>()
            val appsArr = obj.optJSONArray("apps")
            if (appsArr != null) {
                for (i in 0 until appsArr.length()) {
                    val item = appsArr.optJSONObject(i) ?: continue
                    val parsed = AppUsageItem.fromJson(item)
                    if (parsed.packageName.isNotBlank()) appsList.add(parsed)
                }
            }
            val domainsList = mutableListOf<String>()
            val domArr = obj.optJSONArray("domains")
            if (domArr != null) {
                for (i in 0 until domArr.length()) {
                    val d = domArr.optString(i, "")
                    if (d.isNotBlank()) domainsList.add(d)
                }
            }
            return ChildStatus(
                childName = obj.optString("childName", "Çocuğum").ifBlank { "Çocuğum" },
                lat = obj.optDouble("lat", 0.0),
                lon = obj.optDouble("lon", 0.0),
                accuracyMeters = obj.optDouble("acc", 0.0).toFloat(),
                locationTimeMs = obj.optLong("locTs", 0L),
                updatedAt = obj.optString("updatedAt", "-"),
                timestampMs = obj.optLong("ts", obj.optLong("timestamp", 0L)),
                batteryPct = obj.optInt("bat", -1),
                isCharging = obj.optBoolean("chg", false),
                currentAppName = obj.optString("curApp", ""),
                totalScreenMinutes = obj.optLong("totalMin", 0L),
                settingsLocked = obj.optBoolean("settingsLocked", false),
                policyVersion = obj.optLong("policyVer", 0L),
                safeZoneBreached = obj.optBoolean("szBreach", false),
                safeZoneDistanceMeters = obj.optInt("szDist", -1),
                permissions = PermissionHealth.fromJson(obj.optJSONObject("perms")),
                sos = SosAlert.fromJson(obj.optJSONObject("sos")),
                apps = appsList,
                recentDomains = domainsList
            )
        }
    }
}

data class ParentCommand(
    val id: String,
    val type: String,
    val payloadJson: String = "{}",
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("type", type)
        put("payload", payloadJson)
        put("ts", createdAtMs)
    }

    companion object {
        const val TYPE_WAKEUP_AND_SYNC = "WAKEUP_AND_SYNC"
        const val TYPE_LOCK_NOW = "LOCK_NOW"
        const val TYPE_UNLOCK_NOW = "UNLOCK_NOW"
        const val TYPE_PLAY_SOUND = "PLAY_SOUND"
        const val TYPE_REFRESH_POLICY = "REFRESH_POLICY"
        const val TYPE_CLEAR_SOS = "CLEAR_SOS"

        fun fromJson(obj: JSONObject?): ParentCommand? {
            if (obj == null) return null
            val id = obj.optString("id", "")
            val type = obj.optString("type", "")
            if (id.isBlank() || type.isBlank()) return null
            return ParentCommand(
                id = id,
                type = type,
                payloadJson = obj.optString("payload", "{}"),
                createdAtMs = obj.optLong("ts", System.currentTimeMillis())
            )
        }
    }
}

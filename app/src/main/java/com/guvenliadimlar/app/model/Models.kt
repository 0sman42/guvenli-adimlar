package com.guvenliadimlar.app.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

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

data class ChildProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Çocuğum",
    val familyCode: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("code", familyCode)
    }

    companion object {
        fun fromJson(obj: JSONObject?): ChildProfile? {
            if (obj == null) return null
            val code = obj.optString("code", "").trim()
            if (code.length < 8) return null
            return ChildProfile(
                id = obj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() },
                name = obj.optString("name", "Çocuğum").ifBlank { "Çocuğum" },
                familyCode = code
            )
        }
    }
}

/**
 * Master ON/OFF toggles for every parental-control feature, synced between Parent and Child.
 */
data class FeatureToggles(
    val settingsLockEnabled: Boolean = true,
    val appLimitsEnabled: Boolean = true,
    val dailyQuotaEnabled: Boolean = false,
    val schedulesEnabled: Boolean = false,
    val allowExtensionRequests: Boolean = true,
    val familyMessagesEnabled: Boolean = true,
    val safeZonesEnabled: Boolean = false,
    val locationHistoryEnabled: Boolean = true,
    val webFilterEnabled: Boolean = true,
    val newAppAlertEnabled: Boolean = true,
    val lockNewAppsUntilApproved: Boolean = false,
    val sosButtonEnabled: Boolean = true,
    val weeklyReportEnabled: Boolean = true,
    val lowBatteryAlertEnabled: Boolean = true,
    val tamperAlertEnabled: Boolean = true
) {
    fun enabledCount(): Int {
        var c = 0
        if (settingsLockEnabled) c++
        if (appLimitsEnabled) c++
        if (dailyQuotaEnabled) c++
        if (schedulesEnabled) c++
        if (allowExtensionRequests) c++
        if (familyMessagesEnabled) c++
        if (safeZonesEnabled) c++
        if (locationHistoryEnabled) c++
        if (webFilterEnabled) c++
        if (newAppAlertEnabled) c++
        if (lockNewAppsUntilApproved) c++
        if (sosButtonEnabled) c++
        if (weeklyReportEnabled) c++
        if (lowBatteryAlertEnabled) c++
        if (tamperAlertEnabled) c++
        return c
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("sl", settingsLockEnabled)
        put("al", appLimitsEnabled)
        put("dq", dailyQuotaEnabled)
        put("sc", schedulesEnabled)
        put("ex", allowExtensionRequests)
        put("fm", familyMessagesEnabled)
        put("sz", safeZonesEnabled)
        put("lh", locationHistoryEnabled)
        put("wf", webFilterEnabled)
        put("na", newAppAlertEnabled)
        put("ln", lockNewAppsUntilApproved)
        put("sos", sosButtonEnabled)
        put("wr", weeklyReportEnabled)
        put("lb", lowBatteryAlertEnabled)
        put("ta", tamperAlertEnabled)
    }

    companion object {
        fun fromJson(obj: JSONObject?): FeatureToggles {
            if (obj == null) return FeatureToggles()
            return FeatureToggles(
                settingsLockEnabled = obj.optBoolean("sl", true),
                appLimitsEnabled = obj.optBoolean("al", true),
                dailyQuotaEnabled = obj.optBoolean("dq", false),
                schedulesEnabled = obj.optBoolean("sc", false),
                allowExtensionRequests = obj.optBoolean("ex", true),
                familyMessagesEnabled = obj.optBoolean("fm", true),
                safeZonesEnabled = obj.optBoolean("sz", false),
                locationHistoryEnabled = obj.optBoolean("lh", true),
                webFilterEnabled = obj.optBoolean("wf", true),
                newAppAlertEnabled = obj.optBoolean("na", true),
                lockNewAppsUntilApproved = obj.optBoolean("ln", false),
                sosButtonEnabled = obj.optBoolean("sos", true),
                weeklyReportEnabled = obj.optBoolean("wr", true),
                lowBatteryAlertEnabled = obj.optBoolean("lb", true),
                tamperAlertEnabled = obj.optBoolean("ta", true)
            )
        }
    }
}

data class SafeZone(
    val id: String = "default",
    val enabled: Boolean = false,
    val name: String = "Ev",
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val radiusMeters: Int = 300
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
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
                id = obj.optString("id", "default").ifBlank { "default" },
                enabled = obj.optBoolean("enabled", false),
                name = obj.optString("name", "Ev").ifBlank { "Ev" },
                lat = obj.optDouble("lat", 0.0),
                lon = obj.optDouble("lon", 0.0),
                radiusMeters = obj.optInt("radius", 300).coerceIn(50, 10_000)
            )
        }
    }
}

data class ScheduleRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Uyku Saati",
    val enabled: Boolean = false,
    val startHour: Int = 22,
    val startMinute: Int = 0,
    val endHour: Int = 7,
    val endMinute: Int = 0,
    val daysOfWeek: Set<Int> = ALL_DAYS
) {
    fun formatRange(): String = "%02d:%02d - %02d:%02d".format(startHour, startMinute, endHour, endMinute)

    fun formatDays(): String {
        return when {
            daysOfWeek.size == 7 -> "Her Gün"
            daysOfWeek == WEEKDAYS -> "Hafta İçi"
            daysOfWeek == WEEKEND -> "Hafta Sonu"
            else -> {
                val names = listOf(
                    Calendar.MONDAY to "Pzt",
                    Calendar.TUESDAY to "Sal",
                    Calendar.WEDNESDAY to "Çar",
                    Calendar.THURSDAY to "Per",
                    Calendar.FRIDAY to "Cum",
                    Calendar.SATURDAY to "Cmt",
                    Calendar.SUNDAY to "Paz"
                )
                names.filter { it.first in daysOfWeek }.joinToString(", ") { it.second }
            }
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("enabled", enabled)
        put("sh", startHour)
        put("sm", startMinute)
        put("eh", endHour)
        put("em", endMinute)
        val arr = JSONArray()
        for (d in daysOfWeek) arr.put(d)
        put("days", arr)
    }

    companion object {
        val ALL_DAYS = setOf(
            Calendar.SUNDAY, Calendar.MONDAY, Calendar.TUESDAY,
            Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY
        )
        val WEEKDAYS = setOf(
            Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY
        )
        val WEEKEND = setOf(Calendar.SATURDAY, Calendar.SUNDAY)

        fun fromJson(obj: JSONObject?): ScheduleRule? {
            if (obj == null) return null
            val days = mutableSetOf<Int>()
            val arr = obj.optJSONArray("days")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val d = arr.optInt(i, -1)
                    if (d in Calendar.SUNDAY..Calendar.SATURDAY) days.add(d)
                }
            }
            return ScheduleRule(
                id = obj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() },
                name = obj.optString("name", "Uyku Saati").ifBlank { "Uyku Saati" },
                enabled = obj.optBoolean("enabled", false),
                startHour = obj.optInt("sh", 22).coerceIn(0, 23),
                startMinute = obj.optInt("sm", 0).coerceIn(0, 59),
                endHour = obj.optInt("eh", 7).coerceIn(0, 23),
                endMinute = obj.optInt("em", 0).coerceIn(0, 59),
                daysOfWeek = if (days.isEmpty()) ALL_DAYS else days
            )
        }
    }
}

data class DailyQuotaConfig(
    val enabled: Boolean = false,
    val weekdayMinutes: Int = 120,
    val weekendMinutes: Int = 180,
    val bonusMinutesToday: Int = 0,
    val bonusDate: String = ""
) {
    fun effectiveMinutes(isWeekend: Boolean, todayDate: String): Int {
        val base = if (isWeekend) weekendMinutes else weekdayMinutes
        val bonus = if (bonusDate == todayDate) bonusMinutesToday else 0
        return (base + bonus).coerceAtLeast(1)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("wd", weekdayMinutes)
        put("we", weekendMinutes)
        put("bm", bonusMinutesToday)
        put("bd", bonusDate)
    }

    companion object {
        fun fromJson(obj: JSONObject?): DailyQuotaConfig {
            if (obj == null) return DailyQuotaConfig()
            return DailyQuotaConfig(
                enabled = obj.optBoolean("enabled", false),
                weekdayMinutes = obj.optInt("wd", 120).coerceIn(10, 1440),
                weekendMinutes = obj.optInt("we", 180).coerceIn(10, 1440),
                bonusMinutesToday = obj.optInt("bm", 0).coerceAtLeast(0),
                bonusDate = obj.optString("bd", "")
            )
        }
    }
}

data class LocationPoint(
    val lat: Double,
    val lon: Double,
    val timeMs: Long,
    val label: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("lat", lat)
        put("lon", lon)
        put("ts", timeMs)
        if (label.isNotBlank()) put("lbl", label)
    }

    companion object {
        fun fromJson(obj: JSONObject?): LocationPoint? {
            if (obj == null) return null
            val lat = obj.optDouble("lat", 0.0)
            val lon = obj.optDouble("lon", 0.0)
            if (lat == 0.0 && lon == 0.0) return null
            return LocationPoint(
                lat = lat,
                lon = lon,
                timeMs = obj.optLong("ts", 0L),
                label = obj.optString("lbl", "")
            )
        }
    }
}

data class DailySummary(
    val date: String,
    val dayLabel: String,
    val minutes: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("d", date)
        put("l", dayLabel)
        put("m", minutes)
    }

    companion object {
        fun fromJson(obj: JSONObject?): DailySummary? {
            if (obj == null) return null
            val d = obj.optString("d", "")
            if (d.isBlank()) return null
            return DailySummary(
                date = d,
                dayLabel = obj.optString("l", d.takeLast(2)),
                minutes = obj.optLong("m", 0L).coerceAtLeast(0L)
            )
        }
    }
}

data class ExtensionRequest(
    val id: String = "",
    val packageName: String = "",
    val appName: String = "",
    val requestedMinutes: Int = 15,
    val timestampMs: Long = 0L,
    val active: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("pkg", packageName)
        put("name", appName)
        put("min", requestedMinutes)
        put("ts", timestampMs)
        put("active", active)
    }

    companion object {
        fun fromJson(obj: JSONObject?): ExtensionRequest {
            if (obj == null) return ExtensionRequest()
            return ExtensionRequest(
                id = obj.optString("id", ""),
                packageName = obj.optString("pkg", ""),
                appName = obj.optString("name", ""),
                requestedMinutes = obj.optInt("min", 15).coerceIn(5, 120),
                timestampMs = obj.optLong("ts", 0L),
                active = obj.optBoolean("active", false)
            )
        }
    }
}

data class PendingAppApproval(
    val packageName: String,
    val appName: String,
    val installedAtMs: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("pkg", packageName)
        put("name", appName)
        put("ts", installedAtMs)
    }

    companion object {
        fun fromJson(obj: JSONObject?): PendingAppApproval? {
            if (obj == null) return null
            val pkg = obj.optString("pkg", "")
            if (pkg.isBlank()) return null
            return PendingAppApproval(
                packageName = pkg,
                appName = obj.optString("name", pkg.substringAfterLast(".")),
                installedAtMs = obj.optLong("ts", 0L)
            )
        }
    }
}

data class ChildAlert(
    val id: String = UUID.randomUUID().toString(),
    val childName: String = "Çocuğum",
    val familyCode: String = "",
    val type: String = "",
    val title: String = "",
    val message: String = "",
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val packageName: String = "",
    val appName: String = "",
    val extraMinutes: Int = 0,
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("cn", childName)
        put("fc", familyCode)
        put("type", type)
        put("title", title)
        put("msg", message)
        put("lat", lat)
        put("lon", lon)
        put("pkg", packageName)
        put("an", appName)
        put("min", extraMinutes)
        put("ts", timestampMs)
    }

    companion object {
        const val TYPE_SOS = "SOS"
        const val TYPE_ZONE_ENTER = "ZONE_ENTER"
        const val TYPE_ZONE_EXIT = "ZONE_EXIT"
        const val TYPE_LOW_BATTERY = "LOW_BATTERY"
        const val TYPE_NEW_APP = "NEW_APP"
        const val TYPE_TAMPER = "TAMPER"
        const val TYPE_EXTENSION_REQUEST = "EXTENSION_REQUEST"
        const val TYPE_MESSAGE_READ = "MESSAGE_READ"

        fun fromJson(obj: JSONObject?): ChildAlert? {
            if (obj == null) return null
            val id = obj.optString("id", "")
            val type = obj.optString("type", "")
            if (id.isBlank() || type.isBlank()) return null
            return ChildAlert(
                id = id,
                childName = obj.optString("cn", "Çocuğum").ifBlank { "Çocuğum" },
                familyCode = obj.optString("fc", ""),
                type = type,
                title = obj.optString("title", "Güvenli Adımlar"),
                message = obj.optString("msg", ""),
                lat = obj.optDouble("lat", 0.0),
                lon = obj.optDouble("lon", 0.0),
                packageName = obj.optString("pkg", ""),
                appName = obj.optString("an", ""),
                extraMinutes = obj.optInt("min", 0),
                timestampMs = obj.optLong("ts", System.currentTimeMillis())
            )
        }
    }
}

data class PolicyConfig(
    val version: Long = 0L,
    val features: FeatureToggles = FeatureToggles(),
    val appLimitsMinutes: Map<String, Long> = emptyMap(),
    val dailyQuota: DailyQuotaConfig = DailyQuotaConfig(),
    val schedules: List<ScheduleRule> = emptyList(),
    val safeZones: List<SafeZone> = emptyList(),
    val blockedDomains: List<String> = emptyList(),
    val blockedCategories: Set<String> = emptySet(),
    val safeSearchDns: Boolean = true,
    val approvedPackages: Set<String> = emptySet(),
    val remoteLockUntilMs: Long = 0L,
    val remoteLockIndefinite: Boolean = false
) {
    fun isRemoteLocked(nowMs: Long): Boolean {
        return remoteLockIndefinite || nowMs < remoteLockUntilMs
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("version", version)
        put("features", features.toJson())

        val limitsObj = JSONObject()
        for ((pkg, mins) in appLimitsMinutes) {
            if (mins > 0L) limitsObj.put(pkg, mins)
        }
        put("limits", limitsObj)
        put("quota", dailyQuota.toJson())

        val schedArr = JSONArray()
        for (s in schedules) schedArr.put(s.toJson())
        put("schedules", schedArr)

        val zonesArr = JSONArray()
        for (z in safeZones) zonesArr.put(z.toJson())
        put("safeZones", zonesArr)

        val domainsArr = JSONArray()
        for (d in blockedDomains.distinct()) {
            if (d.isNotBlank()) domainsArr.put(d.trim().lowercase())
        }
        put("blockedDomains", domainsArr)

        val catArr = JSONArray()
        for (c in blockedCategories) {
            if (c.isNotBlank()) catArr.put(c)
        }
        put("blockedCats", catArr)
        put("safeSearchDns", safeSearchDns)

        val approvedArr = JSONArray()
        for (p in approvedPackages) {
            if (p.isNotBlank()) approvedArr.put(p)
        }
        put("approved", approvedArr)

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

            // Schedules (with v2 legacy "bedtime" migration)
            val schedList = mutableListOf<ScheduleRule>()
            val schedArr = obj.optJSONArray("schedules")
            if (schedArr != null) {
                for (i in 0 until schedArr.length()) {
                    ScheduleRule.fromJson(schedArr.optJSONObject(i))?.let { schedList.add(it) }
                }
            } else if (obj.has("bedtime")) {
                val b = obj.optJSONObject("bedtime")
                if (b != null) {
                    schedList.add(
                        ScheduleRule(
                            id = "legacy_bedtime",
                            name = "Uyku Saati",
                            enabled = b.optBoolean("enabled", false),
                            startHour = b.optInt("sh", 22).coerceIn(0, 23),
                            startMinute = b.optInt("sm", 0).coerceIn(0, 59),
                            endHour = b.optInt("eh", 7).coerceIn(0, 23),
                            endMinute = b.optInt("em", 0).coerceIn(0, 59),
                            daysOfWeek = ScheduleRule.ALL_DAYS
                        )
                    )
                }
            }

            // SafeZones (with v2 legacy "safeZone" migration)
            val zonesList = mutableListOf<SafeZone>()
            val zonesArr = obj.optJSONArray("safeZones")
            if (zonesArr != null) {
                for (i in 0 until zonesArr.length()) {
                    zonesArr.optJSONObject(i)?.let { zonesList.add(SafeZone.fromJson(it)) }
                }
            } else if (obj.has("safeZone")) {
                val z = obj.optJSONObject("safeZone")
                if (z != null && (z.optDouble("lat", 0.0) != 0.0 || z.optDouble("lon", 0.0) != 0.0)) {
                    zonesList.add(SafeZone.fromJson(z))
                }
            }

            val domainsList = mutableListOf<String>()
            val domainsArr = obj.optJSONArray("blockedDomains")
            if (domainsArr != null) {
                for (i in 0 until domainsArr.length()) {
                    val d = domainsArr.optString(i, "").trim().lowercase()
                    if (d.isNotEmpty() && !domainsList.contains(d)) domainsList.add(d)
                }
            }

            val catSet = mutableSetOf<String>()
            val catArr = obj.optJSONArray("blockedCats")
            if (catArr != null) {
                for (i in 0 until catArr.length()) {
                    val c = catArr.optString(i, "")
                    if (c.isNotBlank()) catSet.add(c)
                }
            }

            val approvedSet = mutableSetOf<String>()
            val approvedArr = obj.optJSONArray("approved")
            if (approvedArr != null) {
                for (i in 0 until approvedArr.length()) {
                    val p = approvedArr.optString(i, "")
                    if (p.isNotBlank()) approvedSet.add(p)
                }
            }

            val features = if (obj.has("features")) {
                FeatureToggles.fromJson(obj.optJSONObject("features"))
            } else {
                FeatureToggles(
                    schedulesEnabled = schedList.any { it.enabled },
                    safeZonesEnabled = zonesList.any { it.enabled }
                )
            }

            return PolicyConfig(
                version = obj.optLong("version", 0L),
                features = features,
                appLimitsMinutes = limitsMap,
                dailyQuota = DailyQuotaConfig.fromJson(obj.optJSONObject("quota")),
                schedules = schedList,
                safeZones = zonesList,
                blockedDomains = domainsList,
                blockedCategories = catSet,
                safeSearchDns = obj.optBoolean("safeSearchDns", true),
                approvedPackages = approvedSet,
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
    val insideZoneNames: List<String> = emptyList(),
    val nearestZoneText: String = "",
    val permissions: PermissionHealth = PermissionHealth(),
    val sos: SosAlert = SosAlert(),
    val pendingExtension: ExtensionRequest = ExtensionRequest(),
    val pendingNewApps: List<PendingAppApproval> = emptyList(),
    val apps: List<AppUsageItem> = emptyList(),
    val recentDomains: List<String> = emptyList(),
    val locationHistory: List<LocationPoint> = emptyList(),
    val weeklyHistory: List<DailySummary> = emptyList()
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
        put("szNear", nearestZoneText)

        val izArr = JSONArray()
        for (n in insideZoneNames) izArr.put(n)
        put("szIn", izArr)

        put("perms", permissions.toJson())
        put("sos", sos.toJson())
        put("ext", pendingExtension.toJson())

        val newAppsArr = JSONArray()
        for (p in pendingNewApps.take(10)) newAppsArr.put(p.toJson())
        put("newApps", newAppsArr)

        val appsArr = JSONArray()
        for (a in apps) appsArr.put(a.toJson())
        put("apps", appsArr)

        val domArr = JSONArray()
        for (d in recentDomains.take(15)) domArr.put(d)
        put("domains", domArr)

        val locHistArr = JSONArray()
        for (pt in locationHistory.takeLast(16)) locHistArr.put(pt.toJson())
        put("locHist", locHistArr)

        val wkArr = JSONArray()
        for (w in weeklyHistory.takeLast(7)) wkArr.put(w.toJson())
        put("weekly", wkArr)
    }

    companion object {
        fun fromJson(obj: JSONObject?): ChildStatus? {
            if (obj == null) return null
            val appsList = mutableListOf<AppUsageItem>()
            obj.optJSONArray("apps")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val parsed = AppUsageItem.fromJson(item)
                    if (parsed.packageName.isNotBlank()) appsList.add(parsed)
                }
            }
            val domainsList = mutableListOf<String>()
            obj.optJSONArray("domains")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val d = arr.optString(i, "")
                    if (d.isNotBlank()) domainsList.add(d)
                }
            }
            val inZones = mutableListOf<String>()
            obj.optJSONArray("szIn")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val z = arr.optString(i, "")
                    if (z.isNotBlank()) inZones.add(z)
                }
            }
            val newApps = mutableListOf<PendingAppApproval>()
            obj.optJSONArray("newApps")?.let { arr ->
                for (i in 0 until arr.length()) {
                    PendingAppApproval.fromJson(arr.optJSONObject(i))?.let { newApps.add(it) }
                }
            }
            val locHist = mutableListOf<LocationPoint>()
            obj.optJSONArray("locHist")?.let { arr ->
                for (i in 0 until arr.length()) {
                    LocationPoint.fromJson(arr.optJSONObject(i))?.let { locHist.add(it) }
                }
            }
            val weekly = mutableListOf<DailySummary>()
            obj.optJSONArray("weekly")?.let { arr ->
                for (i in 0 until arr.length()) {
                    DailySummary.fromJson(arr.optJSONObject(i))?.let { weekly.add(it) }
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
                insideZoneNames = inZones,
                nearestZoneText = obj.optString("szNear", ""),
                permissions = PermissionHealth.fromJson(obj.optJSONObject("perms")),
                sos = SosAlert.fromJson(obj.optJSONObject("sos")),
                pendingExtension = ExtensionRequest.fromJson(obj.optJSONObject("ext")),
                pendingNewApps = newApps,
                apps = appsList,
                recentDomains = domainsList,
                locationHistory = locHist,
                weeklyHistory = weekly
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
        const val TYPE_GRANT_BONUS_APP = "GRANT_BONUS_APP"
        const val TYPE_GRANT_BONUS_QUOTA = "GRANT_BONUS_QUOTA"
        const val TYPE_DENY_EXTENSION = "DENY_EXTENSION"
        const val TYPE_FAMILY_MESSAGE = "FAMILY_MESSAGE"
        const val TYPE_APPROVE_APP = "APPROVE_APP"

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

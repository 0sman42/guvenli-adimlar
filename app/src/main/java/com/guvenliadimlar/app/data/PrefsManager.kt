package com.guvenliadimlar.app.data

import android.content.Context
import android.content.SharedPreferences
import com.guvenliadimlar.app.model.ChildProfile
import com.guvenliadimlar.app.model.ChildStatus
import com.guvenliadimlar.app.model.DailySummary
import com.guvenliadimlar.app.model.ExtensionRequest
import com.guvenliadimlar.app.model.LocationPoint
import com.guvenliadimlar.app.model.PendingAppApproval
import com.guvenliadimlar.app.model.PermissionHealth
import com.guvenliadimlar.app.model.PolicyConfig
import com.guvenliadimlar.app.model.SosAlert
import com.guvenliadimlar.app.security.CryptoHelper
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var role: String
        get() = prefs.getString(KEY_ROLE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ROLE, value).apply()

    var familyCode: String
        get() = prefs.getString(KEY_FAMILY_CODE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_FAMILY_CODE, value.trim()).apply()

    var childName: String
        get() = (prefs.getString(KEY_CHILD_NAME, "Çocuğum") ?: "Çocuğum").ifBlank { "Çocuğum" }
        set(value) = prefs.edit().putString(KEY_CHILD_NAME, value.trim().ifBlank { "Çocuğum" }).apply()

    var lockSettings: Boolean
        get() = prefs.getBoolean(KEY_LOCK_SETTINGS, false)
        set(value) = prefs.edit().putBoolean(KEY_LOCK_SETTINGS, value).apply()

    var dnsFilterDesired: Boolean
        get() = prefs.getBoolean(KEY_DNS_DESIRED, false)
        set(value) = prefs.edit().putBoolean(KEY_DNS_DESIRED, value).apply()

    // Parent local feature / notification toggles
    var parentBgAlertsEnabled: Boolean
        get() = prefs.getBoolean(KEY_PARENT_BG_ALERTS, true)
        set(value) = prefs.edit().putBoolean(KEY_PARENT_BG_ALERTS, value).apply()

    var autoUpdateCheckEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_UPDATE, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_UPDATE, value).apply()

    var notifySos: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_SOS, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFY_SOS, value).apply()

    var notifySafeZone: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_ZONE, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFY_ZONE, value).apply()

    var notifyLowBattery: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_BAT, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFY_BAT, value).apply()

    var notifyNewApp: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_NEW_APP, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFY_NEW_APP, value).apply()

    var notifyTamper: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_TAMPER, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFY_TAMPER, value).apply()

    var notifyExtension: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_EXT, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFY_EXT, value).apply()

    var activeChildId: String
        get() = prefs.getString(KEY_ACTIVE_CHILD_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ACTIVE_CHILD_ID, value).apply()

    var lastLowBatteryAlertDate: String
        get() = prefs.getString(KEY_LAST_LOW_BAT_DATE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_LOW_BAT_DATE, value).apply()

    var lastExtensionRequestMs: Long
        get() = prefs.getLong(KEY_LAST_EXT_REQ_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_EXT_REQ_MS, value).apply()

    fun saveRoleSetup(role: String, familyCode: String, childName: String, pin: String? = null) {
        val cleanCode = familyCode.trim()
        val cleanName = childName.trim().ifBlank { "Çocuğum" }
        val editor = prefs.edit()
            .putString(KEY_ROLE, role)
            .putString(KEY_FAMILY_CODE, cleanCode)
            .putString(KEY_CHILD_NAME, cleanName)
        if (!pin.isNullOrBlank()) {
            val salt = CryptoHelper.generateSalt()
            val hash = CryptoHelper.hashPin(pin, salt)
            editor.putString(KEY_PIN_SALT, salt).putString(KEY_PIN_HASH, hash)
        }
        editor.commit()

        if (role == "parent") {
            val profile = ChildProfile(name = cleanName, familyCode = cleanCode)
            addOrUpdateChildProfile(profile)
            activeChildId = profile.id
        }
    }

    // =========================================================================
    // MULTI-CHILD PROFILES (PARENT)
    // =========================================================================
    fun getChildProfiles(): List<ChildProfile> {
        val raw = prefs.getString(KEY_CHILD_PROFILES, null)
        val list = mutableListOf<ChildProfile>()
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    ChildProfile.fromJson(arr.optJSONObject(i))?.let { list.add(it) }
                }
            } catch (_: Exception) {}
        }
        // Auto-migrate legacy single familyCode
        if (list.isEmpty() && role == "parent" && familyCode.length >= 8) {
            val migrated = ChildProfile(id = "legacy", name = childName, familyCode = familyCode)
            list.add(migrated)
            saveChildProfiles(list)
            activeChildId = migrated.id
        }
        return list
    }

    fun saveChildProfiles(profiles: List<ChildProfile>) {
        val arr = JSONArray()
        for (p in profiles) arr.put(p.toJson())
        prefs.edit().putString(KEY_CHILD_PROFILES, arr.toString()).apply()
    }

    fun addOrUpdateChildProfile(profile: ChildProfile) {
        val list = getChildProfiles().toMutableList()
        val existingIdx = list.indexOfFirst { it.familyCode == profile.familyCode }
        if (existingIdx >= 0) {
            list[existingIdx] = list[existingIdx].copy(name = profile.name)
        } else {
            list.add(profile)
        }
        saveChildProfiles(list)
    }

    fun removeChildProfile(id: String) {
        val remaining = getChildProfiles().filterNot { it.id == id }
        saveChildProfiles(remaining)
        if (activeChildId == id) {
            activeChildId = remaining.firstOrNull()?.id ?: ""
        }
    }

    fun getActiveChildProfile(): ChildProfile? {
        val profiles = getChildProfiles()
        if (profiles.isEmpty()) return null
        return profiles.find { it.id == activeChildId } ?: profiles.first().also {
            activeChildId = it.id
        }
    }

    // =========================================================================
    // PIN MANAGEMENT
    // =========================================================================
    fun hasPin(): Boolean {
        val salt = prefs.getString(KEY_PIN_SALT, "") ?: ""
        val hash = prefs.getString(KEY_PIN_HASH, "") ?: ""
        return salt.isNotBlank() && hash.isNotBlank()
    }

    fun checkPin(pin: String): Boolean {
        val salt = prefs.getString(KEY_PIN_SALT, "") ?: ""
        val hash = prefs.getString(KEY_PIN_HASH, "") ?: ""
        return CryptoHelper.verifyPin(pin, salt, hash)
    }

    // =========================================================================
    // PER-FAMILY-CODE STORAGE
    // =========================================================================
    private fun scopedKey(base: String, code: String): String {
        val clean = code.trim()
        return if (clean.isEmpty()) base else "${base}_$clean"
    }

    fun getPolicyConfig(code: String = familyCode): PolicyConfig {
        val raw = prefs.getString(scopedKey(KEY_POLICY_JSON, code), null)
            ?: prefs.getString(KEY_POLICY_JSON, null)
            ?: return PolicyConfig()
        return try {
            PolicyConfig.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            PolicyConfig()
        }
    }

    fun savePolicyConfig(policy: PolicyConfig, code: String = familyCode) {
        prefs.edit().putString(scopedKey(KEY_POLICY_JSON, code), policy.toJson().toString()).apply()
    }

    fun getLastChildStatus(code: String = familyCode): ChildStatus? {
        val raw = prefs.getString(scopedKey(KEY_LAST_STATUS_JSON, code), null)
            ?: return null
        return try {
            ChildStatus.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            null
        }
    }

    fun saveLastChildStatus(status: ChildStatus, code: String = familyCode) {
        prefs.edit().putString(scopedKey(KEY_LAST_STATUS_JSON, code), status.toJson().toString()).apply()
    }

    fun getSosAlert(code: String = familyCode): SosAlert {
        val raw = prefs.getString(scopedKey(KEY_SOS_JSON, code), null) ?: return SosAlert()
        return try {
            SosAlert.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            SosAlert()
        }
    }

    fun saveSosAlert(sos: SosAlert, code: String = familyCode) {
        prefs.edit().putString(scopedKey(KEY_SOS_JSON, code), sos.toJson().toString()).apply()
    }

    fun getPendingExtension(code: String = familyCode): ExtensionRequest {
        val raw = prefs.getString(scopedKey(KEY_EXT_JSON, code), null) ?: return ExtensionRequest()
        return try {
            ExtensionRequest.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            ExtensionRequest()
        }
    }

    fun savePendingExtension(req: ExtensionRequest, code: String = familyCode) {
        prefs.edit().putString(scopedKey(KEY_EXT_JSON, code), req.toJson().toString()).apply()
    }

    // =========================================================================
    // CHILD DEVICE STATE (LOCATION, HISTORY, WEEKLY, NEW APPS, TAMPER)
    // =========================================================================
    fun saveLastKnownLocation(lat: Double, lon: Double, accuracy: Float, timeMs: Long) {
        if (lat == 0.0 && lon == 0.0) return
        prefs.edit()
            .putString(KEY_LAST_LAT, lat.toString())
            .putString(KEY_LAST_LON, lon.toString())
            .putFloat(KEY_LAST_ACC, accuracy)
            .putLong(KEY_LAST_LOC_TIME, timeMs)
            .apply()
    }

    fun getLastKnownLocation(): StoredLocation? {
        val lat = prefs.getString(KEY_LAST_LAT, null)?.toDoubleOrNull() ?: return null
        val lon = prefs.getString(KEY_LAST_LON, null)?.toDoubleOrNull() ?: return null
        val acc = prefs.getFloat(KEY_LAST_ACC, 0f)
        val ts = prefs.getLong(KEY_LAST_LOC_TIME, 0L)
        if (lat == 0.0 && lon == 0.0) return null
        return StoredLocation(lat, lon, acc, ts)
    }

    fun getInsideZoneIds(): Set<String> {
        return prefs.getStringSet(KEY_INSIDE_ZONES, emptySet())?.toSet() ?: emptySet()
    }

    fun saveInsideZoneIds(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_INSIDE_ZONES, ids).apply()
    }

    fun getLocationHistoryToday(): List<LocationPoint> {
        val today = todayDateStr()
        val storedDate = prefs.getString(KEY_LOC_HIST_DATE, "") ?: ""
        if (storedDate != today) return emptyList()
        val raw = prefs.getString(KEY_LOC_HIST_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    LocationPoint.fromJson(arr.optJSONObject(i))?.let { add(it) }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addLocationBreadcrumb(point: LocationPoint) {
        val today = todayDateStr()
        val list = getLocationHistoryToday().toMutableList()
        list.add(point)
        val capped = list.takeLast(16)
        val arr = JSONArray()
        for (p in capped) arr.put(p.toJson())
        prefs.edit()
            .putString(KEY_LOC_HIST_DATE, today)
            .putString(KEY_LOC_HIST_JSON, arr.toString())
            .apply()
    }

    fun getWeeklyHistory(): List<DailySummary> {
        val raw = prefs.getString(KEY_WEEKLY_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    DailySummary.fromJson(arr.optJSONObject(i))?.let { add(it) }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun updateWeeklyToday(totalMinutes: Long) {
        val today = todayDateStr()
        val dayLbl = SimpleDateFormat("EEE", Locale("tr")).format(Date()).take(3)
        val list = getWeeklyHistory().toMutableList()
        val idx = list.indexOfFirst { it.date == today }
        val entry = DailySummary(today, dayLbl, totalMinutes)
        if (idx >= 0) list[idx] = entry else list.add(entry)
        val capped = list.takeLast(7)
        val arr = JSONArray()
        for (item in capped) arr.put(item.toJson())
        prefs.edit().putString(KEY_WEEKLY_JSON, arr.toString()).apply()
    }

    @Synchronized
    fun getPendingApprovalApps(): List<PendingAppApproval> {
        val raw = prefs.getString(KEY_PENDING_APPS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    PendingAppApproval.fromJson(arr.optJSONObject(i))?.let { add(it) }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun addPendingApprovalApp(item: PendingAppApproval) {
        val list = getPendingApprovalApps().toMutableList()
        if (list.none { it.packageName == item.packageName }) {
            list.add(item)
        }
        savePendingApprovalApps(list.takeLast(15))
    }

    @Synchronized
    fun removePendingApprovalApp(pkg: String) {
        val list = getPendingApprovalApps().filterNot { it.packageName == pkg }
        savePendingApprovalApps(list)
    }

    private fun savePendingApprovalApps(list: List<PendingAppApproval>) {
        val arr = JSONArray()
        for (item in list) arr.put(item.toJson())
        prefs.edit().putString(KEY_PENDING_APPS, arr.toString()).apply()
    }

    fun getLastTamperSnapshot(): PermissionHealth? {
        val raw = prefs.getString(KEY_TAMPER_SNAP, null) ?: return null
        return try {
            PermissionHealth.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            null
        }
    }

    fun saveLastTamperSnapshot(health: PermissionHealth) {
        prefs.edit().putString(KEY_TAMPER_SNAP, health.toJson().toString()).apply()
    }

    @Synchronized
    fun isCommandProcessed(id: String): Boolean = getProcessedCommandIds().contains(id)

    @Synchronized
    fun markCommandProcessed(id: String) {
        val list = getProcessedCommandIds().toMutableList()
        if (!list.contains(id)) list.add(id)
        val trimmed = if (list.size > 100) list.takeLast(100) else list
        val arr = JSONArray()
        for (item in trimmed) arr.put(item)
        prefs.edit().putString(KEY_PROCESSED_CMDS, arr.toString()).apply()
    }

    private fun getProcessedCommandIds(): List<String> {
        val raw = prefs.getString(KEY_PROCESSED_CMDS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i, "")
                    if (v.isNotBlank()) add(v)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun recordRecentDomain(domain: String) {
        val clean = domain.trim().lowercase()
        if (clean.isEmpty()) return
        val list = getRecentDomains().toMutableList()
        list.remove(clean)
        list.add(0, clean)
        val arr = JSONArray()
        for (d in list.take(15)) arr.put(d)
        prefs.edit().putString(KEY_RECENT_DOMAINS, arr.toString()).apply()
    }

    fun getRecentDomains(): List<String> {
        val raw = prefs.getString(KEY_RECENT_DOMAINS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val d = arr.optString(i, "")
                    if (d.isNotBlank()) add(d)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Synchronous commit prevents race condition with onDestroy/onTaskRemoved auto-restart.
     */
    fun clearAllSync() {
        prefs.edit().clear().commit()
    }

    data class StoredLocation(
        val lat: Double,
        val lon: Double,
        val accuracyMeters: Float,
        val timeMs: Long
    )

    companion object {
        private const val PREFS_NAME = "guvenli_prefs_v2"
        private const val KEY_ROLE = "role"
        private const val KEY_FAMILY_CODE = "family_code"
        private const val KEY_CHILD_NAME = "child_name"
        private const val KEY_CHILD_PROFILES = "child_profiles"
        private const val KEY_ACTIVE_CHILD_ID = "active_child_id"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_LOCK_SETTINGS = "lock_settings"
        private const val KEY_DNS_DESIRED = "dns_desired"
        private const val KEY_PARENT_BG_ALERTS = "parent_bg_alerts"
        private const val KEY_AUTO_UPDATE = "auto_update_check"
        private const val KEY_NOTIFY_SOS = "notify_sos"
        private const val KEY_NOTIFY_ZONE = "notify_zone"
        private const val KEY_NOTIFY_BAT = "notify_bat"
        private const val KEY_NOTIFY_NEW_APP = "notify_new_app"
        private const val KEY_NOTIFY_TAMPER = "notify_tamper"
        private const val KEY_NOTIFY_EXT = "notify_ext"
        private const val KEY_POLICY_JSON = "policy_json"
        private const val KEY_LAST_STATUS_JSON = "last_status_json"
        private const val KEY_SOS_JSON = "sos_json"
        private const val KEY_EXT_JSON = "ext_json"
        private const val KEY_LAST_LAT = "last_lat"
        private const val KEY_LAST_LON = "last_lon"
        private const val KEY_LAST_ACC = "last_acc"
        private const val KEY_LAST_LOC_TIME = "last_loc_time"
        private const val KEY_INSIDE_ZONES = "inside_zones"
        private const val KEY_LOC_HIST_DATE = "loc_hist_date"
        private const val KEY_LOC_HIST_JSON = "loc_hist_json"
        private const val KEY_WEEKLY_JSON = "weekly_json"
        private const val KEY_PENDING_APPS = "pending_apps"
        private const val KEY_TAMPER_SNAP = "tamper_snap"
        private const val KEY_LAST_LOW_BAT_DATE = "last_low_bat_date"
        private const val KEY_LAST_EXT_REQ_MS = "last_ext_req_ms"
        private const val KEY_PROCESSED_CMDS = "processed_cmds"
        private const val KEY_RECENT_DOMAINS = "recent_domains"

        fun todayDateStr(): String {
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        }
    }
}

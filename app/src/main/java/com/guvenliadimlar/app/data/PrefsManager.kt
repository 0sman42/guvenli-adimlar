package com.guvenliadimlar.app.data

import android.content.Context
import android.content.SharedPreferences
import com.guvenliadimlar.app.model.ChildStatus
import com.guvenliadimlar.app.model.PolicyConfig
import com.guvenliadimlar.app.model.SosAlert
import com.guvenliadimlar.app.security.CryptoHelper
import org.json.JSONArray
import org.json.JSONObject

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

    var lastSafeZoneBreached: Boolean
        get() = prefs.getBoolean(KEY_LAST_SZ_BREACHED, false)
        set(value) = prefs.edit().putBoolean(KEY_LAST_SZ_BREACHED, value).apply()

    fun saveRoleSetup(role: String, familyCode: String, childName: String, pin: String? = null) {
        val editor = prefs.edit()
            .putString(KEY_ROLE, role)
            .putString(KEY_FAMILY_CODE, familyCode.trim())
            .putString(KEY_CHILD_NAME, childName.trim().ifBlank { "Çocuğum" })
        if (!pin.isNullOrBlank()) {
            val salt = CryptoHelper.generateSalt()
            val hash = CryptoHelper.hashPin(pin, salt)
            editor.putString(KEY_PIN_SALT, salt).putString(KEY_PIN_HASH, hash)
        }
        editor.commit()
    }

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

    fun getPolicyConfig(): PolicyConfig {
        val raw = prefs.getString(KEY_POLICY_JSON, null) ?: return PolicyConfig()
        return try {
            PolicyConfig.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            PolicyConfig()
        }
    }

    fun savePolicyConfig(policy: PolicyConfig) {
        prefs.edit().putString(KEY_POLICY_JSON, policy.toJson().toString()).apply()
    }

    fun getLastChildStatus(): ChildStatus? {
        val raw = prefs.getString(KEY_LAST_STATUS_JSON, null) ?: return null
        return try {
            ChildStatus.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            null
        }
    }

    fun saveLastChildStatus(status: ChildStatus) {
        prefs.edit().putString(KEY_LAST_STATUS_JSON, status.toJson().toString()).apply()
    }

    fun getSosAlert(): SosAlert {
        val raw = prefs.getString(KEY_SOS_JSON, null) ?: return SosAlert()
        return try {
            SosAlert.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            SosAlert()
        }
    }

    fun saveSosAlert(sos: SosAlert) {
        prefs.edit().putString(KEY_SOS_JSON, sos.toJson().toString()).apply()
    }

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

    @Synchronized
    fun isCommandProcessed(id: String): Boolean {
        return getProcessedCommandIds().contains(id)
    }

    @Synchronized
    fun markCommandProcessed(id: String) {
        val list = getProcessedCommandIds().toMutableList()
        if (!list.contains(id)) {
            list.add(id)
        }
        val trimmed = if (list.size > 50) list.takeLast(50) else list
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
        val capped = list.take(20)
        val arr = JSONArray()
        for (d in capped) arr.put(d)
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
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_LOCK_SETTINGS = "lock_settings"
        private const val KEY_DNS_DESIRED = "dns_desired"
        private const val KEY_LAST_SZ_BREACHED = "last_sz_breached"
        private const val KEY_POLICY_JSON = "policy_json"
        private const val KEY_LAST_STATUS_JSON = "last_status_json"
        private const val KEY_SOS_JSON = "sos_json"
        private const val KEY_LAST_LAT = "last_lat"
        private const val KEY_LAST_LON = "last_lon"
        private const val KEY_LAST_ACC = "last_acc"
        private const val KEY_LAST_LOC_TIME = "last_loc_time"
        private const val KEY_PROCESSED_CMDS = "processed_cmds"
        private const val KEY_RECENT_DOMAINS = "recent_domains"
    }
}

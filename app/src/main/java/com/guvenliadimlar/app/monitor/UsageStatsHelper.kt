package com.guvenliadimlar.app.monitor

import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.guvenliadimlar.app.model.AppUsageItem
import com.guvenliadimlar.app.model.PermissionHealth
import com.guvenliadimlar.app.receiver.SafetyDeviceAdminReceiver
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

object UsageStatsHelper {

    @Volatile
    private var lastForegroundPkg: String? = null

    @Volatile
    private var lastEventTimeMs: Long = 0L

    private val appNameCache = ConcurrentHashMap<String, String>()

    @Volatile
    private var cachedLauncherPkgs: Set<String>? = null

    fun getAppName(context: Context, pkg: String): String {
        return appNameCache.getOrPut(pkg) {
            try {
                val pm = context.packageManager
                val info = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(info).toString()
            } catch (_: Exception) {
                pkg.substringAfterLast(".")
            }
        }
    }

    fun getLauncherPackages(context: Context): Set<String> {
        cachedLauncherPkgs?.let { return it }
        val result = mutableSetOf<String>()
        try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = context.packageManager.queryIntentActivities(intent, 0)
            for (ri in resolved) {
                ri.activityInfo?.packageName?.let { result.add(it) }
            }
        } catch (_: Exception) {}
        if (result.isNotEmpty()) {
            cachedLauncherPkgs = result
        }
        return result
    }

    fun hasUsageStatsPermission(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Tracks the true current foreground app by caching the last MOVE_TO_FOREGROUND event.
     * Fixes the v1 bug where staying in one app > 10s caused getForegroundApp() to return null.
     */
    fun getForegroundApp(context: Context): String? {
        if (!hasUsageStatsPermission(context)) return null
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isInteractive) {
            lastForegroundPkg = null
            return null
        }

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val begin = if (lastEventTimeMs > 0L) {
            (lastEventTimeMs - 2_000L).coerceAtLeast(now - 60 * 60_000L)
        } else {
            now - 30 * 60_000L
        }

        try {
            val events = usm.queryEvents(begin, now)
            val event = UsageEvents.Event()
            var maxSeenTs = lastEventTimeMs
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.timeStamp > maxSeenTs) maxSeenTs = event.timeStamp
                @Suppress("DEPRECATION")
                when (event.eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND,
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        if (!event.packageName.isNullOrBlank()) {
                            lastForegroundPkg = event.packageName
                        }
                    }
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                    UsageEvents.Event.KEYGUARD_SHOWN -> {
                        lastForegroundPkg = null
                    }
                }
            }
            if (maxSeenTs > lastEventTimeMs) lastEventTimeMs = maxSeenTs
        } catch (_: Exception) {
            // Keep last known foreground app on transient UsageStats error
        }
        return lastForegroundPkg
    }

    /**
     * Computes today's foreground usage accurately from UsageEvents, avoiding double-counting
     * bugs common with UsageStatsManager.queryUsageStats(INTERVAL_DAILY, ...).
     */
    fun getDailyUsage(context: Context, includePackages: Set<String> = emptySet()): List<AppUsageItem> {
        if (!hasUsageStatsPermission(context)) return emptyList()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dayStart = cal.timeInMillis
        val launchers = getLauncherPackages(context)

        val msByPkg = mutableMapOf<String, Long>()
        var currentPkg: String? = null
        var currentStartMs = 0L

        try {
            val events = usm.queryEvents(dayStart, now)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val ts = event.timeStamp
                val pkg = event.packageName
                @Suppress("DEPRECATION")
                when (event.eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND,
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        if (currentPkg != null && currentStartMs > 0L && ts > currentStartMs) {
                            msByPkg[currentPkg!!] = (msByPkg[currentPkg!!] ?: 0L) + (ts - currentStartMs)
                        }
                        if (!pkg.isNullOrBlank()) {
                            currentPkg = pkg
                            currentStartMs = ts
                        } else {
                            currentPkg = null
                            currentStartMs = 0L
                        }
                    }
                    UsageEvents.Event.MOVE_TO_BACKGROUND,
                    UsageEvents.Event.ACTIVITY_PAUSED -> {
                        if (currentPkg != null && pkg == currentPkg && currentStartMs > 0L && ts > currentStartMs) {
                            msByPkg[currentPkg!!] = (msByPkg[currentPkg!!] ?: 0L) + (ts - currentStartMs)
                            currentPkg = null
                            currentStartMs = 0L
                        }
                    }
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                    UsageEvents.Event.KEYGUARD_SHOWN -> {
                        if (currentPkg != null && currentStartMs > 0L && ts > currentStartMs) {
                            msByPkg[currentPkg!!] = (msByPkg[currentPkg!!] ?: 0L) + (ts - currentStartMs)
                        }
                        currentPkg = null
                        currentStartMs = 0L
                    }
                }
            }

            // Include ongoing active session if screen is currently interactive
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.isInteractive && currentPkg != null && currentStartMs > 0L && now > currentStartMs) {
                msByPkg[currentPkg!!] = (msByPkg[currentPkg!!] ?: 0L) + (now - currentStartMs)
            }
        } catch (_: Exception) {}

        // Fallback if UsageEvents returned nothing (rare OEM quirk)
        if (msByPkg.isEmpty()) {
            try {
                val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, dayStart, now)
                for (s in stats) {
                    if (s.totalTimeInForeground >= 30_000L && s.lastTimeUsed >= dayStart) {
                        val prev = msByPkg[s.packageName] ?: 0L
                        if (s.totalTimeInForeground > prev) {
                            msByPkg[s.packageName] = s.totalTimeInForeground
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        // Ensure explicitly limited apps appear even if used 0 seconds today
        val allPackages = msByPkg.keys + includePackages
        return allPackages
            .filter { pkg ->
                pkg != context.packageName &&
                    !launchers.contains(pkg) &&
                    !pkg.contains("systemui") &&
                    !pkg.contains("launcher", ignoreCase = true)
            }
            .mapNotNull { pkg ->
                val sec = (msByPkg[pkg] ?: 0L) / 1000L
                if (sec >= 30L || includePackages.contains(pkg)) {
                    AppUsageItem(pkg, getAppName(context, pkg), sec)
                } else {
                    null
                }
            }
            .sortedByDescending { it.usedSeconds }
    }

    fun getPermissionHealth(context: Context, isDnsVpnActive: Boolean): PermissionHealth {
        val locFine = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val locBg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            locFine
        }
        val usageStats = hasUsageStatsPermission(context)
        val overlay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryUnrestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } else {
            true
        }
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val adminComponent = ComponentName(context, SafetyDeviceAdminReceiver::class.java)
        val deviceAdmin = dpm.isAdminActive(adminComponent)

        return PermissionHealth(
            locationFine = locFine,
            locationBackground = locBg,
            usageStats = usageStats,
            overlay = overlay,
            batteryUnrestricted = batteryUnrestricted,
            deviceAdmin = deviceAdmin,
            dnsVpnActive = isDnsVpnActive
        )
    }
}

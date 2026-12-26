package com.guvenliadimlar.app.monitor

import com.guvenliadimlar.app.model.BedtimeSchedule
import com.guvenliadimlar.app.model.PolicyConfig
import java.util.concurrent.ConcurrentHashMap

enum class LockScope {
    SETTINGS,
    APP_LIMIT,
    SCHEDULE_OR_REMOTE
}

data class EnforcementDecision(
    val shouldLock: Boolean,
    val scope: LockScope? = null,
    val title: String = "",
    val message: String = "",
    val targetPackage: String? = null,
    val requirePinToUnlock: Boolean = true
) {
    companion object {
        val ALLOW = EnforcementDecision(shouldLock = false)
    }
}

/**
 * Pure Kotlin policy enforcement engine with isolated PIN temporary-unlock scopes.
 * Zero Android framework dependencies so all rules are thoroughly JVM unit-tested.
 */
class PolicyEnforcer {

    @Volatile
    private var settingsUnlockedUntilMs: Long = 0L

    @Volatile
    private var scheduleUnlockedUntilMs: Long = 0L

    private val appUnlockedUntilMap = ConcurrentHashMap<String, Long>()

    fun grantTemporaryUnlock(
        scope: LockScope,
        targetPackage: String?,
        nowMs: Long,
        durationMs: Long = DEFAULT_UNLOCK_DURATION_MS
    ) {
        val until = nowMs + durationMs
        when (scope) {
            LockScope.SETTINGS -> settingsUnlockedUntilMs = until
            LockScope.SCHEDULE_OR_REMOTE -> scheduleUnlockedUntilMs = until
            LockScope.APP_LIMIT -> {
                if (!targetPackage.isNullOrBlank()) {
                    appUnlockedUntilMap[targetPackage] = until
                }
            }
        }
    }

    fun clearAllUnlocks() {
        settingsUnlockedUntilMs = 0L
        scheduleUnlockedUntilMs = 0L
        appUnlockedUntilMap.clear()
    }

    fun evaluate(
        foregroundPkg: String?,
        ownPackage: String,
        launcherPackages: Set<String>,
        appLabelResolver: (String) -> String,
        nowMs: Long,
        currentHour: Int,
        currentMinute: Int,
        lockSettings: Boolean,
        policy: PolicyConfig,
        usageSecondsByPkg: Map<String, Long>
    ): EnforcementDecision {
        if (foregroundPkg.isNullOrBlank()) return EnforcementDecision.ALLOW
        if (foregroundPkg == ownPackage) return EnforcementDecision.ALLOW
        if (launcherPackages.contains(foregroundPkg)) return EnforcementDecision.ALLOW
        val lower = foregroundPkg.lowercase()
        if (lower.contains("systemui") || lower.contains("launcher")) return EnforcementDecision.ALLOW

        // 1. Anti-tamper lock on Settings / Package Installers / OEM security centers
        if (lockSettings && isProtectedSettingsPackage(lower) && nowMs > settingsUnlockedUntilMs) {
            return EnforcementDecision(
                shouldLock = true,
                scope = LockScope.SETTINGS,
                title = "🔒 Telefon Ayarları Kilitli",
                message = "Güvenli Adımlar uygulamasının kapatılmasını veya silinmesini önlemek için Ayarlar ve yükleyici ekranı Ebeveyn PIN şifresi ile korunmaktadır.",
                targetPackage = foregroundPkg,
                requirePinToUnlock = true
            )
        }

        // Essential calling / emergency apps stay usable during remote lock & bedtime
        if (isEssentialPackage(lower)) {
            return EnforcementDecision.ALLOW
        }

        // 2. Remote instant lock from Parent
        if (policy.isRemoteLocked(nowMs) && nowMs > scheduleUnlockedUntilMs) {
            val detail = if (policy.remoteLockIndefinite) {
                "Ebeveyniniz cihazı uzaktan kilitledi. Kilidi açmak için Ebeveyn PIN şifresi gerekir."
            } else {
                val minsLeft = ((policy.remoteLockUntilMs - nowMs + 59_999L) / 60_000L).coerceAtLeast(1L)
                "Ebeveyniniz cihazı uzaktan kilitledi. Kalan süre: yaklaşık $minsLeft dakika."
            }
            return EnforcementDecision(
                shouldLock = true,
                scope = LockScope.SCHEDULE_OR_REMOTE,
                title = "🔐 Cihaz Uzaktan Kilitlendi",
                message = detail,
                targetPackage = foregroundPkg,
                requirePinToUnlock = true
            )
        }

        // 3. Bedtime / Study schedule lock
        if (isInBedtime(policy.bedtime, currentHour, currentMinute) && nowMs > scheduleUnlockedUntilMs) {
            return EnforcementDecision(
                shouldLock = true,
                scope = LockScope.SCHEDULE_OR_REMOTE,
                title = "🌙 Uyku / Ders Saati Kilidi",
                message = "Planlanan kilit saatleri (${policy.bedtime.formatRange()}) içindesiniz. Acil aramalar dışında uygulamalar geçici olarak kapalıdır.",
                targetPackage = foregroundPkg,
                requirePinToUnlock = true
            )
        }

        // 4. Per-app daily time limit
        val maxMinutes = policy.appLimitsMinutes[foregroundPkg]
        if (maxMinutes != null && maxMinutes > 0L) {
            val usedSeconds = usageSecondsByPkg[foregroundPkg] ?: 0L
            val appUnlockUntil = appUnlockedUntilMap[foregroundPkg] ?: 0L
            if (usedSeconds >= maxMinutes * 60L && nowMs > appUnlockUntil) {
                val appName = appLabelResolver(foregroundPkg)
                return EnforcementDecision(
                    shouldLock = true,
                    scope = LockScope.APP_LIMIT,
                    title = "⏰ Süre Sınırı Doldu",
                    message = "$appName için günlük $maxMinutes dakika kullanım süreniz dolmuştur.",
                    targetPackage = foregroundPkg,
                    requirePinToUnlock = true
                )
            }
        }

        return EnforcementDecision.ALLOW
    }

    companion object {
        const val DEFAULT_UNLOCK_DURATION_MS = 5 * 60_000L

        val PROTECTED_SETTINGS_PACKAGES = setOf(
            "com.android.settings",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.securitycenter",
            "com.miui.packageinstaller",
            "com.coloros.safecenter",
            "com.oplus.safecenter",
            "com.huawei.systemmanager",
            "com.iqoo.secure",
            "com.vivo.permissionmanager"
        )

        private val ESSENTIAL_KEYWORDS = listOf(
            "dialer",
            "telecom",
            "incallui",
            "emergency",
            "com.android.phone",
            "com.samsung.android.app.contacts",
            "com.google.android.contacts",
            "com.android.contacts"
        )

        fun isProtectedSettingsPackage(pkgLower: String): Boolean {
            return pkgLower in PROTECTED_SETTINGS_PACKAGES || pkgLower.contains("packageinstaller")
        }

        fun isEssentialPackage(pkgLower: String): Boolean {
            return ESSENTIAL_KEYWORDS.any { pkgLower.contains(it) }
        }

        fun isInBedtime(schedule: BedtimeSchedule, hour: Int, minute: Int): Boolean {
            if (!schedule.enabled) return false
            val nowMins = hour * 60 + minute
            val startMins = schedule.startHour * 60 + schedule.startMinute
            val endMins = schedule.endHour * 60 + schedule.endMinute
            if (startMins == endMins) return false
            return if (startMins < endMins) {
                // Same-day window (e.g., 14:00 - 16:00)
                nowMins in startMins until endMins
            } else {
                // Overnight wraparound window (e.g., 22:00 - 07:00)
                nowMins >= startMins || nowMins < endMins
            }
        }
    }
}

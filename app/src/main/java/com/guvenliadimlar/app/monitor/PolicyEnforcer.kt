package com.guvenliadimlar.app.monitor

import com.guvenliadimlar.app.model.PolicyConfig
import com.guvenliadimlar.app.model.ScheduleRule
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

enum class LockScope {
    SETTINGS,
    APP_LIMIT,
    DAILY_QUOTA,
    SCHEDULE_OR_REMOTE,
    NEW_APP
}

data class EnforcementDecision(
    val shouldLock: Boolean,
    val scope: LockScope? = null,
    val title: String = "",
    val message: String = "",
    val targetPackage: String? = null,
    val requirePinToUnlock: Boolean = true,
    val allowExtensionRequest: Boolean = false
) {
    companion object {
        val ALLOW = EnforcementDecision(shouldLock = false)
    }
}

/**
 * Pure Kotlin policy enforcement engine honoring every FeatureToggle, multi-schedule rules,
 * weekday/weekend total daily quotas, new-app approvals, bonus minutes, and isolated PIN unlock scopes.
 */
class PolicyEnforcer {

    @Volatile
    private var settingsUnlockedUntilMs: Long = 0L

    @Volatile
    private var scheduleUnlockedUntilMs: Long = 0L

    @Volatile
    private var quotaUnlockedUntilMs: Long = 0L

    private val appUnlockedUntilMap = ConcurrentHashMap<String, Long>()
    private val newAppUnlockedUntilMap = ConcurrentHashMap<String, Long>()

    @Volatile
    private var bonusDate: String = ""
    private val appBonusMinutesMap = ConcurrentHashMap<String, Int>()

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
            LockScope.DAILY_QUOTA -> quotaUnlockedUntilMs = until
            LockScope.APP_LIMIT -> {
                if (!targetPackage.isNullOrBlank()) {
                    appUnlockedUntilMap[targetPackage] = until
                }
            }
            LockScope.NEW_APP -> {
                if (!targetPackage.isNullOrBlank()) {
                    newAppUnlockedUntilMap[targetPackage] = until
                }
            }
        }
    }

    fun grantAppBonusMinutes(pkg: String, extraMinutes: Int, todayDate: String) {
        if (pkg.isBlank() || extraMinutes <= 0) return
        if (bonusDate != todayDate) {
            appBonusMinutesMap.clear()
            bonusDate = todayDate
        }
        val current = appBonusMinutesMap[pkg] ?: 0
        appBonusMinutesMap[pkg] = current + extraMinutes
    }

    fun getAppBonusMinutes(pkg: String, todayDate: String): Int {
        if (bonusDate != todayDate) return 0
        return appBonusMinutesMap[pkg] ?: 0
    }

    fun clearAllUnlocks() {
        settingsUnlockedUntilMs = 0L
        scheduleUnlockedUntilMs = 0L
        quotaUnlockedUntilMs = 0L
        appUnlockedUntilMap.clear()
        newAppUnlockedUntilMap.clear()
    }

    fun evaluate(
        foregroundPkg: String?,
        ownPackage: String,
        launcherPackages: Set<String>,
        appLabelResolver: (String) -> String,
        nowMs: Long,
        dayOfWeek: Int = Calendar.MONDAY,
        currentHour: Int,
        currentMinute: Int,
        todayDate: String = "",
        lockSettings: Boolean,
        policy: PolicyConfig,
        usageSecondsByPkg: Map<String, Long>,
        pendingNewAppPackages: Set<String> = emptySet()
    ): EnforcementDecision {
        if (foregroundPkg.isNullOrBlank()) return EnforcementDecision.ALLOW
        if (foregroundPkg == ownPackage) return EnforcementDecision.ALLOW
        if (launcherPackages.contains(foregroundPkg)) return EnforcementDecision.ALLOW
        val lower = foregroundPkg.lowercase()
        if (lower.contains("systemui") || lower.contains("launcher")) return EnforcementDecision.ALLOW

        // 1. Anti-tamper lock on Settings / Package Installers / OEM security centers
        val effectiveLockSettings = if (policy.version > 0L) policy.features.settingsLockEnabled else lockSettings
        if (effectiveLockSettings && isProtectedSettingsPackage(lower) && nowMs > settingsUnlockedUntilMs) {
            return EnforcementDecision(
                shouldLock = true,
                scope = LockScope.SETTINGS,
                title = "🔒 Telefon Ayarları Kilitli",
                message = "Güvenli Adımlar uygulamasının kapatılmasını veya silinmesini önlemek için Ayarlar ve yükleyici ekranı Ebeveyn PIN şifresi ile korunmaktadır.",
                targetPackage = foregroundPkg,
                requirePinToUnlock = true,
                allowExtensionRequest = false
            )
        }

        // Essential calling / emergency apps stay usable during remote lock, schedules & quotas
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
                requirePinToUnlock = true,
                allowExtensionRequest = false
            )
        }

        // 3. New app approval lock (only if feature enabled)
        if (policy.features.lockNewAppsUntilApproved &&
            foregroundPkg in pendingNewAppPackages &&
            foregroundPkg !in policy.approvedPackages &&
            nowMs > (newAppUnlockedUntilMap[foregroundPkg] ?: 0L)
        ) {
            val appName = appLabelResolver(foregroundPkg)
            return EnforcementDecision(
                shouldLock = true,
                scope = LockScope.NEW_APP,
                title = "🆕 Ebeveyn Onayı Bekleniyor",
                message = "$appName yeni yüklendi. Ebeveyniniz onaylayana kadar kullanılamaz.",
                targetPackage = foregroundPkg,
                requirePinToUnlock = true,
                allowExtensionRequest = false
            )
        }

        // 4. Multi-schedule lock (Uyku Saati, Ders Saati, Hafta İçi/Sonu...)
        if (policy.features.schedulesEnabled && nowMs > scheduleUnlockedUntilMs) {
            val activeRule = policy.schedules.firstOrNull { isInSchedule(it, dayOfWeek, currentHour, currentMinute) }
            if (activeRule != null) {
                return EnforcementDecision(
                    shouldLock = true,
                    scope = LockScope.SCHEDULE_OR_REMOTE,
                    title = "🌙 ${activeRule.name} Kilidi",
                    message = "Planlanan kilit saatleri (${activeRule.formatRange()} • ${activeRule.formatDays()}) içindesiniz. Acil aramalar dışındaki uygulamalar kapalıdır.",
                    targetPackage = foregroundPkg,
                    requirePinToUnlock = true,
                    allowExtensionRequest = false
                )
            }
        }

        // 5. Daily total screen quota (weekday / weekend + bonus today)
        if (policy.features.dailyQuotaEnabled && policy.dailyQuota.enabled && nowMs > quotaUnlockedUntilMs) {
            val isWeekend = dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY
            val maxTotalMins = policy.dailyQuota.effectiveMinutes(isWeekend, todayDate)
            val totalSeconds = usageSecondsByPkg.values.sum()
            if (totalSeconds >= maxTotalMins * 60L) {
                return EnforcementDecision(
                    shouldLock = true,
                    scope = LockScope.DAILY_QUOTA,
                    title = "⏳ Günlük Ekran Kotası Doldu",
                    message = "Bugünkü toplam $maxTotalMins dakika ekran süreniz doldu.",
                    targetPackage = foregroundPkg,
                    requirePinToUnlock = true,
                    allowExtensionRequest = policy.features.allowExtensionRequests
                )
            }
        }

        // 6. Per-app daily time limit (+ bonus minutes today)
        if (policy.features.appLimitsEnabled) {
            val baseMaxMins = policy.appLimitsMinutes[foregroundPkg]
            if (baseMaxMins != null && baseMaxMins > 0L) {
                val bonusMins = if (todayDate.isNotEmpty()) getAppBonusMinutes(foregroundPkg, todayDate) else 0
                val effectiveMaxMins = baseMaxMins + bonusMins
                val usedSeconds = usageSecondsByPkg[foregroundPkg] ?: 0L
                val appUnlockUntil = appUnlockedUntilMap[foregroundPkg] ?: 0L
                if (usedSeconds >= effectiveMaxMins * 60L && nowMs > appUnlockUntil) {
                    val appName = appLabelResolver(foregroundPkg)
                    return EnforcementDecision(
                        shouldLock = true,
                        scope = LockScope.APP_LIMIT,
                        title = "⏰ Süre Sınırı Doldu",
                        message = "$appName için günlük $effectiveMaxMins dakika kullanım süreniz dolmuştur.",
                        targetPackage = foregroundPkg,
                        requirePinToUnlock = true,
                        allowExtensionRequest = policy.features.allowExtensionRequests
                    )
                }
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

        /**
         * Evaluates a schedule rule including cross-midnight wraparound checking the previous day of week.
         */
        fun isInSchedule(rule: ScheduleRule, dayOfWeek: Int, hour: Int, minute: Int): Boolean {
            if (!rule.enabled || rule.daysOfWeek.isEmpty()) return false
            val nowMins = hour * 60 + minute
            val startMins = rule.startHour * 60 + rule.startMinute
            val endMins = rule.endHour * 60 + rule.endMinute
            if (startMins == endMins) return false

            return if (startMins < endMins) {
                // Same-day window (e.g., 14:00 - 16:30)
                dayOfWeek in rule.daysOfWeek && nowMins in startMins until endMins
            } else {
                // Overnight wraparound (e.g., 22:00 - 07:00)
                val inStartEvening = dayOfWeek in rule.daysOfWeek && nowMins >= startMins
                val prevDay = if (dayOfWeek == Calendar.SUNDAY) Calendar.SATURDAY else dayOfWeek - 1
                val inEndMorning = prevDay in rule.daysOfWeek && nowMins < endMins
                inStartEvening || inEndMorning
            }
        }
    }
}

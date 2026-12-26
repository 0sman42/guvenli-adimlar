package com.guvenliadimlar.app

import com.guvenliadimlar.app.model.DailyQuotaConfig
import com.guvenliadimlar.app.model.FeatureToggles
import com.guvenliadimlar.app.model.PolicyConfig
import com.guvenliadimlar.app.model.ScheduleRule
import com.guvenliadimlar.app.monitor.LockScope
import com.guvenliadimlar.app.monitor.PolicyEnforcer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class PolicyEnforcerTest {

    private val ownPkg = "com.guvenliadimlar.app"
    private val launchers = setOf("com.google.android.apps.nexuslauncher")
    private val labelFn: (String) -> String = { it.substringAfterLast(".") }

    @Test
    fun settingsLockHonorsParentFeatureToggle() {
        val enforcer = PolicyEnforcer()
        val enabledPolicy = PolicyConfig(version = 1L, features = FeatureToggles(settingsLockEnabled = true))
        val disabledPolicy = PolicyConfig(version = 2L, features = FeatureToggles(settingsLockEnabled = false))

        assertTrue(
            enforcer.evaluate(
                "com.android.settings", ownPkg, launchers, labelFn,
                1000L, Calendar.MONDAY, 12, 0, "2026-12-26", true, enabledPolicy, emptyMap()
            ).shouldLock
        )
        assertFalse(
            enforcer.evaluate(
                "com.android.settings", ownPkg, launchers, labelFn,
                1000L, Calendar.MONDAY, 12, 0, "2026-12-26", true, disabledPolicy, emptyMap()
            ).shouldLock
        )
    }

    @Test
    fun multiScheduleHandlesOvernightPreviousDayOfWeek() {
        // Friday night 22:00 - Saturday morning 07:00
        val rule = ScheduleRule(
            id = "wk",
            name = "Hafta İçi Uyku",
            enabled = true,
            startHour = 22,
            startMinute = 0,
            endHour = 7,
            endMinute = 0,
            daysOfWeek = ScheduleRule.WEEKDAYS
        )
        assertTrue(PolicyEnforcer.isInSchedule(rule, Calendar.FRIDAY, 23, 30))
        // Saturday 06:30 is still inside Friday night's overnight schedule!
        assertTrue(PolicyEnforcer.isInSchedule(rule, Calendar.SATURDAY, 6, 30))
        // Sunday 06:30 is NOT inside Friday night's schedule because Saturday is not in WEEKDAYS
        assertFalse(PolicyEnforcer.isInSchedule(rule, Calendar.SUNDAY, 6, 30))
        // Monday 06:30 is NOT inside because Sunday is not in WEEKDAYS
        assertFalse(PolicyEnforcer.isInSchedule(rule, Calendar.MONDAY, 6, 30))
        assertTrue(PolicyEnforcer.isInSchedule(rule, Calendar.MONDAY, 22, 0))
    }

    @Test
    fun dailyQuotaSeparatesWeekdayWeekendAndBonus() {
        val enforcer = PolicyEnforcer()
        val policy = PolicyConfig(
            version = 1L,
            features = FeatureToggles(dailyQuotaEnabled = true, allowExtensionRequests = true),
            dailyQuota = DailyQuotaConfig(
                enabled = true,
                weekdayMinutes = 60,
                weekendMinutes = 120,
                bonusMinutesToday = 15,
                bonusDate = "2026-12-26"
            )
        )
        // 90 mins used on Monday -> exceeds 60 + 15 = 75 mins
        val mon = enforcer.evaluate(
            "com.game.test", ownPkg, launchers, labelFn,
            1000L, Calendar.MONDAY, 15, 0, "2026-12-26", false, policy,
            mapOf("com.game.test" to 90 * 60L)
        )
        assertTrue(mon.shouldLock)
        assertEquals(LockScope.DAILY_QUOTA, mon.scope)
        assertTrue(mon.allowExtensionRequest)

        // 90 mins used on Saturday -> under 120 + 15 = 135 mins
        val sat = enforcer.evaluate(
            "com.game.test", ownPkg, launchers, labelFn,
            1000L, Calendar.SATURDAY, 15, 0, "2026-12-26", false, policy,
            mapOf("com.game.test" to 90 * 60L)
        )
        assertFalse(sat.shouldLock)
    }

    @Test
    fun appBonusAndToggleDisableWorkCleanly() {
        val enforcer = PolicyEnforcer()
        val yt = "com.google.android.youtube"
        val policy = PolicyConfig(
            version = 1L,
            features = FeatureToggles(appLimitsEnabled = true, allowExtensionRequests = false),
            appLimitsMinutes = mapOf(yt to 30L)
        )
        val usage = mapOf(yt to 35 * 60L)

        val locked = enforcer.evaluate(yt, ownPkg, launchers, labelFn, 1000L, Calendar.TUESDAY, 12, 0, "2026-12-26", false, policy, usage)
        assertTrue(locked.shouldLock)
        assertFalse(locked.allowExtensionRequest)

        // Grant +15 dk bonus -> allowed up to 45 dk
        enforcer.grantAppBonusMinutes(yt, 15, "2026-12-26")
        assertFalse(enforcer.evaluate(yt, ownPkg, launchers, labelFn, 1000L, Calendar.TUESDAY, 12, 0, "2026-12-26", false, policy, usage).shouldLock)

        // Disabling appLimitsEnabled unlocks immediately even without bonus
        val disabledLimits = policy.copy(features = policy.features.copy(appLimitsEnabled = false))
        assertFalse(enforcer.evaluate(yt, ownPkg, launchers, labelFn, 1000L, Calendar.TUESDAY, 12, 0, "2026-12-26", false, disabledLimits, mapOf(yt to 90 * 60L)).shouldLock)
    }

    @Test
    fun newAppApprovalLockRespectsToggleAndApprovedList() {
        val enforcer = PolicyEnforcer()
        val newPkg = "com.new.game"
        val pending = setOf(newPkg)

        val lockOn = PolicyConfig(version = 1L, features = FeatureToggles(lockNewAppsUntilApproved = true))
        val d1 = enforcer.evaluate(newPkg, ownPkg, launchers, labelFn, 1000L, Calendar.MONDAY, 14, 0, "2026-12-26", false, lockOn, emptyMap(), pending)
        assertTrue(d1.shouldLock)
        assertEquals(LockScope.NEW_APP, d1.scope)

        val approved = lockOn.copy(approvedPackages = setOf(newPkg))
        assertFalse(enforcer.evaluate(newPkg, ownPkg, launchers, labelFn, 1000L, Calendar.MONDAY, 14, 0, "2026-12-26", false, approved, emptyMap(), pending).shouldLock)

        val lockOff = lockOn.copy(features = FeatureToggles(lockNewAppsUntilApproved = false))
        assertFalse(enforcer.evaluate(newPkg, ownPkg, launchers, labelFn, 1000L, Calendar.MONDAY, 14, 0, "2026-12-26", false, lockOff, emptyMap(), pending).shouldLock)
    }

    @Test
    fun isolatedUnlockScopesAndEssentialAllowlist() {
        val enforcer = PolicyEnforcer()
        val yt = "com.google.android.youtube"
        val ig = "com.instagram.android"
        val policy = PolicyConfig(
            version = 1L,
            features = FeatureToggles(settingsLockEnabled = true, appLimitsEnabled = true),
            appLimitsMinutes = mapOf(yt to 10L, ig to 10L),
            remoteLockIndefinite = false
        )
        val usage = mapOf(yt to 20 * 60L, ig to 20 * 60L)
        enforcer.grantTemporaryUnlock(LockScope.SETTINGS, "com.android.settings", 1000L)
        assertFalse(enforcer.evaluate("com.android.settings", ownPkg, launchers, labelFn, 2000L, Calendar.MONDAY, 12, 0, "2026-12-26", true, policy, usage).shouldLock)
        assertTrue(enforcer.evaluate(yt, ownPkg, launchers, labelFn, 2000L, Calendar.MONDAY, 12, 0, "2026-12-26", true, policy, usage).shouldLock)

        enforcer.grantTemporaryUnlock(LockScope.APP_LIMIT, yt, 2000L)
        assertFalse(enforcer.evaluate(yt, ownPkg, launchers, labelFn, 3000L, Calendar.MONDAY, 12, 0, "2026-12-26", true, policy, usage).shouldLock)
        assertTrue(enforcer.evaluate(ig, ownPkg, launchers, labelFn, 3000L, Calendar.MONDAY, 12, 0, "2026-12-26", true, policy, usage).shouldLock)

        val remote = policy.copy(remoteLockIndefinite = true)
        assertFalse(enforcer.evaluate("com.google.android.dialer", ownPkg, launchers, labelFn, 3000L, Calendar.MONDAY, 12, 0, "2026-12-26", true, remote, usage).shouldLock)
    }
}

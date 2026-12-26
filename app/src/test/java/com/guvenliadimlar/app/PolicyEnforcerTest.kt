package com.guvenliadimlar.app

import com.guvenliadimlar.app.model.BedtimeSchedule
import com.guvenliadimlar.app.model.PolicyConfig
import com.guvenliadimlar.app.monitor.LockScope
import com.guvenliadimlar.app.monitor.PolicyEnforcer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyEnforcerTest {

    private val ownPkg = "com.guvenliadimlar.app"
    private val launchers = setOf("com.google.android.apps.nexuslauncher")
    private val labelFn: (String) -> String = { it.substringAfterLast(".") }

    @Test
    fun settingsAndOemPackagesAreBlockedWhenLockEnabled() {
        val enforcer = PolicyEnforcer()
        val policy = PolicyConfig()

        val d1 = enforcer.evaluate(
            foregroundPkg = "com.android.settings",
            ownPackage = ownPkg,
            launcherPackages = launchers,
            appLabelResolver = labelFn,
            nowMs = 1_000_000L,
            currentHour = 12,
            currentMinute = 0,
            lockSettings = true,
            policy = policy,
            usageSecondsByPkg = emptyMap()
        )
        assertTrue(d1.shouldLock)
        assertEquals(LockScope.SETTINGS, d1.scope)

        val d2 = enforcer.evaluate(
            foregroundPkg = "com.miui.securitycenter",
            ownPackage = ownPkg,
            launcherPackages = launchers,
            appLabelResolver = labelFn,
            nowMs = 1_000_000L,
            currentHour = 12,
            currentMinute = 0,
            lockSettings = true,
            policy = policy,
            usageSecondsByPkg = emptyMap()
        )
        assertTrue(d2.shouldLock)
        assertEquals(LockScope.SETTINGS, d2.scope)
    }

    @Test
    fun isolatedUnlockScopesDoNotLeakAcrossRules() {
        val enforcer = PolicyEnforcer()
        val yt = "com.google.android.youtube"
        val policy = PolicyConfig(appLimitsMinutes = mapOf(yt to 30L))
        val usage = mapOf(yt to 31 * 60L)
        val now = 1_000_000L

        // Unlock Settings only
        enforcer.grantTemporaryUnlock(LockScope.SETTINGS, "com.android.settings", now)

        val settingsCheck = enforcer.evaluate(
            "com.android.settings", ownPkg, launchers, labelFn,
            now + 1_000L, 12, 0, true, policy, usage
        )
        assertFalse(settingsCheck.shouldLock)

        // YouTube must STILL be locked
        val ytCheck = enforcer.evaluate(
            yt, ownPkg, launchers, labelFn,
            now + 1_000L, 12, 0, true, policy, usage
        )
        assertTrue(ytCheck.shouldLock)
        assertEquals(LockScope.APP_LIMIT, ytCheck.scope)

        // Unlock YouTube specifically -> Instagram with limit must stay locked
        val ig = "com.instagram.android"
        val policy2 = PolicyConfig(appLimitsMinutes = mapOf(yt to 30L, ig to 15L))
        val usage2 = mapOf(yt to 35 * 60L, ig to 20 * 60L)
        enforcer.grantTemporaryUnlock(LockScope.APP_LIMIT, yt, now + 2_000L)

        assertFalse(
            enforcer.evaluate(yt, ownPkg, launchers, labelFn, now + 3_000L, 12, 0, false, policy2, usage2).shouldLock
        )
        assertTrue(
            enforcer.evaluate(ig, ownPkg, launchers, labelFn, now + 3_000L, 12, 0, false, policy2, usage2).shouldLock
        )
    }

    @Test
    fun bedtimeScheduleHandlesOvernightAndSameDayWindows() {
        val overnight = BedtimeSchedule(enabled = true, startHour = 22, startMinute = 0, endHour = 7, endMinute = 0)
        assertTrue(PolicyEnforcer.isInBedtime(overnight, 22, 0))
        assertTrue(PolicyEnforcer.isInBedtime(overnight, 23, 45))
        assertTrue(PolicyEnforcer.isInBedtime(overnight, 0, 15))
        assertTrue(PolicyEnforcer.isInBedtime(overnight, 6, 59))
        assertFalse(PolicyEnforcer.isInBedtime(overnight, 7, 0))
        assertFalse(PolicyEnforcer.isInBedtime(overnight, 15, 30))

        val sameDay = BedtimeSchedule(enabled = true, startHour = 14, startMinute = 0, endHour = 16, endMinute = 30)
        assertTrue(PolicyEnforcer.isInBedtime(sameDay, 14, 0))
        assertTrue(PolicyEnforcer.isInBedtime(sameDay, 15, 15))
        assertFalse(PolicyEnforcer.isInBedtime(sameDay, 16, 30))
        assertFalse(PolicyEnforcer.isInBedtime(sameDay, 20, 0))
    }

    @Test
    fun remoteLockBlocksNormalAppsButAllowsDialer() {
        val enforcer = PolicyEnforcer()
        val now = 2_000_000L
        val policy = PolicyConfig(remoteLockIndefinite = true)

        val blocked = enforcer.evaluate(
            "com.supercell.brawlstars", ownPkg, launchers, labelFn,
            now, 14, 0, false, policy, emptyMap()
        )
        assertTrue(blocked.shouldLock)
        assertEquals(LockScope.SCHEDULE_OR_REMOTE, blocked.scope)

        val dialer = enforcer.evaluate(
            "com.google.android.dialer", ownPkg, launchers, labelFn,
            now, 14, 0, false, policy, emptyMap()
        )
        assertFalse(dialer.shouldLock)
    }
}

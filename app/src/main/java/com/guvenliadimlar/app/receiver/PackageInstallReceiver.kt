package com.guvenliadimlar.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.guvenliadimlar.app.data.PrefsManager
import com.guvenliadimlar.app.model.PendingAppApproval
import com.guvenliadimlar.app.monitor.UsageStatsHelper
import com.guvenliadimlar.app.service.SafetyForegroundService

class PackageInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_PACKAGE_ADDED) return
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return

        val pkg = intent.data?.schemeSpecificPart ?: return
        if (pkg.isBlank() || pkg == context.packageName) return

        val prefs = PrefsManager(context)
        if (prefs.role != "child" || prefs.familyCode.length < 8) return

        val policy = prefs.getPolicyConfig()
        if (!policy.features.newAppAlertEnabled && !policy.features.lockNewAppsUntilApproved) return

        val appName = UsageStatsHelper.getAppName(context, pkg)
        if (policy.features.lockNewAppsUntilApproved && pkg !in policy.approvedPackages) {
            prefs.addPendingApprovalApp(PendingAppApproval(pkg, appName, System.currentTimeMillis()))
        }

        try {
            val svc = Intent(context, SafetyForegroundService::class.java).apply {
                action = SafetyForegroundService.ACTION_NEW_APP_INSTALLED
                putExtra(SafetyForegroundService.EXTRA_PACKAGE_NAME, pkg)
            }
            ContextCompat.startForegroundService(context, svc)
        } catch (_: Exception) {}
    }
}

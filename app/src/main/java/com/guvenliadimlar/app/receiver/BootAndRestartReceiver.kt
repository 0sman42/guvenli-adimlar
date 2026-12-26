package com.guvenliadimlar.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.guvenliadimlar.app.data.PrefsManager
import com.guvenliadimlar.app.service.DnsFilterVpnService
import com.guvenliadimlar.app.service.ParentAlertService
import com.guvenliadimlar.app.service.SafetyForegroundService

class BootAndRestartReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in ALLOWED_ACTIONS) return

        val prefs = PrefsManager(context)
        when (prefs.role) {
            "child" -> {
                if (prefs.familyCode.length < 8) return
                try {
                    val svc = Intent(context, SafetyForegroundService::class.java)
                    ContextCompat.startForegroundService(context, svc)
                } catch (_: Exception) {}

                if (prefs.dnsFilterDesired && !DnsFilterVpnService.isRunning) {
                    try {
                        if (android.net.VpnService.prepare(context) == null) {
                            val vpnIntent = Intent(context, DnsFilterVpnService::class.java)
                            ContextCompat.startForegroundService(context, vpnIntent)
                        }
                    } catch (_: Exception) {}
                }
            }
            "parent" -> {
                if (prefs.parentBgAlertsEnabled && prefs.getChildProfiles().isNotEmpty()) {
                    try {
                        ContextCompat.startForegroundService(
                            context, Intent(context, ParentAlertService::class.java)
                        )
                    } catch (_: Exception) {}
                }
            }
        }
    }

    companion object {
        const val ACTION_RESTART_SERVICE = "com.guvenliadimlar.app.RESTART_SERVICE"

        private val ALLOWED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            ACTION_RESTART_SERVICE
        )
    }
}

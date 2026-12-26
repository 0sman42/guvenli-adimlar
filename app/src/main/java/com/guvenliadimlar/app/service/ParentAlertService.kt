package com.guvenliadimlar.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.guvenliadimlar.app.R
import com.guvenliadimlar.app.data.PrefsManager
import com.guvenliadimlar.app.model.ChildAlert
import com.guvenliadimlar.app.model.ExtensionRequest
import com.guvenliadimlar.app.model.SosAlert
import com.guvenliadimlar.app.receiver.ParentAlertActionReceiver
import com.guvenliadimlar.app.sync.CloudSyncHelper
import com.guvenliadimlar.app.ui.MainActivity
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Lightweight background alert listener running on Parent devices.
 * Streams encrypted alerts for every registered ChildProfile and posts actionable notifications.
 */
class ParentAlertService : Service() {

    private lateinit var prefs: PrefsManager

    @Volatile
    private var isRunning = false

    private val streamThreads = ConcurrentHashMap<String, Thread>()

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || prefs.role != "parent" || !prefs.parentBgAlertsEnabled) {
            stopAllStreams()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundSafely()
        isRunning = true
        syncStreamsWithProfiles()
        return START_STICKY
    }

    private fun startForegroundSafely() {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_STATUS)
            .setContentTitle("Güvenli Adımlar — Ebeveyn Bildirimleri Aktif")
            .setContentText("SOS, güvenli bölge, ek süre ve güvenlik uyarıları dinleniyor.")
            .setSmallIcon(R.drawable.ic_shield_notify)
            .setContentIntent(openPi)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(STATUS_NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(STATUS_NOTIF_ID, notif)
            }
        } catch (_: Exception) {}
    }

    private fun syncStreamsWithProfiles() {
        val profiles = prefs.getChildProfiles()
        val activeCodes = profiles.map { it.familyCode }.toSet()

        // Stop streams for removed profiles
        for (code in streamThreads.keys.toList()) {
            if (code !in activeCodes) {
                streamThreads.remove(code)?.interrupt()
            }
        }

        // Start streams for newly added profiles
        for (profile in profiles) {
            val code = profile.familyCode
            if (code.length < 8 || streamThreads.containsKey(code)) continue
            val t = thread(name = "ParentAlert-${code.take(4)}", isDaemon = true) {
                // Catch up on missed recent alerts
                val recent = CloudSyncHelper.pullRecentAlerts(code, since = "1h")
                for (alert in recent) handleAlert(code, alert)

                CloudSyncHelper.streamAlerts(
                    familyCode = code,
                    isActive = {
                        isRunning &&
                            prefs.role == "parent" &&
                            prefs.parentBgAlertsEnabled &&
                            prefs.getChildProfiles().any { it.familyCode == code }
                    }
                ) { alert ->
                    handleAlert(code, alert)
                }
                streamThreads.remove(code)
            }
            streamThreads[code] = t
        }
    }

    private fun handleAlert(code: String, alert: ChildAlert) {
        val dedupeKey = "alert_${alert.id}"
        if (prefs.isCommandProcessed(dedupeKey)) return
        prefs.markCommandProcessed(dedupeKey)

        // Always persist actionable states for the UI even if notification toggle is off
        when (alert.type) {
            ChildAlert.TYPE_SOS -> {
                prefs.saveSosAlert(
                    SosAlert(
                        active = true,
                        timestampMs = alert.timestampMs,
                        lat = alert.lat,
                        lon = alert.lon,
                        message = alert.message
                    ),
                    code
                )
            }
            ChildAlert.TYPE_EXTENSION_REQUEST -> {
                prefs.savePendingExtension(
                    ExtensionRequest(
                        id = alert.id,
                        packageName = alert.packageName,
                        appName = alert.appName,
                        requestedMinutes = alert.extraMinutes.coerceIn(5, 120),
                        timestampMs = alert.timestampMs,
                        active = true
                    ),
                    code
                )
            }
        }

        val shouldNotify = when (alert.type) {
            ChildAlert.TYPE_SOS -> prefs.notifySos
            ChildAlert.TYPE_ZONE_ENTER, ChildAlert.TYPE_ZONE_EXIT -> prefs.notifySafeZone
            ChildAlert.TYPE_LOW_BATTERY -> prefs.notifyLowBattery
            ChildAlert.TYPE_NEW_APP -> prefs.notifyNewApp
            ChildAlert.TYPE_TAMPER -> prefs.notifyTamper
            ChildAlert.TYPE_EXTENSION_REQUEST -> prefs.notifyExtension
            ChildAlert.TYPE_MESSAGE_READ -> true
            else -> true
        }
        if (!shouldNotify) return

        postAlertNotification(code, alert)
    }

    private fun postAlertNotification(code: String, alert: ChildAlert) {
        val notifId = (alert.id.hashCode() and 0x7FFFFFFF).coerceAtLeast(100)
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPi = PendingIntent.getActivity(
            this, notifId, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setContentTitle("${alert.childName}: ${alert.title}")
            .setContentText(alert.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.message))
            .setSmallIcon(R.drawable.ic_shield_notify)
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        if (alert.type == ChildAlert.TYPE_EXTENSION_REQUEST) {
            val mins = alert.extraMinutes.coerceIn(5, 120)
            val approveIntent = Intent(this, ParentAlertActionReceiver::class.java).apply {
                action = ParentAlertActionReceiver.ACTION_APPROVE_EXTENSION
                putExtra(ParentAlertActionReceiver.EXTRA_FAMILY_CODE, code)
                putExtra(ParentAlertActionReceiver.EXTRA_PACKAGE_NAME, alert.packageName)
                putExtra(ParentAlertActionReceiver.EXTRA_MINUTES, mins)
                putExtra(ParentAlertActionReceiver.EXTRA_NOTIF_ID, notifId)
            }
            val denyIntent = Intent(this, ParentAlertActionReceiver::class.java).apply {
                action = ParentAlertActionReceiver.ACTION_DENY_EXTENSION
                putExtra(ParentAlertActionReceiver.EXTRA_FAMILY_CODE, code)
                putExtra(ParentAlertActionReceiver.EXTRA_NOTIF_ID, notifId)
            }
            val approvePi = PendingIntent.getBroadcast(
                this, notifId + 1, approveIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val denyPi = PendingIntent.getBroadcast(
                this, notifId + 2, denyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "✅ +$mins dk Onayla", approvePi)
            builder.addAction(0, "❌ Reddet", denyPi)
        }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notifId, builder.build())
    }

    private fun stopAllStreams() {
        isRunning = false
        for (t in streamThreads.values) t.interrupt()
        streamThreads.clear()
    }

    override fun onDestroy() {
        stopAllStreams()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_STATUS,
                    "Ebeveyn Bildirim Servisi",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ALERTS,
                    "Güvenlik & Çocuk Uyarıları",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
    }

    companion object {
        const val ACTION_STOP = "com.guvenliadimlar.app.STOP_PARENT_ALERTS"
        private const val CHANNEL_STATUS = "ga_parent_status"
        private const val CHANNEL_ALERTS = "ga_parent_alerts"
        private const val STATUS_NOTIF_ID = 3
    }
}

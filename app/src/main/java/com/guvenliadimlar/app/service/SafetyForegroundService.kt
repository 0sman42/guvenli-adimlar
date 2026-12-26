package com.guvenliadimlar.app.service

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.guvenliadimlar.app.R
import com.guvenliadimlar.app.data.PrefsManager
import com.guvenliadimlar.app.model.ChildAlert
import com.guvenliadimlar.app.model.ChildStatus
import com.guvenliadimlar.app.model.ExtensionRequest
import com.guvenliadimlar.app.model.LocationPoint
import com.guvenliadimlar.app.model.ParentCommand
import com.guvenliadimlar.app.model.PolicyConfig
import com.guvenliadimlar.app.model.SosAlert
import com.guvenliadimlar.app.monitor.EnforcementDecision
import com.guvenliadimlar.app.monitor.LocationTracker
import com.guvenliadimlar.app.monitor.LockScope
import com.guvenliadimlar.app.monitor.PolicyEnforcer
import com.guvenliadimlar.app.monitor.UsageStatsHelper
import com.guvenliadimlar.app.receiver.BootAndRestartReceiver
import com.guvenliadimlar.app.sync.CloudSyncHelper
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread

class SafetyForegroundService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: PrefsManager
    private lateinit var locationTracker: LocationTracker
    private val enforcer = PolicyEnforcer()

    @Volatile
    private var isRunning = false
    private var cmdThread: Thread? = null
    private var overlayView: View? = null
    private var messageOverlayView: View? = null
    private var activeOverlayScope: LockScope? = null
    private var activeRingtone: Ringtone? = null

    private val syncRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            if (prefs.role != "child") {
                stopSelf()
                return
            }
            thread(isDaemon = true) {
                pullPolicyAndSyncStatus()
            }
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val delay = if (pm.isInteractive) 45_000L else 60_000L
            handler.postDelayed(this, delay)
        }
    }

    private val blockerRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            if (prefs.role != "child") {
                stopSelf()
                return
            }
            checkAndEnforceNow()
            handler.postDelayed(this, 2_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        locationTracker = LocationTracker(this, prefs) { loc ->
            val policy = prefs.getPolicyConfig()
            val now = System.currentTimeMillis()
            if (policy.features.locationHistoryEnabled) {
                val hist = prefs.getLocationHistoryToday()
                if (LocationTracker.shouldRecordBreadcrumb(hist.lastOrNull(), loc.latitude, loc.longitude, now)) {
                    prefs.addLocationBreadcrumb(LocationPoint(loc.latitude, loc.longitude, now))
                }
            }
            if (policy.features.safeZonesEnabled) {
                checkMultiSafeZoneTransitions(policy, loc.latitude, loc.longitude)
            }
        }
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (prefs.role != "child" || prefs.familyCode.length < 8) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundSafely()

        when (intent?.action) {
            ACTION_SYNC_NOW -> {
                locationTracker.requestFreshFix {
                    thread(isDaemon = true) { pullPolicyAndSyncStatus() }
                }
            }
            ACTION_TRIGGER_SOS -> handleTriggerSos()
            ACTION_NEW_APP_INSTALLED -> {
                val pkg = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: ""
                if (pkg.isNotBlank()) handleNewAppInstalled(pkg)
            }
        }

        if (!isRunning) {
            isRunning = true
            locationTracker.startTracking()
            handler.post(syncRunnable)
            handler.post(blockerRunnable)
            startCommandStreamListener()
        }

        return START_STICKY
    }

    private fun startForegroundSafely() {
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Güvenli Adımlar — Ebeveyn Koruması Aktif")
            .setContentText("Konum, süre ve güvenlik kuralları arka planda çalışıyor.")
            .setSmallIcon(R.drawable.ic_shield_notify)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val hasLoc = hasLocationPerm()
                val fgsType = if (hasLoc) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                }
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (hasLocationPerm()) {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {}
    }

    private fun hasLocationPerm(): Boolean {
        return ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun startCommandStreamListener() {
        cmdThread?.interrupt()
        cmdThread = thread(name = "GaCmdStream", isDaemon = true) {
            val code = prefs.familyCode
            val missed = CloudSyncHelper.pullRecentCommands(code, since = "10m")
            for (cmd in missed) handleIncomingCommand(cmd)

            CloudSyncHelper.streamCommands(
                familyCode = code,
                isActive = { isRunning && prefs.role == "child" }
            ) { cmd ->
                handleIncomingCommand(cmd)
            }
        }
    }

    private fun handleIncomingCommand(cmd: ParentCommand) {
        if (prefs.isCommandProcessed(cmd.id)) return
        prefs.markCommandProcessed(cmd.id)

        when (cmd.type) {
            ParentCommand.TYPE_WAKEUP_AND_SYNC -> {
                handler.post {
                    locationTracker.requestFreshFix {
                        thread(isDaemon = true) { pullPolicyAndSyncStatus() }
                    }
                }
                thread(isDaemon = true) { pullPolicyAndSyncStatus() }
            }
            ParentCommand.TYPE_LOCK_NOW -> {
                val obj = try { JSONObject(cmd.payloadJson) } catch (_: Exception) { JSONObject() }
                val indefinite = obj.optBoolean("indefinite", false)
                val minutes = obj.optLong("minutes", 30L).coerceAtLeast(1L)
                val untilMs = if (indefinite) 0L else System.currentTimeMillis() + minutes * 60_000L
                val current = prefs.getPolicyConfig()
                val updated = current.copy(
                    version = maxOf(current.version, cmd.createdAtMs),
                    remoteLockIndefinite = indefinite,
                    remoteLockUntilMs = untilMs
                )
                prefs.savePolicyConfig(updated)
                enforcer.clearAllUnlocks()
                handler.post { checkAndEnforceNow() }
                thread(isDaemon = true) { pushStatusNow() }
            }
            ParentCommand.TYPE_UNLOCK_NOW -> {
                val current = prefs.getPolicyConfig()
                val updated = current.copy(
                    version = maxOf(current.version, cmd.createdAtMs),
                    remoteLockIndefinite = false,
                    remoteLockUntilMs = 0L
                )
                prefs.savePolicyConfig(updated)
                handler.post {
                    if (activeOverlayScope == LockScope.SCHEDULE_OR_REMOTE) removeOverlay()
                }
                thread(isDaemon = true) { pushStatusNow() }
            }
            ParentCommand.TYPE_PLAY_SOUND -> {
                handler.post { playAlertSound() }
            }
            ParentCommand.TYPE_REFRESH_POLICY -> {
                thread(isDaemon = true) {
                    pullPolicyAndSyncStatus()
                    handler.post { checkAndEnforceNow() }
                }
            }
            ParentCommand.TYPE_CLEAR_SOS -> {
                prefs.saveSosAlert(SosAlert(active = false))
                thread(isDaemon = true) { pushStatusNow() }
            }
            ParentCommand.TYPE_GRANT_BONUS_APP -> {
                val obj = try { JSONObject(cmd.payloadJson) } catch (_: Exception) { JSONObject() }
                val pkg = obj.optString("pkg", "")
                val mins = obj.optInt("minutes", 15).coerceIn(5, 120)
                if (pkg.isNotBlank()) {
                    enforcer.grantAppBonusMinutes(pkg, mins, PrefsManager.todayDateStr())
                }
                prefs.savePendingExtension(ExtensionRequest(active = false))
                handler.post {
                    if (activeOverlayScope == LockScope.APP_LIMIT) removeOverlay()
                    Toast.makeText(this, "🎉 Ebeveyniniz +$mins dk ek süre onayladı!", Toast.LENGTH_LONG).show()
                }
                thread(isDaemon = true) { pushStatusNow() }
            }
            ParentCommand.TYPE_GRANT_BONUS_QUOTA -> {
                val obj = try { JSONObject(cmd.payloadJson) } catch (_: Exception) { JSONObject() }
                val mins = obj.optInt("minutes", 15).coerceIn(5, 180)
                val today = PrefsManager.todayDateStr()
                val current = prefs.getPolicyConfig()
                val existingBonus = if (current.dailyQuota.bonusDate == today) current.dailyQuota.bonusMinutesToday else 0
                val updated = current.copy(
                    dailyQuota = current.dailyQuota.copy(
                        bonusMinutesToday = existingBonus + mins,
                        bonusDate = today
                    )
                )
                prefs.savePolicyConfig(updated)
                prefs.savePendingExtension(ExtensionRequest(active = false))
                handler.post {
                    if (activeOverlayScope == LockScope.DAILY_QUOTA) removeOverlay()
                    Toast.makeText(this, "🎁 Ebeveyniniz +$mins dk ek ekran süresi verdi!", Toast.LENGTH_LONG).show()
                }
                thread(isDaemon = true) { pushStatusNow() }
            }
            ParentCommand.TYPE_DENY_EXTENSION -> {
                prefs.savePendingExtension(ExtensionRequest(active = false))
                handler.post {
                    Toast.makeText(this, "Ek süre isteğiniz reddedildi.", Toast.LENGTH_LONG).show()
                }
                thread(isDaemon = true) { pushStatusNow() }
            }
            ParentCommand.TYPE_FAMILY_MESSAGE -> {
                val policy = prefs.getPolicyConfig()
                if (!policy.features.familyMessagesEnabled) return
                val obj = try { JSONObject(cmd.payloadJson) } catch (_: Exception) { JSONObject() }
                val msgText = obj.optString("text", "").trim()
                if (msgText.isNotEmpty()) {
                    handler.post { showFamilyMessageOverlay(msgText) }
                }
            }
            ParentCommand.TYPE_APPROVE_APP -> {
                val obj = try { JSONObject(cmd.payloadJson) } catch (_: Exception) { JSONObject() }
                val pkg = obj.optString("pkg", "")
                if (pkg.isNotBlank()) {
                    val current = prefs.getPolicyConfig()
                    prefs.savePolicyConfig(current.copy(approvedPackages = current.approvedPackages + pkg))
                    prefs.removePendingApprovalApp(pkg)
                    handler.post {
                        if (activeOverlayScope == LockScope.NEW_APP) removeOverlay()
                        val label = UsageStatsHelper.getAppName(this, pkg)
                        Toast.makeText(this, "✅ $label ebeveyn tarafından onaylandı.", Toast.LENGTH_SHORT).show()
                    }
                    thread(isDaemon = true) { pushStatusNow() }
                }
            }
        }
    }

    private fun handleTriggerSos() {
        val policy = prefs.getPolicyConfig()
        if (!policy.features.sosButtonEnabled) return
        val loc = locationTracker.getBestLocation()
        val msg = "${prefs.childName} acil durum (SOS) sinyali gönderdi!"
        val sos = SosAlert(
            active = true,
            timestampMs = System.currentTimeMillis(),
            lat = loc?.lat ?: 0.0,
            lon = loc?.lon ?: 0.0,
            message = msg
        )
        prefs.saveSosAlert(sos)
        thread(isDaemon = true) {
            CloudSyncHelper.pushEncrypted(prefs.familyCode, CloudSyncHelper.CHANNEL_SOS, sos.toJson().toString())
            CloudSyncHelper.pushAlert(
                prefs.familyCode,
                ChildAlert(
                    childName = prefs.childName,
                    type = ChildAlert.TYPE_SOS,
                    title = "🆘 ACİL DURUM (SOS)!",
                    message = msg,
                    lat = sos.lat,
                    lon = sos.lon
                )
            )
            pushStatusNow()
        }
        locationTracker.requestFreshFix { freshLoc ->
            if (freshLoc != null) {
                val updated = sos.copy(lat = freshLoc.latitude, lon = freshLoc.longitude)
                prefs.saveSosAlert(updated)
                thread(isDaemon = true) {
                    CloudSyncHelper.pushEncrypted(prefs.familyCode, CloudSyncHelper.CHANNEL_SOS, updated.toJson().toString())
                    pushStatusNow()
                }
            }
        }
    }

    private fun handleNewAppInstalled(pkg: String) {
        val policy = prefs.getPolicyConfig()
        val appName = UsageStatsHelper.getAppName(this, pkg)
        if (policy.features.newAppAlertEnabled) {
            thread(isDaemon = true) {
                CloudSyncHelper.pushAlert(
                    prefs.familyCode,
                    ChildAlert(
                        childName = prefs.childName,
                        type = ChildAlert.TYPE_NEW_APP,
                        title = "🆕 Yeni Uygulama Yüklendi",
                        message = if (policy.features.lockNewAppsUntilApproved) {
                            "$appName kuruldu ve onayınız bekleniyor."
                        } else {
                            "$appName cihazda yüklendi."
                        },
                        packageName = pkg,
                        appName = appName
                    )
                )
                pushStatusNow()
            }
        }
    }

    private fun checkMultiSafeZoneTransitions(policy: PolicyConfig, lat: Double, lon: Double) {
        val eval = LocationTracker.evaluateSafeZones(policy.safeZones, lat, lon)
        val currentIds = eval.insideZones.map { it.id }.toSet()
        val prevIds = prefs.getInsideZoneIds()

        // First initialization: just store state without noisy false alert
        if (prevIds.isEmpty() && currentIds.isNotEmpty()) {
            prefs.saveInsideZoneIds(currentIds)
            return
        }

        val entered = currentIds - prevIds
        val exited = prevIds - currentIds

        if (entered.isNotEmpty() || exited.isNotEmpty()) {
            prefs.saveInsideZoneIds(currentIds)
            thread(isDaemon = true) {
                for (id in entered) {
                    val zone = policy.safeZones.find { it.id == id } ?: continue
                    CloudSyncHelper.pushAlert(
                        prefs.familyCode,
                        ChildAlert(
                            childName = prefs.childName,
                            type = ChildAlert.TYPE_ZONE_ENTER,
                            title = "✅ Güvenli Bölgeye Giriş",
                            message = "${prefs.childName}, ${zone.name} bölgesine ulaştı.",
                            lat = lat,
                            lon = lon
                        )
                    )
                }
                for (id in exited) {
                    val zone = policy.safeZones.find { it.id == id } ?: continue
                    CloudSyncHelper.pushAlert(
                        prefs.familyCode,
                        ChildAlert(
                            childName = prefs.childName,
                            type = ChildAlert.TYPE_ZONE_EXIT,
                            title = "⚠️ Güvenli Bölgeden Çıkış",
                            message = "${prefs.childName}, ${zone.name} bölgesinden ayrıldı!",
                            lat = lat,
                            lon = lon
                        )
                    )
                }
                pushStatusNow()
            }
        }
    }

    private fun pullPolicyAndSyncStatus() {
        val code = prefs.familyCode
        if (code.length < 8) return

        val remoteObj = CloudSyncHelper.pullLatestEncrypted(code, CloudSyncHelper.CHANNEL_POLICY, since = "12h")
        if (remoteObj != null) {
            val remotePolicy = PolicyConfig.fromJson(remoteObj)
            val localPolicy = prefs.getPolicyConfig()
            if (remotePolicy.version > localPolicy.version) {
                prefs.savePolicyConfig(remotePolicy)
                // Keep local settings lock flag aligned with parent toggle
                prefs.lockSettings = remotePolicy.features.settingsLockEnabled
            }
        }
        pushStatusNow()
    }

    private fun pushStatusNow(): Boolean {
        val code = prefs.familyCode
        if (code.length < 8) return false

        val policy = prefs.getPolicyConfig()
        val loc = locationTracker.getBestLocation()
        val lat = loc?.lat ?: 0.0
        val lon = loc?.lon ?: 0.0
        val acc = loc?.accuracyMeters ?: 0f
        val locTs = loc?.timeMs ?: 0L

        // Multi-zone check & summary
        val zoneEval = if (policy.features.safeZonesEnabled) {
            LocationTracker.evaluateSafeZones(policy.safeZones, lat, lon)
        } else {
            null
        }
        val activeZonesExist = policy.safeZones.any { it.enabled && (it.lat != 0.0 || it.lon != 0.0) }
        val szBreached = policy.features.safeZonesEnabled && activeZonesExist &&
            zoneEval != null && zoneEval.insideZones.isEmpty() && zoneEval.nearestDistanceMeters >= 0
        val nearestText = zoneEval?.nearestZone?.let { "${it.name} (${zoneEval.nearestDistanceMeters}m)" } ?: ""

        if (policy.features.locationHistoryEnabled && lat != 0.0) {
            val hist = prefs.getLocationHistoryToday()
            if (LocationTracker.shouldRecordBreadcrumb(hist.lastOrNull(), lat, lon, System.currentTimeMillis())) {
                val lbl = zoneEval?.insideZones?.firstOrNull()?.name ?: ""
                prefs.addLocationBreadcrumb(LocationPoint(lat, lon, System.currentTimeMillis(), lbl))
            }
        }

        val usageAll = UsageStatsHelper.getDailyUsage(this, policy.appLimitsMinutes.keys)
        val totalMinutes = usageAll.sumOf { it.usedSeconds } / 60L

        if (policy.features.weeklyReportEnabled) {
            prefs.updateWeeklyToday(totalMinutes)
        }

        // Cap apps to top 25 + any limited apps (GZIP + AES-GCM compresses cleanly under ntfy limits)
        val limitedPkgs = policy.appLimitsMinutes.keys
        val cappedApps = (usageAll.take(25) + usageAll.filter { limitedPkgs.contains(it.packageName) })
            .distinctBy { it.packageName }

        val fgPkg = UsageStatsHelper.getForegroundApp(this)
        val currentAppName = if (!fgPkg.isNullOrBlank() && fgPkg != packageName) {
            UsageStatsHelper.getAppName(this, fgPkg)
        } else {
            ""
        }

        val (batteryPct, isCharging) = readBatteryStatus()
        // Low battery alert (once per day when <= 15% and not charging)
        val today = PrefsManager.todayDateStr()
        if (policy.features.lowBatteryAlertEnabled && batteryPct in 1..15 && !isCharging &&
            prefs.lastLowBatteryAlertDate != today
        ) {
            prefs.lastLowBatteryAlertDate = today
            CloudSyncHelper.pushAlert(
                code,
                ChildAlert(
                    childName = prefs.childName,
                    type = ChildAlert.TYPE_LOW_BATTERY,
                    title = "🪫 Düşük Pil Uyarısı",
                    message = "${prefs.childName} cihazının pili %$batteryPct seviyesine düştü.",
                    lat = lat,
                    lon = lon
                )
            )
        }

        // Permission/VPN tamper alert (fires on true -> false transitions)
        val perms = UsageStatsHelper.getPermissionHealth(this, DnsFilterVpnService.isRunning)
        if (policy.features.tamperAlertEnabled) {
            val prev = prefs.getLastTamperSnapshot()
            if (prev != null) {
                val revoked = mutableListOf<String>()
                if (prev.locationFine && !perms.locationFine) revoked.add("Konum İzni")
                if (prev.usageStats && !perms.usageStats) revoked.add("Kullanım Erişimi")
                if (prev.overlay && !perms.overlay) revoked.add("Ekran Üstü Kilit")
                if (prev.deviceAdmin && !perms.deviceAdmin) revoked.add("Cihaz Yöneticisi")
                if (prev.dnsVpnActive && !perms.dnsVpnActive && policy.features.webFilterEnabled) {
                    revoked.add("DNS VPN Filtresi")
                }
                if (revoked.isNotEmpty()) {
                    CloudSyncHelper.pushAlert(
                        code,
                        ChildAlert(
                            childName = prefs.childName,
                            type = ChildAlert.TYPE_TAMPER,
                            title = "🚨 Koruma İzni Kapatıldı!",
                            message = "Şu koruma kapatıldı: ${revoked.joinToString(", ")}"
                        )
                    )
                }
            }
            prefs.saveLastTamperSnapshot(perms)
        }

        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val domains = DnsFilterVpnService.recentDomains.take(15).ifEmpty { prefs.getRecentDomains() }

        val status = ChildStatus(
            childName = prefs.childName,
            lat = lat,
            lon = lon,
            accuracyMeters = acc,
            locationTimeMs = locTs,
            updatedAt = timeStr,
            timestampMs = System.currentTimeMillis(),
            batteryPct = batteryPct,
            isCharging = isCharging,
            currentAppName = currentAppName,
            totalScreenMinutes = totalMinutes,
            settingsLocked = if (policy.version > 0L) policy.features.settingsLockEnabled else prefs.lockSettings,
            policyVersion = policy.version,
            safeZoneBreached = szBreached,
            safeZoneDistanceMeters = zoneEval?.nearestDistanceMeters ?: -1,
            insideZoneNames = zoneEval?.insideZones?.map { it.name } ?: emptyList(),
            nearestZoneText = nearestText,
            permissions = perms,
            sos = prefs.getSosAlert(),
            pendingExtension = prefs.getPendingExtension(),
            pendingNewApps = prefs.getPendingApprovalApps().filterNot { it.packageName in policy.approvedPackages },
            apps = cappedApps,
            recentDomains = domains,
            locationHistory = if (policy.features.locationHistoryEnabled) prefs.getLocationHistoryToday() else emptyList(),
            weeklyHistory = if (policy.features.weeklyReportEnabled) prefs.getWeeklyHistory() else emptyList()
        )

        return CloudSyncHelper.pushEncrypted(code, CloudSyncHelper.CHANNEL_STATUS, status.toJson().toString())
    }

    private fun readBatteryStatus(): Pair<Int, Boolean> {
        return try {
            val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else -1
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            Pair(pct, charging)
        } catch (_: Exception) {
            Pair(-1, false)
        }
    }

    private fun checkAndEnforceNow() {
        val fgPkg = UsageStatsHelper.getForegroundApp(this) ?: return
        val policy = prefs.getPolicyConfig()
        val usageMap = UsageStatsHelper.getDailyUsage(this, policy.appLimitsMinutes.keys)
            .associate { it.packageName to it.usedSeconds }
        val pendingPkgs = prefs.getPendingApprovalApps().map { it.packageName }.toSet()
        val cal = Calendar.getInstance()
        val decision = enforcer.evaluate(
            foregroundPkg = fgPkg,
            ownPackage = packageName,
            launcherPackages = UsageStatsHelper.getLauncherPackages(this),
            appLabelResolver = { UsageStatsHelper.getAppName(this, it) },
            nowMs = System.currentTimeMillis(),
            dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
            currentHour = cal.get(Calendar.HOUR_OF_DAY),
            currentMinute = cal.get(Calendar.MINUTE),
            todayDate = PrefsManager.todayDateStr(),
            lockSettings = prefs.lockSettings,
            policy = policy,
            usageSecondsByPkg = usageMap,
            pendingNewAppPackages = pendingPkgs
        )
        if (decision.shouldLock) {
            showDirectScreenLockOverlay(decision)
        }
    }

    private fun showDirectScreenLockOverlay(decision: EnforcementDecision) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return
        if (overlayView != null) return

        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(homeIntent)
        } catch (_: Exception) {}

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.parseColor("#F50B1120"))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(64, 96, 64, 96)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 56, 48, 56)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#161E2E"))
                cornerRadius = 40f
                setStroke(3, Color.parseColor("#2A3447"))
            }
        }

        card.addView(TextView(this).apply {
            text = decision.title
            setTextColor(Color.parseColor("#F87171"))
            textSize = 22f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
        })

        card.addView(TextView(this).apply {
            text = decision.message
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, 26, 0, 34)
        })

        // "+15 Dk Ek Süre İste" button when enabled & applicable
        if (decision.allowExtensionRequest) {
            val btnRequest = Button(this).apply {
                text = "⏳ Ebeveynden +15 Dk Ek Süre İste"
                isAllCaps = false
                setTextColor(Color.WHITE)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setPadding(32, 28, 32, 28)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#F59E0B"))
                    cornerRadius = 24f
                }
                setOnClickListener {
                    val now = System.currentTimeMillis()
                    if (now - prefs.lastExtensionRequestMs < 120_000L) {
                        Toast.makeText(
                            this@SafetyForegroundService,
                            "Zaten yakın zamanda istek gönderdiniz. Lütfen bekleyin.",
                            Toast.LENGTH_SHORT
                        ).show()
                        return@setOnClickListener
                    }
                    prefs.lastExtensionRequestMs = now
                    val reqPkg = if (decision.scope == LockScope.DAILY_QUOTA) "__DAILY_QUOTA__" else (decision.targetPackage ?: "")
                    val reqName = if (decision.scope == LockScope.DAILY_QUOTA) {
                        "Günlük Ekran Kotası"
                    } else {
                        UsageStatsHelper.getAppName(this@SafetyForegroundService, reqPkg)
                    }
                    val req = ExtensionRequest(
                        id = UUID.randomUUID().toString(),
                        packageName = reqPkg,
                        appName = reqName,
                        requestedMinutes = 15,
                        timestampMs = now,
                        active = true
                    )
                    prefs.savePendingExtension(req)
                    thread(isDaemon = true) {
                        CloudSyncHelper.pushAlert(
                            prefs.familyCode,
                            ChildAlert(
                                id = req.id,
                                childName = prefs.childName,
                                type = ChildAlert.TYPE_EXTENSION_REQUEST,
                                title = "⏳ Ek Süre İsteği (+15 dk)",
                                message = "${prefs.childName}, $reqName için +15 dk ek süre istiyor.",
                                packageName = reqPkg,
                                appName = reqName,
                                extraMinutes = 15
                            )
                        )
                        pushStatusNow()
                    }
                    Toast.makeText(
                        this@SafetyForegroundService,
                        "İsteğiniz ebeveyne gönderildi!",
                        Toast.LENGTH_LONG
                    ).show()
                    removeOverlay()
                }
            }
            card.addView(btnRequest, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            card.addView(Space(this).apply { minimumHeight = 22 })
        }

        val pinInput = EditText(this).apply {
            hint = "4 Haneli Ebeveyn PIN Şifresi"
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            textSize = 18f
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setPadding(32, 26, 32, 26)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F172A"))
                cornerRadius = 24f
                setStroke(2, Color.parseColor("#334155"))
            }
        }
        card.addView(pinInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        card.addView(Space(this).apply { minimumHeight = 22 })

        val scopeLabel = when (decision.scope) {
            LockScope.SETTINGS -> "Ayarlar için"
            LockScope.APP_LIMIT -> "Bu uygulama için"
            LockScope.DAILY_QUOTA -> "Ekran kotası için"
            LockScope.NEW_APP -> "Yeni uygulama için"
            LockScope.SCHEDULE_OR_REMOTE -> "Bu kilit için"
            null -> ""
        }

        card.addView(Button(this).apply {
            text = "🔑 PIN ile Geçici İzin ($scopeLabel 5 Dk)"
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(28, 28, 28, 28)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#10B981"))
                cornerRadius = 24f
            }
            setOnClickListener {
                if (prefs.checkPin(pinInput.text.toString().trim())) {
                    decision.scope?.let {
                        enforcer.grantTemporaryUnlock(it, decision.targetPackage, System.currentTimeMillis())
                    }
                    removeOverlay()
                    Toast.makeText(
                        this@SafetyForegroundService,
                        "$scopeLabel 5 dakika geçici izin verildi.",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(this@SafetyForegroundService, "Hatalı Ebeveyn PIN şifresi!", Toast.LENGTH_SHORT).show()
                }
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        card.addView(Space(this).apply { minimumHeight = 18 })

        card.addView(Button(this).apply {
            text = "🏠 Ana Ekrana Dön"
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setPadding(28, 26, 28, 26)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#3B82F6"))
                cornerRadius = 24f
            }
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    })
                } catch (_: Exception) {}
                removeOverlay()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        container.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        scroll.addView(container)

        overlayView = scroll
        activeOverlayScope = decision.scope
        try {
            wm.addView(overlayView, params)
        } catch (_: Exception) {
            overlayView = null
            activeOverlayScope = null
        }
    }

    private fun showFamilyMessageOverlay(messageText: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "💬 Ebeveyn Mesajı: $messageText", Toast.LENGTH_LONG).show()
            return
        }
        removeMessageOverlay()

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#E60B1120"))
            setPadding(64, 96, 64, 96)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(52, 56, 52, 56)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E3A5F"))
                cornerRadius = 40f
                setStroke(4, Color.parseColor("#60A5FA"))
            }
        }
        card.addView(TextView(this).apply {
            text = "💬 Ebeveyn Mesajı"
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        card.addView(TextView(this).apply {
            text = messageText
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(0, 32, 0, 44)
        })
        card.addView(Button(this).apply {
            text = "👍 Gördüm / Tamam"
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setPadding(36, 30, 36, 30)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#10B981"))
                cornerRadius = 24f
            }
            setOnClickListener {
                removeMessageOverlay()
                thread(isDaemon = true) {
                    CloudSyncHelper.pushAlert(
                        prefs.familyCode,
                        ChildAlert(
                            childName = prefs.childName,
                            type = ChildAlert.TYPE_MESSAGE_READ,
                            title = "✅ Mesaj Okundu",
                            message = "${prefs.childName} mesajınızı gördü."
                        )
                    )
                }
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        container.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        messageOverlayView = container
        try {
            wm.addView(messageOverlayView, params)
        } catch (_: Exception) {
            messageOverlayView = null
        }
    }

    private fun removeOverlay() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        overlayView?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        overlayView = null
        activeOverlayScope = null
    }

    private fun removeMessageOverlay() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        messageOverlayView?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        messageOverlayView = null
    }

    private fun playAlertSound() {
        try {
            activeRingtone?.stop()
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val ringtone = RingtoneManager.getRingtone(applicationContext, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ringtone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                ringtone.isLooping = true
            }
            ringtone.play()
            activeRingtone = ringtone
            Toast.makeText(this, "🔔 Ebeveyniniz telefonunuzu çaldırıyor!", Toast.LENGTH_LONG).show()
            handler.postDelayed({
                try { ringtone.stop() } catch (_: Exception) {}
                if (activeRingtone === ringtone) activeRingtone = null
            }, 10_000L)
        } catch (_: Exception) {}
    }

    private fun scheduleRestartIfChild() {
        if (prefs.role != "child" || prefs.familyCode.length < 8) return
        try {
            val restartIntent = Intent(applicationContext, BootAndRestartReceiver::class.java).apply {
                action = BootAndRestartReceiver.ACTION_RESTART_SERVICE
            }
            sendBroadcast(restartIntent)

            val pending = PendingIntent.getBroadcast(
                applicationContext, 777, restartIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 3_000L, pending)
        } catch (_: Exception) {}
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        scheduleRestartIfChild()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        locationTracker.stopTracking()
        cmdThread?.interrupt()
        cmdThread = null
        try { activeRingtone?.stop() } catch (_: Exception) {}
        activeRingtone = null
        removeOverlay()
        removeMessageOverlay()
        scheduleRestartIfChild()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Güvenli Adımlar Koruması",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_SYNC_NOW = "com.guvenliadimlar.app.SYNC_NOW"
        const val ACTION_TRIGGER_SOS = "com.guvenliadimlar.app.TRIGGER_SOS"
        const val ACTION_NEW_APP_INSTALLED = "com.guvenliadimlar.app.NEW_APP_INSTALLED"
        const val EXTRA_PACKAGE_NAME = "pkg"
        private const val CHANNEL_ID = "guvenli_adimlar_channel"
        private const val NOTIFICATION_ID = 1
    }
}

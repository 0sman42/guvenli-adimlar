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
import com.guvenliadimlar.app.model.ChildStatus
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
            val (breached, _) = LocationTracker.isOutsideSafeZone(policy.safeZone, loc.latitude, loc.longitude)
            val prevBreached = prefs.lastSafeZoneBreached
            if (breached && !prevBreached) {
                prefs.lastSafeZoneBreached = true
                thread(isDaemon = true) {
                    pushGeofenceAlert(loc.latitude, loc.longitude, policy.safeZone.name)
                    pushStatusNow()
                }
            } else if (!breached && prevBreached) {
                prefs.lastSafeZoneBreached = false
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
            ACTION_TRIGGER_SOS -> {
                handleTriggerSos()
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
                val hasLoc = ContextCompat.checkSelfPermission(
                    this, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(
                        this, Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                val fgsType = if (hasLoc) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                }
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val hasLoc = ContextCompat.checkSelfPermission(
                    this, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(
                        this, Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                if (hasLoc) {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {}
    }

    private fun startCommandStreamListener() {
        cmdThread?.interrupt()
        cmdThread = thread(name = "GaCmdStream", isDaemon = true) {
            val code = prefs.familyCode
            // Catch up on any recent command missed while offline
            val missed = CloudSyncHelper.pullRecentCommands(code, since = "10m")
            for (cmd in missed) {
                handleIncomingCommand(cmd)
            }
            // Live NDJSON stream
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
                    if (activeOverlayScope == LockScope.SCHEDULE_OR_REMOTE) {
                        removeOverlay()
                    }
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
        }
    }

    private fun handleTriggerSos() {
        val loc = locationTracker.getBestLocation()
        val sos = SosAlert(
            active = true,
            timestampMs = System.currentTimeMillis(),
            lat = loc?.lat ?: 0.0,
            lon = loc?.lon ?: 0.0,
            message = "${prefs.childName} acil durum (SOS) sinyali gönderdi!"
        )
        prefs.saveSosAlert(sos)
        thread(isDaemon = true) {
            CloudSyncHelper.pushEncrypted(prefs.familyCode, CloudSyncHelper.CHANNEL_SOS, sos.toJson().toString())
            pushStatusNow()
        }
        // Also try getting a fresh GPS fix immediately and resend updated SOS
        locationTracker.requestFreshFix { freshLoc ->
            if (freshLoc != null) {
                val updatedSos = sos.copy(lat = freshLoc.latitude, lon = freshLoc.longitude)
                prefs.saveSosAlert(updatedSos)
                thread(isDaemon = true) {
                    CloudSyncHelper.pushEncrypted(
                        prefs.familyCode,
                        CloudSyncHelper.CHANNEL_SOS,
                        updatedSos.toJson().toString()
                    )
                    pushStatusNow()
                }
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
            // Never overwrite local policy with null or older version (protects against ntfy 12h expiry)
            if (remotePolicy.version > localPolicy.version) {
                prefs.savePolicyConfig(remotePolicy)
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

        val (szBreached, szDist) = LocationTracker.isOutsideSafeZone(policy.safeZone, lat, lon)
        val usageAll = UsageStatsHelper.getDailyUsage(this, policy.appLimitsMinutes.keys)
        val totalMinutes = usageAll.sumOf { it.usedSeconds } / 60L

        // Cap payload to stay comfortably under ntfy.sh limits: top 35 + all limited apps
        val limitedPkgs = policy.appLimitsMinutes.keys
        val cappedApps = (usageAll.take(35) + usageAll.filter { limitedPkgs.contains(it.packageName) })
            .distinctBy { it.packageName }

        val fgPkg = UsageStatsHelper.getForegroundApp(this)
        val currentAppName = if (!fgPkg.isNullOrBlank() && fgPkg != packageName) {
            UsageStatsHelper.getAppName(this, fgPkg)
        } else {
            ""
        }

        val (batteryPct, isCharging) = readBatteryStatus()
        val perms = UsageStatsHelper.getPermissionHealth(this, DnsFilterVpnService.isRunning)
        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val domains = DnsFilterVpnService.recentDomains.take(20).ifEmpty { prefs.getRecentDomains() }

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
            settingsLocked = prefs.lockSettings,
            policyVersion = policy.version,
            safeZoneBreached = szBreached,
            safeZoneDistanceMeters = szDist,
            permissions = perms,
            sos = prefs.getSosAlert(),
            apps = cappedApps,
            recentDomains = domains
        )

        return CloudSyncHelper.pushEncrypted(code, CloudSyncHelper.CHANNEL_STATUS, status.toJson().toString())
    }

    private fun pushGeofenceAlert(lat: Double, lon: Double, zoneName: String) {
        val alert = JSONObject().apply {
            put("zone", zoneName)
            put("lat", lat)
            put("lon", lon)
            put("ts", System.currentTimeMillis())
        }
        CloudSyncHelper.pushEncrypted(prefs.familyCode, CloudSyncHelper.CHANNEL_GEOFENCE, alert.toString())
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
        val cal = Calendar.getInstance()
        val decision = enforcer.evaluate(
            foregroundPkg = fgPkg,
            ownPackage = packageName,
            launcherPackages = UsageStatsHelper.getLauncherPackages(this),
            appLabelResolver = { UsageStatsHelper.getAppName(this, it) },
            nowMs = System.currentTimeMillis(),
            currentHour = cal.get(Calendar.HOUR_OF_DAY),
            currentMinute = cal.get(Calendar.MINUTE),
            lockSettings = prefs.lockSettings,
            policy = policy,
            usageSecondsByPkg = usageMap
        )
        if (decision.shouldLock) {
            showDirectScreenLockOverlay(decision)
        }
    }

    private fun showDirectScreenLockOverlay(decision: EnforcementDecision) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            return
        }
        if (overlayView != null) return

        // Kick blocked app back to Home screen immediately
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

        val titleView = TextView(this).apply {
            text = decision.title
            setTextColor(Color.parseColor("#F87171"))
            textSize = 23f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
        }
        card.addView(titleView)

        val msgView = TextView(this).apply {
            text = decision.message
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, 28, 0, 40)
        }
        card.addView(msgView)

        val pinInput = EditText(this).apply {
            hint = "4 Haneli Ebeveyn PIN Şifresi"
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            textSize = 18f
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setPadding(32, 28, 32, 28)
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

        card.addView(Space(this).apply { minimumHeight = 28 })

        val scopeLabel = when (decision.scope) {
            LockScope.SETTINGS -> "Ayarlar için"
            LockScope.APP_LIMIT -> "Bu uygulama için"
            LockScope.SCHEDULE_OR_REMOTE -> "Bu kilit için"
            null -> ""
        }

        val btnUnlock = Button(this).apply {
            text = "🔑 PIN ile Geçici İzin ($scopeLabel 5 Dk)"
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setPadding(32, 30, 32, 30)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#10B981"))
                cornerRadius = 24f
            }
            setOnClickListener {
                val entered = pinInput.text.toString().trim()
                if (prefs.checkPin(entered)) {
                    val scope = decision.scope
                    if (scope != null) {
                        enforcer.grantTemporaryUnlock(scope, decision.targetPackage, System.currentTimeMillis())
                    }
                    removeOverlay()
                    Toast.makeText(
                        this@SafetyForegroundService,
                        "$scopeLabel 5 dakika geçici izin verildi.",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        this@SafetyForegroundService,
                        "Hatalı Ebeveyn PIN şifresi!",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        card.addView(btnUnlock, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        card.addView(Space(this).apply { minimumHeight = 20 })

        val btnHome = Button(this).apply {
            text = "🏠 Ana Ekrana Dön"
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(32, 28, 32, 28)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#3B82F6"))
                cornerRadius = 24f
            }
            setOnClickListener {
                try {
                    val hIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    startActivity(hIntent)
                } catch (_: Exception) {}
                removeOverlay()
            }
        }
        card.addView(btnHome, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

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

    private fun removeOverlay() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        overlayView?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {}
        }
        overlayView = null
        activeOverlayScope = null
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
                try {
                    ringtone.stop()
                } catch (_: Exception) {}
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
                applicationContext,
                777,
                restartIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.set(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 3_000L,
                pending
            )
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
        try {
            activeRingtone?.stop()
        } catch (_: Exception) {}
        activeRingtone = null
        removeOverlay()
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
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_SYNC_NOW = "com.guvenliadimlar.app.SYNC_NOW"
        const val ACTION_TRIGGER_SOS = "com.guvenliadimlar.app.TRIGGER_SOS"
        private const val CHANNEL_ID = "guvenli_adimlar_channel"
        private const val NOTIFICATION_ID = 1
    }
}

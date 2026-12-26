package com.guvenliadimlar.app.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.guvenliadimlar.app.BuildConfig
import com.guvenliadimlar.app.data.PrefsManager
import com.guvenliadimlar.app.model.ChildProfile
import com.guvenliadimlar.app.model.ChildStatus
import com.guvenliadimlar.app.model.ExtensionRequest
import com.guvenliadimlar.app.model.ParentCommand
import com.guvenliadimlar.app.model.PolicyConfig
import com.guvenliadimlar.app.model.SafeZone
import com.guvenliadimlar.app.model.ScheduleRule
import com.guvenliadimlar.app.model.SosAlert
import com.guvenliadimlar.app.receiver.SafetyDeviceAdminReceiver
import com.guvenliadimlar.app.security.CryptoHelper
import com.guvenliadimlar.app.service.DnsFilterVpnService
import com.guvenliadimlar.app.service.ParentAlertService
import com.guvenliadimlar.app.service.SafetyForegroundService
import com.guvenliadimlar.app.sync.CloudSyncHelper
import com.guvenliadimlar.app.sync.UpdateChecker
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.json.JSONObject
import java.util.UUID
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var rootLayout: LinearLayout

    private val refreshHandler = Handler(Looper.getMainLooper())
    private var parentTabIndex: Int = 0
    private var isParentFetching: Boolean = false
    private var pendingQrTarget: String = "role" // "role" or "add_child"
    private var pendingCodeInputRef: EditText? = null
    private var pendingNameInputRef: EditText? = null
    private var updateCheckDoneThisSession = false

    private val qrScannerLauncher = registerForActivityResult(ScanContract()) { result ->
        val raw = result.contents ?: return@registerForActivityResult
        val parsed = QrCodeHelper.parsePairingUri(raw)
        if (parsed == null) {
            toast("Geçersiz QR kodu. Lütfen Güvenli Adımlar eşleştirme QR kodunu okutun.")
            return@registerForActivityResult
        }
        val (code, scannedName) = parsed
        if (pendingQrTarget == "add_child") {
            val profile = ChildProfile(
                name = scannedName ?: "Çocuk",
                familyCode = code
            )
            prefs.addOrUpdateChildProfile(profile)
            prefs.activeChildId = profile.id
            restartParentAlertServiceIfEnabled()
            toast("${profile.name} eklendi!")
            renderCurrentScreen()
            fetchParentData(silent = false)
        } else {
            pendingCodeInputRef?.setText(code)
            if (!scannedName.isNullOrBlank()) pendingNameInputRef?.setText(scannedName)
            toast("QR kod başarıyla okundu!")
        }
    }

    private val parentAutoRefresh = object : Runnable {
        override fun run() {
            if (prefs.role == "parent" && prefs.getActiveChildProfile() != null) {
                fetchParentData(silent = true)
            }
            refreshHandler.postDelayed(this, 30_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PrefsManager(this)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(UiKit.COLOR_CANVAS)
            isFillViewport = true
        }
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiKit.dp(this@MainActivity, 16)
            setPadding(pad, UiKit.dp(this@MainActivity, 22), pad, UiKit.dp(this@MainActivity, 28))
        }
        scroll.addView(rootLayout)
        setContentView(scroll)

        renderCurrentScreen()

        if (prefs.autoUpdateCheckEnabled && !updateCheckDoneThisSession) {
            updateCheckDoneThisSession = true
            checkForUpdates(silentIfUpToDate = true)
        }
    }

    override fun onResume() {
        super.onResume()
        when (prefs.role) {
            "child" -> {
                if (prefs.familyCode.length >= 8) {
                    ensureChildServiceRunning()
                    renderCurrentScreen()
                }
            }
            "parent" -> {
                ensureParentAlertServiceState()
                refreshHandler.removeCallbacks(parentAutoRefresh)
                refreshHandler.post(parentAutoRefresh)
            }
        }
    }

    override fun onPause() {
        refreshHandler.removeCallbacks(parentAutoRefresh)
        super.onPause()
    }

    private fun ensureChildServiceRunning() {
        try {
            ContextCompat.startForegroundService(this, Intent(this, SafetyForegroundService::class.java))
        } catch (_: Exception) {}
    }

    private fun ensureParentAlertServiceState() {
        try {
            val intent = Intent(this, ParentAlertService::class.java)
            if (prefs.role == "parent" && prefs.parentBgAlertsEnabled && prefs.getChildProfiles().isNotEmpty()) {
                ContextCompat.startForegroundService(this, intent)
            } else {
                stopService(intent)
            }
        } catch (_: Exception) {}
    }

    private fun restartParentAlertServiceIfEnabled() {
        if (prefs.role == "parent" && prefs.parentBgAlertsEnabled) {
            try {
                ContextCompat.startForegroundService(this, Intent(this, ParentAlertService::class.java))
            } catch (_: Exception) {}
        }
    }

    private fun renderCurrentScreen() {
        rootLayout.removeAllViews()
        pendingCodeInputRef = null
        pendingNameInputRef = null

        when (prefs.role) {
            "parent" -> {
                val active = prefs.getActiveChildProfile()
                if (active == null) {
                    renderRoleSelectionScreen()
                } else {
                    renderParentDashboard(active)
                }
            }
            "child" -> {
                if (prefs.familyCode.length < 8) {
                    renderRoleSelectionScreen()
                } else {
                    ensureChildServiceRunning()
                    addHeader(
                        "👧 Çocuk Koruması Aktif",
                        "${prefs.childName} • Şifreli v${BuildConfig.VERSION_NAME}"
                    )
                    ChildDashboardRenderer.render(
                        context = this,
                        root = rootLayout,
                        prefs = prefs,
                        code = prefs.familyCode,
                        cb = buildChildCallbacks()
                    )
                }
            }
            else -> renderRoleSelectionScreen()
        }
    }

    // =========================================================================
    // ROLE SELECTION & QR PAIRING
    // =========================================================================
    private fun renderRoleSelectionScreen() {
        addHeader("🛡️ Güvenli Adımlar", "Uçtan uca şifreli aile güvenliği • v${BuildConfig.VERSION_NAME}")

        val setupCard = UiKit.card(this)
        setupCard.addView(UiKit.sectionTitle(this, "1. Aile Güvenlik Kodu"))
        setupCard.addView(UiKit.spacer(this, 6))
        setupCard.addView(
            UiKit.bodyText(
                this,
                "Ebeveyn ve çocuk telefonlarını aynı 12 haneli kod veya QR kod ile eşleştirin. Tüm veriler AES-256-GCM + GZIP ile şifrelenir."
            )
        )
        setupCard.addView(UiKit.spacer(this, 10))

        val codeInput = UiKit.editText(this, "12 haneli kod (Örn: 849201736482)", InputType.TYPE_CLASS_NUMBER)
        pendingCodeInputRef = codeInput
        setupCard.addView(codeInput)
        setupCard.addView(UiKit.spacer(this, 8))

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(
            UiKit.button(this, "🔐 Üret", UiKit.COLOR_BLUE) {
                codeInput.setText(CryptoHelper.generate12DigitCode())
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(this@MainActivity, 4)
            }
        )
        btnRow.addView(
            UiKit.button(this, "📷 QR Tara", UiKit.COLOR_EMERALD) {
                launchQrScanner("role")
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(this@MainActivity, 4)
                marginEnd = UiKit.dp(this@MainActivity, 4)
            }
        )
        btnRow.addView(
            UiKit.button(this, "📋 Kopyala", UiKit.COLOR_SLATE) {
                val txt = codeInput.text.toString().trim()
                if (txt.isEmpty()) toast("Önce kod girin veya üretin.") else copyToClipboard("Aile Kodu", txt)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(this@MainActivity, 4)
            }
        )
        setupCard.addView(btnRow)

        setupCard.addView(UiKit.spacer(this, 14))
        setupCard.addView(UiKit.sectionTitle(this, "2. Çocuk Adı & Ebeveyn PIN'i"))
        setupCard.addView(UiKit.spacer(this, 8))

        val childNameInput = UiKit.editText(this, "Çocuk adı (İsteğe bağlı, örn: Ela)")
        pendingNameInputRef = childNameInput
        setupCard.addView(childNameInput)
        setupCard.addView(UiKit.spacer(this, 8))

        val pinInput = UiKit.editText(
            this,
            "4 haneli Ebeveyn PIN şifresi (Çocuk modu için zorunlu)",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        )
        setupCard.addView(pinInput)
        rootLayout.addView(setupCard)
        rootLayout.addView(UiKit.spacer(this, 14))

        val parentCard = UiKit.card(this, strokeColor = Color.parseColor("#065F46"))
        parentCard.addView(UiKit.sectionTitle(this, "👨‍👩‍👧 Ebeveyn Telefonu", Color.parseColor("#6EE7B7")))
        parentCard.addView(UiKit.spacer(this, 4))
        parentCard.addView(
            UiKit.bodyText(
                this,
                "Çoklu çocuk yönetimi, arka plan bildirimleri, aç/kapa özellik merkezi, konum geçmişi, haftalık grafik ve web filtresi."
            )
        )
        parentCard.addView(UiKit.spacer(this, 10))
        parentCard.addView(UiKit.button(this, "Bu Telefon: Ebeveyn Paneli", UiKit.COLOR_EMERALD) {
            val c = codeInput.text.toString().trim()
            if (c.length < 8) {
                toast("Lütfen en az 8-12 haneli bir Aile Kodu girin.")
            } else {
                prefs.saveRoleSetup("parent", c, childNameInput.text.toString().trim(), null)
                parentTabIndex = 0
                ensureParentAlertServiceState()
                renderCurrentScreen()
                refreshHandler.removeCallbacks(parentAutoRefresh)
                refreshHandler.post(parentAutoRefresh)
            }
        })
        rootLayout.addView(parentCard)
        rootLayout.addView(UiKit.spacer(this, 12))

        val childCard = UiKit.card(this, strokeColor = Color.parseColor("#92400E"))
        childCard.addView(UiKit.sectionTitle(this, "👧 Çocuk Telefonu", Color.parseColor("#FCD34D")))
        childCard.addView(UiKit.spacer(this, 4))
        childCard.addView(
            UiKit.bodyText(
                this,
                "Şifreli koruma servisi, tam ekran uygulama kilidi, +15 dk süre isteme, aile mesajı, DNS filtresi ve SOS butonu."
            )
        )
        childCard.addView(UiKit.spacer(this, 10))
        childCard.addView(UiKit.button(this, "Bu Telefon: Çocuk Koruması", UiKit.COLOR_AMBER) {
            val c = codeInput.text.toString().trim()
            val p = pinInput.text.toString().trim()
            when {
                c.length < 8 -> toast("Lütfen Ebeveyn telefonundaki 12 haneli kodu girin.")
                p.length < 4 -> toast("En az 4 haneli Ebeveyn PIN şifresi belirleyin.")
                else -> {
                    prefs.saveRoleSetup("child", c, childNameInput.text.toString().trim(), p)
                    renderCurrentScreen()
                }
            }
        })
        rootLayout.addView(childCard)
    }

    private fun launchQrScanner(target: String) {
        pendingQrTarget = target
        val options = ScanOptions().apply {
            setPrompt("Güvenli Adımlar eşleştirme QR kodunu kameraya gösterin")
            setBeepEnabled(true)
            setOrientationLocked(true)
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        }
        qrScannerLauncher.launch(options)
    }

    // =========================================================================
    // PARENT DASHBOARD WIRING
    // =========================================================================
    private fun renderParentDashboard(active: ChildProfile) {
        val code = active.familyCode
        addHeader("👨‍👩‍👧 Ebeveyn Paneli", "${active.name} • Şifreli v${BuildConfig.VERSION_NAME}")

        ParentDashboardRenderer.render(
            context = this,
            root = rootLayout,
            prefs = prefs,
            activeProfile = active,
            profiles = prefs.getChildProfiles(),
            activeTab = parentTabIndex,
            status = prefs.getLastChildStatus(code),
            localSos = prefs.getSosAlert(code),
            localExt = prefs.getPendingExtension(code),
            cb = buildParentCallbacks(active)
        )
    }

    private fun buildParentCallbacks(active: ChildProfile): ParentDashboardCallbacks {
        val code = active.familyCode
        return ParentDashboardCallbacks(
            onSelectTab = { idx ->
                parentTabIndex = idx
                renderCurrentScreen()
            },
            onSelectChild = { profile ->
                prefs.activeChildId = profile.id
                prefs.familyCode = profile.familyCode
                renderCurrentScreen()
                fetchParentData(silent = true)
            },
            onAddChildDialog = { showAddChildDialog() },
            onRemoveChildDialog = { profile ->
                AlertDialog.Builder(this)
                    .setTitle("Profili Kaldır")
                    .setMessage("'${profile.name}' profilini ebeveyn listesinden kaldırmak istiyor musunuz?")
                    .setPositiveButton("Kaldır") { _, _ ->
                        prefs.removeChildProfile(profile.id)
                        restartParentAlertServiceIfEnabled()
                        renderCurrentScreen()
                    }
                    .setNegativeButton("İptal", null)
                    .show()
            },
            onOpenMaps = { lat, lon, emptyMsg -> openMaps(lat, lon, emptyMsg) },
            onClearSos = {
                prefs.saveSosAlert(SosAlert(active = false), code)
                sendParentCommand(code, ParentCommand.TYPE_CLEAR_SOS) { toast("SOS kapatıldı.") }
                renderCurrentScreen()
            },
            onApproveExtension = { ext ->
                prefs.savePendingExtension(ExtensionRequest(active = false), code)
                val isQuota = ext.packageName.isBlank() || ext.packageName == "__DAILY_QUOTA__"
                val type = if (isQuota) ParentCommand.TYPE_GRANT_BONUS_QUOTA else ParentCommand.TYPE_GRANT_BONUS_APP
                val payload = if (isQuota) {
                    JSONObject().put("minutes", ext.requestedMinutes).toString()
                } else {
                    JSONObject().put("pkg", ext.packageName).put("minutes", ext.requestedMinutes).toString()
                }
                sendParentCommand(code, type, payload) {
                    toast("+${ext.requestedMinutes} dk ek süre onaylandı.")
                }
                renderCurrentScreen()
            },
            onDenyExtension = {
                prefs.savePendingExtension(ExtensionRequest(active = false), code)
                sendParentCommand(code, ParentCommand.TYPE_DENY_EXTENSION) { toast("İstek reddedildi.") }
                renderCurrentScreen()
            },
            onApproveNewApp = { pkg, name ->
                val policy = prefs.getPolicyConfig(code)
                val updated = policy.copy(approvedPackages = policy.approvedPackages + pkg)
                updateAndPushPolicy(code, updated, "$name onaylandı.")
                sendParentCommand(code, ParentCommand.TYPE_APPROVE_APP, JSONObject().put("pkg", pkg).toString())
            },
            onWakeAndRefresh = {
                toast("Anlık sinyal istendi...")
                sendParentCommand(code, ParentCommand.TYPE_WAKEUP_AND_SYNC)
                fetchParentData(silent = false)
            },
            onShowRemoteLockDialog = { showRemoteLockDialog(code) },
            onPlaySound = {
                sendParentCommand(code, ParentCommand.TYPE_PLAY_SOUND) {
                    toast("Çaldırma sinyali gönderildi (10 sn alarm).")
                }
            },
            onSendFamilyMessageDialog = { showFamilyMessageDialog(code) },
            onGrantBonusQuota = { mins ->
                val today = PrefsManager.todayDateStr()
                val policy = prefs.getPolicyConfig(code)
                val cur = if (policy.dailyQuota.bonusDate == today) policy.dailyQuota.bonusMinutesToday else 0
                val updated = policy.copy(
                    dailyQuota = policy.dailyQuota.copy(bonusMinutesToday = cur + mins, bonusDate = today)
                )
                updateAndPushPolicy(code, updated, "+$mins dk ödül süresi eklendi.")
                sendParentCommand(code, ParentCommand.TYPE_GRANT_BONUS_QUOTA, JSONObject().put("minutes", mins).toString())
            },
            onEditDailyQuotaDialog = { showEditDailyQuotaDialog(code) },
            onSetAppLimitDialog = { pkg, appName, limit -> showSetLimitDialog(code, pkg, appName, limit) },
            onUpdatePolicy = { newPolicy, msg -> updateAndPushPolicy(code, newPolicy, msg) },
            onAddScheduleDialog = { showAddScheduleDialog(code) },
            onAddSafeZoneDialog = { lat, lon -> showAddSafeZoneDialog(code, lat, lon) },
            onAddBlockedDomainDialog = { showAddBlockedDomainDialog(code) },
            onShowQrDialog = { fc, nm -> showQrCodeDialog(fc, nm) },
            onCopyCode = { fc -> copyToClipboard("Güvenli Adımlar Aile Kodu", fc) },
            onCheckUpdates = { checkForUpdates(silentIfUpToDate = false) },
            onToggleParentBgAlerts = { enabled ->
                prefs.parentBgAlertsEnabled = enabled
                ensureParentAlertServiceState()
                toast("Arka plan bildirimleri: ${if (enabled) "Aktif" else "Pasif"}")
                renderCurrentScreen()
            },
            onLocalPrefsChanged = { renderCurrentScreen() },
            onResetParentRole = {
                AlertDialog.Builder(this)
                    .setTitle("Ebeveyn Oturumunu Sıfırla")
                    .setMessage("Tüm çocuk profillerini ve yerel ayarları temizleyip başlangıç ekranına dönmek istiyor musunuz?")
                    .setPositiveButton("Sıfırla") { _, _ ->
                        stopService(Intent(this, ParentAlertService::class.java))
                        prefs.clearAllSync()
                        renderCurrentScreen()
                    }
                    .setNegativeButton("İptal", null)
                    .show()
            }
        )
    }

    private fun fetchParentData(silent: Boolean) {
        if (isParentFetching) return
        val active = prefs.getActiveChildProfile() ?: return
        val code = active.familyCode
        if (code.length < 8) return
        isParentFetching = true
        if (!silent) toast("Buluttan güncel veriler alınıyor...")

        thread(isDaemon = true) {
            try {
                val statusObj = CloudSyncHelper.pullLatestEncrypted(code, CloudSyncHelper.CHANNEL_STATUS, since = "12h")
                val parsedStatus = ChildStatus.fromJson(statusObj)
                if (parsedStatus != null) {
                    prefs.saveLastChildStatus(parsedStatus, code)
                    if (parsedStatus.pendingExtension.active &&
                        parsedStatus.pendingExtension.timestampMs > prefs.getPendingExtension(code).timestampMs
                    ) {
                        prefs.savePendingExtension(parsedStatus.pendingExtension, code)
                    }
                }

                val sosObj = CloudSyncHelper.pullLatestEncrypted(code, CloudSyncHelper.CHANNEL_SOS, since = "12h")
                if (sosObj != null) {
                    val remoteSos = SosAlert.fromJson(sosObj)
                    val localSos = prefs.getSosAlert(code)
                    if (remoteSos.timestampMs > localSos.timestampMs) {
                        prefs.saveSosAlert(remoteSos, code)
                    } else if (parsedStatus != null && !parsedStatus.sos.active && localSos.active &&
                        parsedStatus.timestampMs > localSos.timestampMs + 5_000L
                    ) {
                        prefs.saveSosAlert(SosAlert(active = false), code)
                    }
                }

                val localPolicy = prefs.getPolicyConfig(code)
                val cloudPolicyObj = CloudSyncHelper.pullLatestEncrypted(code, CloudSyncHelper.CHANNEL_POLICY, since = "12h")
                val cloudVersion = cloudPolicyObj?.optLong("version", 0L) ?: 0L
                if (localPolicy.version > 0L && cloudVersion < localPolicy.version) {
                    CloudSyncHelper.pushEncrypted(code, CloudSyncHelper.CHANNEL_POLICY, localPolicy.toJson().toString())
                }

                runOnUiThread {
                    if (prefs.role == "parent") renderCurrentScreen()
                }
            } finally {
                isParentFetching = false
            }
        }
    }

    private fun updateAndPushPolicy(code: String, basePolicy: PolicyConfig, toastMsg: String) {
        val nextVersion = maxOf(System.currentTimeMillis(), prefs.getPolicyConfig(code).version + 1L)
        val policy = basePolicy.copy(version = nextVersion)
        prefs.savePolicyConfig(policy, code)
        thread(isDaemon = true) {
            val ok = CloudSyncHelper.pushEncrypted(code, CloudSyncHelper.CHANNEL_POLICY, policy.toJson().toString())
            if (ok) {
                CloudSyncHelper.sendCommand(
                    code,
                    ParentCommand(UUID.randomUUID().toString(), ParentCommand.TYPE_REFRESH_POLICY)
                )
            }
            runOnUiThread {
                toast(if (ok) toastMsg else "Buluta gönderilemedi. İnterneti kontrol edin.")
                if (prefs.role == "parent") renderCurrentScreen()
            }
        }
    }

    private fun sendParentCommand(
        code: String,
        type: String,
        payloadJson: String = "{}",
        onDone: (() -> Unit)? = null
    ) {
        val cmd = ParentCommand(UUID.randomUUID().toString(), type, payloadJson, System.currentTimeMillis())
        thread(isDaemon = true) {
            val ok = CloudSyncHelper.sendCommand(code, cmd)
            runOnUiThread {
                if (ok) onDone?.invoke() else toast("Komut gönderilemedi.")
            }
        }
    }

    // =========================================================================
    // PARENT DIALOGS
    // =========================================================================
    private fun showAddChildDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = UiKit.dp(this@MainActivity, 16)
            setPadding(p, p, p, p)
        }
        val nameIn = EditText(this).apply { hint = "Çocuk Adı (Örn: Kerem)" }
        val codeIn = EditText(this).apply {
            hint = "12 Haneli Aile Kodu (boş bırakırsanız üretilir)"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        container.addView(nameIn)
        container.addView(codeIn)

        AlertDialog.Builder(this)
            .setTitle("➕ Yeni Çocuk Cihazı Ekle")
            .setView(container)
            .setNeutralButton("📷 QR Tara") { _, _ -> launchQrScanner("add_child") }
            .setPositiveButton("Ekle") { _, _ ->
                val name = nameIn.text.toString().trim().ifBlank { "Çocuk" }
                val rawCode = codeIn.text.toString().trim()
                val code = if (rawCode.length >= 8) rawCode else CryptoHelper.generate12DigitCode()
                val profile = ChildProfile(name = name, familyCode = code)
                prefs.addOrUpdateChildProfile(profile)
                prefs.activeChildId = profile.id
                restartParentAlertServiceIfEnabled()
                toast("$name eklendi. QR kodu çocuk telefonundan taratabilirsiniz.")
                renderCurrentScreen()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showQrCodeDialog(code: String, childName: String) {
        val uri = QrCodeHelper.buildPairingUri(code, childName)
        val bmp = QrCodeHelper.generateQrBitmap(uri, 640)
        if (bmp == null) {
            toast("QR kod oluşturulamadı.")
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val p = UiKit.dp(this@MainActivity, 18)
            setPadding(p, p, p, p)
        }
        layout.addView(ImageView(this).apply {
            setImageBitmap(bmp)
            adjustViewBounds = true
        })
        layout.addView(TextView(this).apply {
            text = "Çocuk telefonundan '📷 QR Tara' butonuna basıp okutun.\nKod: $code"
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(this@MainActivity, 12), 0, 0)
        })
        AlertDialog.Builder(this)
            .setTitle("📷 $childName — Eşleştirme QR")
            .setView(layout)
            .setPositiveButton("Kapat", null)
            .show()
    }

    private fun showFamilyMessageDialog(code: String) {
        val input = EditText(this).apply {
            hint = "Örn: Yemek hazır, sofraya gel 😊"
        }
        AlertDialog.Builder(this)
            .setTitle("💬 Hızlı Aile Mesajı Gönder")
            .setMessage("Mesaj çocuğun ekranında anında görünür ve 'Gördüm' diyene kadar kalır.")
            .setView(input)
            .setPositiveButton("Gönder") { _, _ ->
                val txt = input.text.toString().trim()
                if (txt.isEmpty()) return@setPositiveButton
                sendParentCommand(
                    code,
                    ParentCommand.TYPE_FAMILY_MESSAGE,
                    JSONObject().put("text", txt).toString()
                ) { toast("Mesaj gönderildi!") }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showEditDailyQuotaDialog(code: String) {
        val policy = prefs.getPolicyConfig(code)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = UiKit.dp(this@MainActivity, 16)
            setPadding(p, p, p, p)
        }
        val wdIn = EditText(this).apply {
            hint = "Hafta içi dakika (Örn: 120)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(policy.dailyQuota.weekdayMinutes.toString())
        }
        val weIn = EditText(this).apply {
            hint = "Hafta sonu dakika (Örn: 180)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(policy.dailyQuota.weekendMinutes.toString())
        }
        layout.addView(TextView(this).apply { text = "Hafta içi (dk):" })
        layout.addView(wdIn)
        layout.addView(TextView(this).apply { text = "Hafta sonu (dk):" })
        layout.addView(weIn)

        AlertDialog.Builder(this)
            .setTitle("Günlük Toplam Ekran Kotası")
            .setView(layout)
            .setPositiveButton("Kaydet") { _, _ ->
                val wd = (wdIn.text.toString().toIntOrNull() ?: 120).coerceIn(10, 1440)
                val we = (weIn.text.toString().toIntOrNull() ?: 180).coerceIn(10, 1440)
                val updated = policy.copy(
                    dailyQuota = policy.dailyQuota.copy(weekdayMinutes = wd, weekendMinutes = we)
                )
                updateAndPushPolicy(code, updated, "Günlük kota güncellendi ($wd / $we dk).")
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showAddScheduleDialog(code: String) {
        var sh = 22
        var sm = 0
        var eh = 7
        var em = 0

        val nameIn = EditText(this).apply { hint = "Kural adı (Örn: Uyku Saati, Ders Saati)" }
        val dayChoices = arrayOf("Her Gün", "Hafta İçi (Pzt-Cum)", "Hafta Sonu (Cmt-Paz)")
        var dayIdx = 0

        AlertDialog.Builder(this)
            .setTitle("Yeni Zaman Kuralı — Adı")
            .setView(nameIn)
            .setSingleChoiceItems(dayChoices, 0) { _, which -> dayIdx = which }
            .setPositiveButton("Başlangıç Saatini Seç") { _, _ ->
                val ruleName = nameIn.text.toString().trim().ifBlank { "Zaman Kilidi" }
                val selectedDays = when (dayIdx) {
                    1 -> ScheduleRule.WEEKDAYS
                    2 -> ScheduleRule.WEEKEND
                    else -> ScheduleRule.ALL_DAYS
                }
                TimePickerDialog(this, { _, h1, m1 ->
                    sh = h1; sm = m1
                    TimePickerDialog(this, { _, h2, m2 ->
                        eh = h2; em = m2
                        val policy = prefs.getPolicyConfig(code)
                        val rule = ScheduleRule(
                            name = ruleName,
                            enabled = true,
                            startHour = sh,
                            startMinute = sm,
                            endHour = eh,
                            endMinute = em,
                            daysOfWeek = selectedDays
                        )
                        updateAndPushPolicy(
                            code,
                            policy.copy(
                                schedules = policy.schedules + rule,
                                features = policy.features.copy(schedulesEnabled = true)
                            ),
                            "$ruleName (${rule.formatRange()}) eklendi."
                        )
                    }, eh, em, true).apply { setTitle("Bitiş Saati") }.show()
                }, sh, sm, true).apply { setTitle("Başlangıç Saati") }.show()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showAddSafeZoneDialog(code: String, lat: Double, lon: Double) {
        if (lat == 0.0 && lon == 0.0) {
            toast("Henüz çocuk cihazından geçerli konum gelmedi.")
            return
        }
        val nameIn = EditText(this).apply { hint = "Bölge adı (Örn: Ev, Okul, Kurs)" }
        val radii = arrayOf("150 metre", "300 metre", "500 metre", "1000 metre")
        val radiiVals = intArrayOf(150, 300, 500, 1000)
        var radIdx = 1

        AlertDialog.Builder(this)
            .setTitle("Yeni Güvenli Bölge")
            .setView(nameIn)
            .setSingleChoiceItems(radii, radIdx) { _, which -> radIdx = which }
            .setPositiveButton("Kaydet") { _, _ ->
                val name = nameIn.text.toString().trim().ifBlank { "Güvenli Bölge" }
                val policy = prefs.getPolicyConfig(code)
                val zone = SafeZone(
                    id = UUID.randomUUID().toString(),
                    enabled = true,
                    name = name,
                    lat = lat,
                    lon = lon,
                    radiusMeters = radiiVals[radIdx]
                )
                updateAndPushPolicy(
                    code,
                    policy.copy(
                        safeZones = policy.safeZones + zone,
                        features = policy.features.copy(safeZonesEnabled = true)
                    ),
                    "$name (${radii[radIdx]}) eklendi."
                )
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showSetLimitDialog(code: String, pkg: String, appName: String, currentLimit: Long?) {
        val input = EditText(this).apply {
            hint = "Günlük dakika (0 = sınırı kaldır)"
            inputType = InputType.TYPE_CLASS_NUMBER
            if (currentLimit != null && currentLimit > 0L) setText(currentLimit.toString())
        }
        AlertDialog.Builder(this)
            .setTitle("$appName — Günlük Süre Sınırı")
            .setMessage("Süre dolduğunda tam ekran Ebeveyn PIN kilidi devreye girer.")
            .setView(input)
            .setPositiveButton("Kaydet") { _, _ ->
                val mins = input.text.toString().toLongOrNull() ?: 0L
                val policy = prefs.getPolicyConfig(code)
                val newLimits = policy.appLimitsMinutes.toMutableMap()
                if (mins <= 0L) newLimits.remove(pkg) else newLimits[pkg] = mins
                updateAndPushPolicy(
                    code,
                    policy.copy(appLimitsMinutes = newLimits),
                    if (mins <= 0L) "$appName sınırı kaldırıldı." else "$appName sınırı $mins dk yapıldı."
                )
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showRemoteLockDialog(code: String) {
        val options = arrayOf(
            "15 Dakika Kilitle",
            "30 Dakika Kilitle",
            "60 Dakika Kilitle",
            "Süresiz Kilitle (Ben Açana Kadar)",
            "Uzaktan Kilidi Kaldır"
        )
        AlertDialog.Builder(this)
            .setTitle("🔐 Çocuk Ekranını Uzaktan Kilitle")
            .setItems(options) { _, which ->
                val policy = prefs.getPolicyConfig(code)
                val now = System.currentTimeMillis()
                when (which) {
                    0, 1, 2 -> {
                        val mins = when (which) {
                            0 -> 15L
                            1 -> 30L
                            else -> 60L
                        }
                        updateAndPushPolicy(
                            code,
                            policy.copy(remoteLockIndefinite = false, remoteLockUntilMs = now + mins * 60_000L),
                            "Cihaz $mins dk kilitlendi."
                        )
                        sendParentCommand(
                            code,
                            ParentCommand.TYPE_LOCK_NOW,
                            JSONObject().put("indefinite", false).put("minutes", mins).toString()
                        )
                    }
                    3 -> {
                        updateAndPushPolicy(
                            code,
                            policy.copy(remoteLockIndefinite = true, remoteLockUntilMs = 0L),
                            "Cihaz süresiz kilitlendi."
                        )
                        sendParentCommand(
                            code,
                            ParentCommand.TYPE_LOCK_NOW,
                            JSONObject().put("indefinite", true).toString()
                        )
                    }
                    4 -> {
                        updateAndPushPolicy(
                            code,
                            policy.copy(remoteLockIndefinite = false, remoteLockUntilMs = 0L),
                            "Uzaktan kilit kaldırıldı."
                        )
                        sendParentCommand(code, ParentCommand.TYPE_UNLOCK_NOW)
                    }
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showAddBlockedDomainDialog(code: String) {
        val input = EditText(this).apply {
            hint = "Örn: ornek.com"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        AlertDialog.Builder(this)
            .setTitle("Özel Alan Adı Engelle")
            .setMessage("Alt alan adları da otomatik olarak engellenir.")
            .setView(input)
            .setPositiveButton("Engelle") { _, _ ->
                val cleaned = input.text.toString().trim()
                    .removePrefix("https://")
                    .removePrefix("http://")
                    .substringBefore("/")
                    .lowercase()
                if (cleaned.length < 3 || !cleaned.contains(".")) {
                    toast("Geçerli bir alan adı girin.")
                } else {
                    val policy = prefs.getPolicyConfig(code)
                    updateAndPushPolicy(
                        code,
                        policy.copy(blockedDomains = (policy.blockedDomains + cleaned).distinct()),
                        "$cleaned engellendi."
                    )
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    // =========================================================================
    // CHILD CALLBACKS
    // =========================================================================
    private fun buildChildCallbacks(): ChildDashboardCallbacks {
        return ChildDashboardCallbacks(
            onTriggerSos = {
                val intent = Intent(this, SafetyForegroundService::class.java).apply {
                    action = SafetyForegroundService.ACTION_TRIGGER_SOS
                }
                ContextCompat.startForegroundService(this, intent)
                toast("SOS sinyali ve konumunuz ebeveyne gönderildi!")
            },
            onRequestLocation = {
                val perms = mutableListOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    perms.add(Manifest.permission.POST_NOTIFICATIONS)
                }
                ActivityCompat.requestPermissions(this, perms.toTypedArray(), REQ_LOCATION_PERM)
            },
            onRequestBackgroundLocation = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                        REQ_BG_LOCATION_PERM
                    )
                } else {
                    openAppDetailsSettings()
                }
            },
            onOpenUsageSettings = { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
            onOpenOverlaySettings = {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            },
            onRequestBatteryExemption = {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                    try {
                        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:$packageName")
                        })
                    } catch (_: Exception) {
                        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                } else {
                    toast("Pil kısıtlaması zaten kapalı.")
                }
            },
            onActivateDeviceAdmin = {
                val comp = ComponentName(this, SafetyDeviceAdminReceiver::class.java)
                val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                if (!dpm.isAdminActive(comp)) {
                    val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, comp)
                        putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Uygulamanın izinsiz silinmesini önler.")
                    }
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, REQ_DEVICE_ADMIN)
                } else {
                    toast("Cihaz Yöneticisi zaten aktif.")
                }
            },
            onToggleDnsVpn = { isActive ->
                if (isActive) {
                    askPinThenExecute("Web & DNS filtresini kapatmak için Ebeveyn PIN girin:") {
                        prefs.dnsFilterDesired = false
                        startService(Intent(this, DnsFilterVpnService::class.java).apply {
                            action = DnsFilterVpnService.ACTION_STOP
                        })
                        toast("DNS filtresi durduruldu.")
                        renderCurrentScreen()
                    }
                } else {
                    val prep = VpnService.prepare(this)
                    if (prep != null) {
                        @Suppress("DEPRECATION")
                        startActivityForResult(prep, REQ_VPN_CONSENT)
                    } else {
                        startDnsVpn()
                    }
                }
            },
            onToggleSettingsLock = { locked ->
                if (!locked) {
                    prefs.lockSettings = true
                    toast("Ayarlar koruması açıldı.")
                    renderCurrentScreen()
                } else {
                    askPinThenExecute("Ayarlar kilidini kapatmak için Ebeveyn PIN girin:") {
                        prefs.lockSettings = false
                        toast("Ayarlar koruması kapatıldı.")
                        renderCurrentScreen()
                    }
                }
            },
            onSyncNow = {
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, SafetyForegroundService::class.java).apply {
                        action = SafetyForegroundService.ACTION_SYNC_NOW
                    }
                )
                toast("Veriler ve konum güncelleniyor...")
            },
            onCheckUpdates = { checkForUpdates(silentIfUpToDate = false) },
            onResetRole = {
                askPinThenExecute("Çocuk korumasını kaldırmak için Ebeveyn PIN girin:") {
                    val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                    val comp = ComponentName(this, SafetyDeviceAdminReceiver::class.java)
                    if (dpm.isAdminActive(comp)) {
                        try { dpm.removeActiveAdmin(comp) } catch (_: Exception) {}
                    }
                    prefs.clearAllSync()
                    stopService(Intent(this, SafetyForegroundService::class.java))
                    stopService(Intent(this, DnsFilterVpnService::class.java).apply {
                        action = DnsFilterVpnService.ACTION_STOP
                    })
                    renderCurrentScreen()
                }
            }
        )
    }

    private fun startDnsVpn() {
        prefs.dnsFilterDesired = true
        try {
            ContextCompat.startForegroundService(this, Intent(this, DnsFilterVpnService::class.java))
            toast("Güvenli Web / DNS koruması başlatıldı.")
        } catch (_: Exception) {
            toast("DNS servisi başlatılamadı.")
        }
        refreshHandler.postDelayed({ renderCurrentScreen() }, 600L)
    }

    // =========================================================================
    // UPDATES & UTILITIES
    // =========================================================================
    private fun checkForUpdates(silentIfUpToDate: Boolean) {
        if (!silentIfUpToDate) toast("Güncelleme kontrol ediliyor...")
        thread(isDaemon = true) {
            val update = UpdateChecker.checkLatestRelease(BuildConfig.VERSION_NAME)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (update != null) {
                    AlertDialog.Builder(this)
                        .setTitle("🆕 Yeni Sürüm Mevcut: ${update.tagName}")
                        .setMessage("Mevcut: v${BuildConfig.VERSION_NAME}\nYeni: ${update.title}\n\n${update.notes.take(400)}")
                        .setPositiveButton("İndir") { _, _ ->
                            try {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.apkDownloadUrl)))
                            } catch (_: Exception) {}
                        }
                        .setNegativeButton("Sonra", null)
                        .show()
                } else if (!silentIfUpToDate) {
                    toast("Uygulama güncel (v${BuildConfig.VERSION_NAME}).")
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_VPN_CONSENT -> {
                if (resultCode == Activity.RESULT_OK) startDnsVpn()
                else toast("DNS koruması için VPN izni gereklidir.")
            }
            REQ_DEVICE_ADMIN -> renderCurrentScreen()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION_PERM || requestCode == REQ_BG_LOCATION_PERM) {
            ensureChildServiceRunning()
            renderCurrentScreen()
        }
    }

    private fun askPinThenExecute(message: String, onSuccess: () -> Unit) {
        val input = EditText(this).apply {
            hint = "4 Haneli Ebeveyn PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("🔒 Ebeveyn PIN Gerekli")
            .setMessage(message)
            .setView(input)
            .setPositiveButton("Onayla") { _, _ ->
                if (prefs.checkPin(input.text.toString().trim())) onSuccess()
                else toast("Hatalı Ebeveyn PIN şifresi!")
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun addHeader(titleStr: String, subStr: String) {
        rootLayout.addView(TextView(this).apply {
            text = titleStr
            setTextColor(UiKit.COLOR_TEXT_PRIMARY)
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
        })
        rootLayout.addView(TextView(this).apply {
            text = subStr
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 12.5f
            setPadding(0, UiKit.dp(this@MainActivity, 4), 0, UiKit.dp(this@MainActivity, 14))
        })
    }

    private fun openMaps(lat: Double, lon: Double, emptyMsg: String) {
        if (lat == 0.0 && lon == 0.0) {
            toast(emptyMsg)
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lon")))
        } catch (_: Exception) {
            toast("Harita uygulaması bulunamadı.")
        }
    }

    private fun openAppDetailsSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        })
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        toast("Panoya kopyalandı: $text")
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REQ_LOCATION_PERM = 2001
        private const val REQ_VPN_CONSENT = 2002
        private const val REQ_DEVICE_ADMIN = 2003
        private const val REQ_BG_LOCATION_PERM = 2004
    }
}

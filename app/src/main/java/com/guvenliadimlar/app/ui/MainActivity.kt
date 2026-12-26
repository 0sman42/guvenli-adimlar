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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.guvenliadimlar.app.data.PrefsManager
import com.guvenliadimlar.app.model.BedtimeSchedule
import com.guvenliadimlar.app.model.ChildStatus
import com.guvenliadimlar.app.model.ParentCommand
import com.guvenliadimlar.app.model.PolicyConfig
import com.guvenliadimlar.app.model.SafeZone
import com.guvenliadimlar.app.model.SosAlert
import com.guvenliadimlar.app.monitor.UsageStatsHelper
import com.guvenliadimlar.app.receiver.SafetyDeviceAdminReceiver
import com.guvenliadimlar.app.security.CryptoHelper
import com.guvenliadimlar.app.service.DnsFilterVpnService
import com.guvenliadimlar.app.service.SafetyForegroundService
import com.guvenliadimlar.app.sync.CloudSyncHelper
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var rootLayout: LinearLayout

    private val refreshHandler = Handler(Looper.getMainLooper())
    private var parentTabIndex: Int = 0
    private var latestChildStatus: ChildStatus? = null
    private var latestSosAlert: SosAlert = SosAlert()
    private var isParentFetching: Boolean = false

    private val parentAutoRefresh = object : Runnable {
        override fun run() {
            if (prefs.role == "parent" && prefs.familyCode.length >= 8) {
                fetchParentData(silent = true)
            }
            refreshHandler.postDelayed(this, 30_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PrefsManager(this)
        latestChildStatus = prefs.getLastChildStatus()
        latestSosAlert = prefs.getSosAlert()

        val scroll = ScrollView(this).apply {
            setBackgroundColor(UiKit.COLOR_CANVAS)
            isFillViewport = true
        }
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiKit.dp(this@MainActivity, 18)
            setPadding(pad, UiKit.dp(this@MainActivity, 24), pad, UiKit.dp(this@MainActivity, 28))
        }
        scroll.addView(rootLayout)
        setContentView(scroll)

        renderCurrentScreen()
    }

    override fun onResume() {
        super.onResume()
        if (prefs.role == "child" && prefs.familyCode.length >= 8) {
            ensureChildServiceRunning()
            renderCurrentScreen()
        } else if (prefs.role == "parent" && prefs.familyCode.length >= 8) {
            refreshHandler.removeCallbacks(parentAutoRefresh)
            refreshHandler.post(parentAutoRefresh)
        }
    }

    override fun onPause() {
        refreshHandler.removeCallbacks(parentAutoRefresh)
        super.onPause()
    }

    private fun ensureChildServiceRunning() {
        try {
            val svc = Intent(this, SafetyForegroundService::class.java)
            ContextCompat.startForegroundService(this, svc)
        } catch (_: Exception) {}
    }

    private fun renderCurrentScreen() {
        rootLayout.removeAllViews()
        val role = prefs.role
        val code = prefs.familyCode

        when {
            role.isEmpty() || code.length < 8 -> renderRoleSelectionScreen()
            role == "parent" -> renderParentDashboard(code)
            else -> {
                ensureChildServiceRunning()
                renderChildDashboard(code)
            }
        }
    }

    // =========================================================================
    // ROLE SELECTION & PAIRING
    // =========================================================================
    private fun renderRoleSelectionScreen() {
        addHeader("🛡️ Güvenli Adımlar", "Uçtan uca şifreli aile güvenliği • v2.0.0")

        val setupCard = UiKit.card(this)
        setupCard.addView(UiKit.sectionTitle(this, "1. Aile Güvenlik Kodu"))
        setupCard.addView(UiKit.spacer(this, 6))
        setupCard.addView(
            UiKit.bodyText(
                this,
                "Ebeveyn ve çocuk telefonlarını aynı 12 haneli kod ile eşleştirin. Tüm veriler bu kodla AES-256-GCM şifrelenir."
            )
        )
        setupCard.addView(UiKit.spacer(this, 10))

        val codeInput = UiKit.editText(
            this,
            "12 haneli kod (Örn: 849201736482)",
            InputType.TYPE_CLASS_NUMBER
        )
        setupCard.addView(codeInput)
        setupCard.addView(UiKit.spacer(this, 10))

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnGen = UiKit.button(this, "🔐 Kod Üret", UiKit.COLOR_BLUE) {
            codeInput.setText(CryptoHelper.generate12DigitCode())
        }
        val btnCopy = UiKit.button(this, "📋 Kopyala", UiKit.COLOR_SLATE) {
            val txt = codeInput.text.toString().trim()
            if (txt.isEmpty()) {
                toast("Önce bir kod girin veya üretin.")
            } else {
                copyToClipboard("Güvenli Adımlar Aile Kodu", txt)
            }
        }
        btnRow.addView(btnGen, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = UiKit.dp(this@MainActivity, 6)
        })
        btnRow.addView(btnCopy, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = UiKit.dp(this@MainActivity, 6)
        })
        setupCard.addView(btnRow)

        setupCard.addView(UiKit.spacer(this, 16))
        setupCard.addView(UiKit.sectionTitle(this, "2. Çocuk Adı & Ebeveyn PIN'i"))
        setupCard.addView(UiKit.spacer(this, 8))

        val childNameInput = UiKit.editText(this, "Çocuk adı (İsteğe bağlı, örn: Ela)")
        setupCard.addView(childNameInput)
        setupCard.addView(UiKit.spacer(this, 10))

        val pinInput = UiKit.editText(
            this,
            "4 haneli Ebeveyn PIN şifresi (Çocuk modu için zorunlu)",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        )
        setupCard.addView(pinInput)

        rootLayout.addView(setupCard)
        rootLayout.addView(UiKit.spacer(this, 16))

        val parentCard = UiKit.card(this, strokeColor = Color.parseColor("#065F46"))
        parentCard.addView(UiKit.sectionTitle(this, "👨‍👩‍👧 Ebeveyn Telefonu", Color.parseColor("#6EE7B7")))
        parentCard.addView(UiKit.spacer(this, 4))
        parentCard.addView(
            UiKit.bodyText(
                this,
                "Canlı konum, pil, uygulama süreleri, uyku saati kilidi, güvenli bölge ve web/DNS filtresi yönetimi."
            )
        )
        parentCard.addView(UiKit.spacer(this, 12))
        parentCard.addView(UiKit.button(this, "Bu Telefon: Ebeveyn Paneli", UiKit.COLOR_EMERALD) {
            val c = codeInput.text.toString().trim()
            if (c.length < 8) {
                toast("Güvenlik için en az 8-12 haneli bir Aile Kodu girin.")
            } else {
                prefs.saveRoleSetup("parent", c, childNameInput.text.toString().trim(), null)
                latestChildStatus = null
                latestSosAlert = SosAlert()
                parentTabIndex = 0
                renderCurrentScreen()
                refreshHandler.removeCallbacks(parentAutoRefresh)
                refreshHandler.post(parentAutoRefresh)
            }
        })
        rootLayout.addView(parentCard)
        rootLayout.addView(UiKit.spacer(this, 14))

        val childCard = UiKit.card(this, strokeColor = Color.parseColor("#92400E"))
        childCard.addView(UiKit.sectionTitle(this, "👧 Çocuk Telefonu", Color.parseColor("#FCD34D")))
        childCard.addView(UiKit.spacer(this, 4))
        childCard.addView(
            UiKit.bodyText(
                this,
                "Şifreli koruma servisi, tam ekran uygulama kilidi, DNS filtresi, SOS acil durum butonu ve PIN koruması."
            )
        )
        childCard.addView(UiKit.spacer(this, 12))
        childCard.addView(UiKit.button(this, "Bu Telefon: Çocuk Koruması", UiKit.COLOR_AMBER) {
            val c = codeInput.text.toString().trim()
            val p = pinInput.text.toString().trim()
            when {
                c.length < 8 -> toast("Lütfen Ebeveyn telefonundaki 12 haneli kodu girin.")
                p.length < 4 -> toast("Uygulamayı korumak için en az 4 haneli Ebeveyn PIN belirleyin.")
                else -> {
                    prefs.saveRoleSetup("child", c, childNameInput.text.toString().trim(), p)
                    renderCurrentScreen()
                }
            }
        })
        rootLayout.addView(childCard)
    }

    // =========================================================================
    // PARENT DASHBOARD
    // =========================================================================
    private fun renderParentDashboard(code: String) {
        val status = latestChildStatus
        val displayName = status?.childName ?: prefs.childName
        addHeader("👨‍👩‍👧 Ebeveyn Paneli", "İzlenen cihaz: $displayName • Şifreli kanal")

        // Persistent SOS alert banner when active
        val activeSos = when {
            latestSosAlert.active -> latestSosAlert
            status?.sos?.active == true -> status.sos
            else -> null
        }
        if (activeSos != null) {
            val sosCard = UiKit.card(
                this,
                fillColor = Color.parseColor("#450A0A"),
                strokeColor = UiKit.COLOR_RED
            )
            sosCard.addView(UiKit.sectionTitle(this, "🆘 ACİL DURUM (SOS) UYARISI!", Color.parseColor("#FCA5A5")))
            sosCard.addView(UiKit.spacer(this, 4))
            val timeLabel = if (activeSos.timestampMs > 0L) formatTime(activeSos.timestampMs) else "-"
            sosCard.addView(
                UiKit.bodyText(
                    this,
                    "${activeSos.message.ifBlank { "$displayName yardım sinyali gönderdi!" }}\nSaat: $timeLabel",
                    Color.WHITE
                )
            )
            sosCard.addView(UiKit.spacer(this, 10))
            val sosRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            sosRow.addView(
                UiKit.button(this, "📍 SOS Konumunu Aç", UiKit.COLOR_RED) {
                    openMaps(activeSos.lat, activeSos.lon, "Konum bilgisi henüz alınamadı.")
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiKit.dp(this@MainActivity, 6)
                }
            )
            sosRow.addView(
                UiKit.button(this, "✅ Gördüm / Kapat", UiKit.COLOR_EMERALD) {
                    latestSosAlert = SosAlert(active = false)
                    prefs.saveSosAlert(latestSosAlert)
                    sendParentCommand(code, ParentCommand.TYPE_CLEAR_SOS) {
                        toast("SOS uyarısı kapatıldı.")
                    }
                    renderCurrentScreen()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = UiKit.dp(this@MainActivity, 6)
                }
            )
            sosCard.addView(sosRow)
            rootLayout.addView(sosCard)
            rootLayout.addView(UiKit.spacer(this, 12))
        }

        // 3 Navigation Tabs
        val tabsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val labels = listOf("📊 Özet", "📱 Süreler", "🛡️ Kurallar")
        labels.forEachIndexed { idx, label ->
            val btn = UiKit.tabButton(this, label, parentTabIndex == idx) {
                parentTabIndex = idx
                renderCurrentScreen()
            }
            tabsRow.addView(
                btn,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < labels.lastIndex) marginEnd = UiKit.dp(this@MainActivity, 6)
                }
            )
        }
        rootLayout.addView(tabsRow)
        rootLayout.addView(UiKit.spacer(this, 14))

        when (parentTabIndex) {
            0 -> renderParentOverviewTab(code, status)
            1 -> renderParentAppsTab(code, status)
            else -> renderParentRulesTab(code, status)
        }
    }

    private fun renderParentOverviewTab(code: String, status: ChildStatus?) {
        val statusCard = UiKit.card(this)
        if (status == null) {
            statusCard.addView(UiKit.sectionTitle(this, "🔴 Henüz Çocuk Verisi Gelmedi", Color.parseColor("#FCA5A5")))
            statusCard.addView(UiKit.spacer(this, 6))
            statusCard.addView(
                UiKit.bodyText(
                    this,
                    "Çocuk telefonunda aynı 12 haneli kodu ($code) girip kurulum adımlarını tamamlayın. İlk veri gelince burada görünecek."
                )
            )
        } else {
            val diffSec = if (status.timestampMs > 0L) (System.currentTimeMillis() - status.timestampMs) / 1000L else 9999L
            val (badgeText, badgeBg, badgeFg) = when {
                diffSec <= 90L -> Triple("🟢 ÇEVRİMİÇİ", Color.parseColor("#065F46"), Color.parseColor("#6EE7B7"))
                diffSec <= 360L -> Triple("🟡 ARKA PLAN (${diffSec / 60} dk)", Color.parseColor("#78350F"), Color.parseColor("#FDE68A"))
                else -> Triple("🔴 ÇEVRİMDIŞI", Color.parseColor("#7F1D1D"), Color.parseColor("#FCA5A5"))
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            topRow.addView(
                UiKit.sectionTitle(this, status.childName).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            topRow.addView(UiKit.badge(this, badgeText, badgeBg, badgeFg))
            statusCard.addView(topRow)
            statusCard.addView(UiKit.spacer(this, 10))

            val batStr = if (status.batteryPct >= 0) {
                "${status.batteryPct}% ${if (status.isCharging) "⚡ Şarjda" else "🔋"}"
            } else {
                "Bilinmiyor"
            }
            val lockStr = if (status.settingsLocked) "🔒 Açık" else "🔓 Kapalı"
            val policy = prefs.getPolicyConfig()
            val remoteLockStr = when {
                policy.remoteLockIndefinite -> "🔐 Süresiz Kilitli"
                policy.isRemoteLocked(System.currentTimeMillis()) -> "🔐 Kilitli"
                else -> "Açık"
            }
            val locStr = if (status.lat != 0.0 || status.lon != 0.0) {
                val acc = if (status.accuracyMeters > 0f) " (±${status.accuracyMeters.toInt()}m)" else ""
                "%.5f, %.5f%s".format(status.lat, status.lon, acc)
            } else {
                "Konum bekleniyor"
            }
            val zoneStr = when {
                !policy.safeZone.enabled -> "Kapalı"
                status.safeZoneDistanceMeters < 0 -> "Konum bekleniyor"
                status.safeZoneBreached -> "🚨 BÖLGE DIŞINDA (${status.safeZoneDistanceMeters}m)"
                else -> "✅ Bölge İçinde (${status.safeZoneDistanceMeters}m)"
            }

            val details = buildString {
                appendLine("🕒 Son Sinyal: ${status.updatedAt}")
                appendLine("🔋 Pil Durumu: $batStr")
                appendLine("⏱️ Günlük Ekran Süresi: ${formatMinutes(status.totalScreenMinutes)}")
                if (status.currentAppName.isNotBlank()) {
                    appendLine("📲 Son Açık Uygulama: ${status.currentAppName}")
                }
                appendLine("📍 Konum: $locStr")
                appendLine("🛡️ Güvenli Bölge: $zoneStr")
                appendLine("🔒 Ayarlar Koruması: $lockStr")
                append("🔐 Uzaktan Kilit: $remoteLockStr")
            }
            statusCard.addView(UiKit.bodyText(this, details, UiKit.COLOR_TEXT_PRIMARY, 13.5f))
        }
        rootLayout.addView(statusCard)
        rootLayout.addView(UiKit.spacer(this, 12))

        // Quick Remote Actions
        val actionsCard = UiKit.card(this)
        actionsCard.addView(UiKit.sectionTitle(this, "Hızlı Uzaktan Komutlar"))
        actionsCard.addView(UiKit.spacer(this, 10))

        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r1.addView(
            UiKit.button(this, "📍 Konumu Haritada Aç", UiKit.COLOR_BLUE) {
                openMaps(status?.lat ?: 0.0, status?.lon ?: 0.0, "Henüz çocuk telefonundan konum gelmedi.")
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(this@MainActivity, 6)
            }
        )
        r1.addView(
            UiKit.button(this, "🔄 Uyandır & Yenile", UiKit.COLOR_EMERALD) {
                toast("Anlık sinyal istendi...")
                sendParentCommand(code, ParentCommand.TYPE_WAKEUP_AND_SYNC)
                fetchParentData(silent = false)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(this@MainActivity, 6)
            }
        )
        actionsCard.addView(r1)
        actionsCard.addView(UiKit.spacer(this, 10))

        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r2.addView(
            UiKit.button(this, "🔒 Ekranı Kilitle / Aç", UiKit.COLOR_RED) {
                showRemoteLockDialog(code)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(this@MainActivity, 6)
            }
        )
        r2.addView(
            UiKit.button(this, "🔊 Telefonu Çaldır", UiKit.COLOR_VIOLET) {
                sendParentCommand(code, ParentCommand.TYPE_PLAY_SOUND) {
                    toast("Çaldırma sinyali gönderildi (10 sn alarm).")
                }
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(this@MainActivity, 6)
            }
        )
        actionsCard.addView(r2)
        rootLayout.addView(actionsCard)
        rootLayout.addView(UiKit.spacer(this, 12))

        // Permission Health Report
        val healthCard = UiKit.card(this)
        val perms = status?.permissions
        val countText = if (perms != null) "(${perms.grantedCount()}/7)" else ""
        healthCard.addView(UiKit.sectionTitle(this, "Çocuk Cihazı İzin Sağlığı $countText"))
        healthCard.addView(UiKit.spacer(this, 8))
        if (perms == null) {
            healthCard.addView(UiKit.bodyText(this, "Veri alındığında izin durumu burada listelenir."))
        } else {
            val items = listOf(
                "Konum İzni (Hassas)" to perms.locationFine,
                "Arka Plan Konumu (Her Zaman)" to perms.locationBackground,
                "Uygulama Kullanım Erişimi" to perms.usageStats,
                "Ekran Üstü Kilit (Üstte Göster)" to perms.overlay,
                "Pil Kısıtlaması Kaldırıldı" to perms.batteryUnrestricted,
                "Cihaz Yöneticisi (Silme Koruması)" to perms.deviceAdmin,
                "Güvenli Web / DNS VPN Filtresi" to perms.dnsVpnActive
            )
            for ((label, ok) in items) {
                val line = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, UiKit.dp(this@MainActivity, 4), 0, UiKit.dp(this@MainActivity, 4))
                }
                line.addView(
                    UiKit.bodyText(this, label, UiKit.COLOR_TEXT_PRIMARY, 13f).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                )
                line.addView(
                    UiKit.badge(
                        this,
                        if (ok) "Aktif" else "Eksik",
                        if (ok) Color.parseColor("#065F46") else Color.parseColor("#78350F"),
                        if (ok) Color.parseColor("#6EE7B7") else Color.parseColor("#FDE68A")
                    )
                )
                healthCard.addView(line)
            }
        }
        rootLayout.addView(healthCard)
    }

    private fun renderParentAppsTab(code: String, status: ChildStatus?) {
        val policy = prefs.getPolicyConfig()

        val headerCard = UiKit.card(this)
        headerCard.addView(UiKit.sectionTitle(this, "Günlük Uygulama Kullanım & Süre Sınırları"))
        headerCard.addView(UiKit.spacer(this, 4))
        val total = status?.totalScreenMinutes ?: 0L
        headerCard.addView(
            UiKit.bodyText(
                this,
                "Bugünkü toplam ekran süresi: ${formatMinutes(total)} • Aktif sınır sayısı: ${policy.appLimitsMinutes.size}"
            )
        )
        rootLayout.addView(headerCard)
        rootLayout.addView(UiKit.spacer(this, 12))

        val apps = status?.apps ?: emptyList()
        if (apps.isEmpty()) {
            val emptyCard = UiKit.card(this)
            emptyCard.addView(UiKit.bodyText(this, "Henüz uygulama kullanım raporu alınmadı. 'Özet' sekmesinden yenileyin."))
            rootLayout.addView(emptyCard)
            return
        }

        for (item in apps) {
            val limit = policy.appLimitsMinutes[item.packageName]
            val row = UiKit.usageProgressRow(
                this,
                item.appName,
                item.displayMinutes,
                limit
            ) {
                showSetLimitDialog(code, item.packageName, item.appName, limit)
            }
            rootLayout.addView(row)
            rootLayout.addView(UiKit.spacer(this, 10))
        }
    }

    private fun renderParentRulesTab(code: String, status: ChildStatus?) {
        val policy = prefs.getPolicyConfig()

        // 1. Bedtime / Study Lock
        val bedCard = UiKit.card(this)
        bedCard.addView(UiKit.sectionTitle(this, "🌙 Uyku / Ders Saati Kilidi"))
        bedCard.addView(UiKit.spacer(this, 4))
        bedCard.addView(
            UiKit.bodyText(
                this,
                "Durum: ${if (policy.bedtime.enabled) "✅ Aktif (${policy.bedtime.formatRange()})" else "Kapalı"}\nBu saatler arasında acil aramalar dışındaki uygulamalar kilitlenir."
            )
        )
        bedCard.addView(UiKit.spacer(this, 10))

        val bedRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bedRow1.addView(
            UiKit.button(
                this,
                "Başlangıç: %02d:%02d".format(policy.bedtime.startHour, policy.bedtime.startMinute),
                UiKit.COLOR_SURFACE_ALT,
                UiKit.COLOR_BORDER
            ) {
                TimePickerDialog(
                    this,
                    { _, h, m ->
                        val updated = policy.copy(
                            bedtime = policy.bedtime.copy(startHour = h, startMinute = m)
                        )
                        updateAndPushPolicy(code, updated, "Uyku başlangıç saati güncellendi.")
                    },
                    policy.bedtime.startHour,
                    policy.bedtime.startMinute,
                    true
                ).show()
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(this@MainActivity, 6)
            }
        )
        bedRow1.addView(
            UiKit.button(
                this,
                "Bitiş: %02d:%02d".format(policy.bedtime.endHour, policy.bedtime.endMinute),
                UiKit.COLOR_SURFACE_ALT,
                UiKit.COLOR_BORDER
            ) {
                TimePickerDialog(
                    this,
                    { _, h, m ->
                        val updated = policy.copy(
                            bedtime = policy.bedtime.copy(endHour = h, endMinute = m)
                        )
                        updateAndPushPolicy(code, updated, "Uyku bitiş saati güncellendi.")
                    },
                    policy.bedtime.endHour,
                    policy.bedtime.endMinute,
                    true
                ).show()
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(this@MainActivity, 6)
            }
        )
        bedCard.addView(bedRow1)
        bedCard.addView(UiKit.spacer(this, 10))
        bedCard.addView(
            UiKit.button(
                this,
                if (policy.bedtime.enabled) "Uyku Kilidini Kapat" else "Uyku Kilidini Aç",
                if (policy.bedtime.enabled) UiKit.COLOR_SLATE else UiKit.COLOR_VIOLET
            ) {
                val updated = policy.copy(
                    bedtime = policy.bedtime.copy(enabled = !policy.bedtime.enabled)
                )
                updateAndPushPolicy(
                    code,
                    updated,
                    if (updated.bedtime.enabled) "Uyku kilidi açıldı." else "Uyku kilidi kapatıldı."
                )
            }
        )
        rootLayout.addView(bedCard)
        rootLayout.addView(UiKit.spacer(this, 12))

        // 2. Safe Zone (Geofence)
        val zone = policy.safeZone
        val zoneCard = UiKit.card(this)
        zoneCard.addView(UiKit.sectionTitle(this, "🛡️ Güvenli Bölge (Geofence)"))
        zoneCard.addView(UiKit.spacer(this, 4))
        val zoneDesc = if (zone.enabled && (zone.lat != 0.0 || zone.lon != 0.0)) {
            "Aktif: ${zone.name} (${zone.radiusMeters} m yarıçap)\nMerkez: %.5f, %.5f".format(zone.lat, zone.lon)
        } else {
            "Kapalı veya henüz merkez konum belirlenmedi."
        }
        zoneCard.addView(UiKit.bodyText(this, zoneDesc))
        zoneCard.addView(UiKit.spacer(this, 10))
        zoneCard.addView(
            UiKit.button(this, "📍 Çocuğun Şu Anki Konumunu Güvenli Bölge Yap", UiKit.COLOR_BLUE) {
                if (status == null || (status.lat == 0.0 && status.lon == 0.0)) {
                    toast("Henüz çocuk cihazından geçerli konum gelmedi.")
                } else {
                    showSafeZoneConfigDialog(code, policy, status.lat, status.lon)
                }
            }
        )
        if (zone.enabled) {
            zoneCard.addView(UiKit.spacer(this, 8))
            zoneCard.addView(
                UiKit.button(this, "Güvenli Bölgeyi Kapat", UiKit.COLOR_SLATE) {
                    val updated = policy.copy(safeZone = zone.copy(enabled = false))
                    updateAndPushPolicy(code, updated, "Güvenli bölge kapatıldı.")
                }
            )
        }
        rootLayout.addView(zoneCard)
        rootLayout.addView(UiKit.spacer(this, 12))

        // 3. Web & DNS Filtering
        val dnsCard = UiKit.card(this)
        dnsCard.addView(UiKit.sectionTitle(this, "🌐 Web & DNS Koruması"))
        dnsCard.addView(UiKit.spacer(this, 4))
        dnsCard.addView(
            UiKit.bodyText(
                this,
                "Aile DNS (1.1.1.3): ${if (policy.safeSearchDns) "✅ Açık (Yetişkin & zararlı siteler engelli)" else "Kapalı (8.8.8.8)"}\nNot: Filtrenin çalışması için çocuk telefonunda DNS VPN izni açık olmalıdır."
            )
        )
        dnsCard.addView(UiKit.spacer(this, 10))
        dnsCard.addView(
            UiKit.button(
                this,
                if (policy.safeSearchDns) "Aile DNS Korumasını Kapat" else "Aile DNS Korumasını Aç (1.1.1.3)",
                if (policy.safeSearchDns) UiKit.COLOR_SLATE else UiKit.COLOR_EMERALD
            ) {
                updateAndPushPolicy(
                    code,
                    policy.copy(safeSearchDns = !policy.safeSearchDns),
                    "DNS ayarı güncellendi."
                )
            }
        )
        dnsCard.addView(UiKit.spacer(this, 10))
        dnsCard.addView(
            UiKit.button(this, "➕ Özel Alan Adı Engelle (Örn: tiktok.com)", UiKit.COLOR_AMBER) {
                showAddBlockedDomainDialog(code, policy)
            }
        )
        if (policy.blockedDomains.isNotEmpty()) {
            dnsCard.addView(UiKit.spacer(this, 10))
            dnsCard.addView(UiKit.bodyText(this, "Engelli Alan Adları (kaldırmak için dokunun):", UiKit.COLOR_TEXT_PRIMARY, 12.5f))
            dnsCard.addView(UiKit.spacer(this, 6))
            for (d in policy.blockedDomains) {
                dnsCard.addView(
                    UiKit.button(this, "🚫 $d  (Kaldır)", UiKit.COLOR_SURFACE_ALT, UiKit.COLOR_BORDER) {
                        val updated = policy.copy(blockedDomains = policy.blockedDomains.filterNot { it == d })
                        updateAndPushPolicy(code, updated, "$d engeli kaldırıldı.")
                    }
                )
                dnsCard.addView(UiKit.spacer(this, 6))
            }
        }
        if (status != null && status.recentDomains.isNotEmpty()) {
            dnsCard.addView(UiKit.spacer(this, 10))
            dnsCard.addView(UiKit.bodyText(this, "Çocuğun Son Ziyaret Ettiği Alan Adları:", UiKit.COLOR_TEXT_PRIMARY, 12.5f))
            dnsCard.addView(UiKit.spacer(this, 4))
            dnsCard.addView(UiKit.bodyText(this, status.recentDomains.joinToString("\n") { "• $it" }, sizeSp = 12f))
        }
        rootLayout.addView(dnsCard)
        rootLayout.addView(UiKit.spacer(this, 12))

        // 4. Family Code & Reset
        val acctCard = UiKit.card(this)
        acctCard.addView(UiKit.sectionTitle(this, "⚙️ Aile Kodu & Cihaz Ayarları"))
        acctCard.addView(UiKit.spacer(this, 4))
        acctCard.addView(UiKit.bodyText(this, "Eşleştirme Kodu: $code"))
        acctCard.addView(UiKit.spacer(this, 10))
        val acctRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        acctRow.addView(
            UiKit.button(this, "📋 Kodu Kopyala", UiKit.COLOR_BLUE) {
                copyToClipboard("Güvenli Adımlar Aile Kodu", code)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(this@MainActivity, 6)
            }
        )
        acctRow.addView(
            UiKit.button(this, "Rolü Sıfırla", UiKit.COLOR_SLATE) {
                AlertDialog.Builder(this)
                    .setTitle("Rolü Sıfırla")
                    .setMessage("Bu cihazdaki ebeveyn oturumunu kapatıp başlangıç ekranına dönmek istiyor musunuz?")
                    .setPositiveButton("Sıfırla") { _, _ ->
                        prefs.clearAllSync()
                        latestChildStatus = null
                        latestSosAlert = SosAlert()
                        renderCurrentScreen()
                    }
                    .setNegativeButton("İptal", null)
                    .show()
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(this@MainActivity, 6)
            }
        )
        acctCard.addView(acctRow)
        rootLayout.addView(acctCard)
    }

    private fun fetchParentData(silent: Boolean) {
        if (isParentFetching) return
        val code = prefs.familyCode
        if (code.length < 8) return
        isParentFetching = true
        if (!silent) toast("Buluttan güncel veriler alınıyor...")

        thread(isDaemon = true) {
            try {
                val statusObj = CloudSyncHelper.pullLatestEncrypted(code, CloudSyncHelper.CHANNEL_STATUS, since = "12h")
                val parsedStatus = ChildStatus.fromJson(statusObj)
                if (parsedStatus != null) {
                    latestChildStatus = parsedStatus
                    prefs.saveLastChildStatus(parsedStatus)
                }

                // Sync SOS channel as well so parent catches SOS even between status heartbeats
                val sosObj = CloudSyncHelper.pullLatestEncrypted(code, CloudSyncHelper.CHANNEL_SOS, since = "12h")
                if (sosObj != null) {
                    val remoteSos = SosAlert.fromJson(sosObj)
                    val localSos = prefs.getSosAlert()
                    if (remoteSos.timestampMs > localSos.timestampMs) {
                        latestSosAlert = remoteSos
                        prefs.saveSosAlert(remoteSos)
                    } else if (parsedStatus != null && !parsedStatus.sos.active && localSos.active &&
                        parsedStatus.timestampMs > localSos.timestampMs + 5_000L
                    ) {
                        latestSosAlert = SosAlert(active = false)
                        prefs.saveSosAlert(latestSosAlert)
                    }
                }

                // Keep cloud policy alive against ntfy 12h retention expiry
                val localPolicy = prefs.getPolicyConfig()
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
        val nextVersion = maxOf(System.currentTimeMillis(), prefs.getPolicyConfig().version + 1L)
        val policy = basePolicy.copy(version = nextVersion)
        prefs.savePolicyConfig(policy)
        thread(isDaemon = true) {
            val ok = CloudSyncHelper.pushEncrypted(code, CloudSyncHelper.CHANNEL_POLICY, policy.toJson().toString())
            if (ok) {
                CloudSyncHelper.sendCommand(
                    code,
                    ParentCommand(UUID.randomUUID().toString(), ParentCommand.TYPE_REFRESH_POLICY)
                )
            }
            runOnUiThread {
                if (ok) toast(toastMsg) else toast("Buluta gönderilemedi. İnterneti kontrol edin.")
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
                if (ok) onDone?.invoke() else toast("Komut gönderilemedi. İnterneti kontrol edin.")
            }
        }
    }

    private fun showSetLimitDialog(code: String, pkg: String, appName: String, currentLimit: Long?) {
        val input = EditText(this).apply {
            hint = "Günlük dakika (0 = sınırı kaldır)"
            inputType = InputType.TYPE_CLASS_NUMBER
            if (currentLimit != null && currentLimit > 0L) setText(currentLimit.toString())
        }
        AlertDialog.Builder(this)
            .setTitle("$appName — Günlük Süre Sınırı")
            .setMessage("Süre dolduğunda uygulama açılmadan doğrudan tam ekran Ebeveyn PIN kilidi devreye girer.")
            .setView(input)
            .setPositiveButton("Kaydet") { _, _ ->
                val mins = input.text.toString().toLongOrNull() ?: 0L
                val policy = prefs.getPolicyConfig()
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
                val policy = prefs.getPolicyConfig()
                val now = System.currentTimeMillis()
                when (which) {
                    0, 1, 2 -> {
                        val mins = when (which) {
                            0 -> 15L
                            1 -> 30L
                            else -> 60L
                        }
                        val updated = policy.copy(
                            remoteLockIndefinite = false,
                            remoteLockUntilMs = now + mins * 60_000L
                        )
                        updateAndPushPolicy(code, updated, "Cihaz $mins dk kilitlendi.")
                        val payload = JSONObject().put("indefinite", false).put("minutes", mins).toString()
                        sendParentCommand(code, ParentCommand.TYPE_LOCK_NOW, payload)
                    }
                    3 -> {
                        val updated = policy.copy(remoteLockIndefinite = true, remoteLockUntilMs = 0L)
                        updateAndPushPolicy(code, updated, "Cihaz süresiz kilitlendi.")
                        val payload = JSONObject().put("indefinite", true).toString()
                        sendParentCommand(code, ParentCommand.TYPE_LOCK_NOW, payload)
                    }
                    4 -> {
                        val updated = policy.copy(remoteLockIndefinite = false, remoteLockUntilMs = 0L)
                        updateAndPushPolicy(code, updated, "Uzaktan kilit kaldırıldı.")
                        sendParentCommand(code, ParentCommand.TYPE_UNLOCK_NOW)
                    }
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showSafeZoneConfigDialog(code: String, policy: PolicyConfig, lat: Double, lon: Double) {
        val radii = arrayOf("150 metre", "300 metre", "500 metre", "1000 metre")
        val radiiVals = intArrayOf(150, 300, 500, 1000)
        AlertDialog.Builder(this)
            .setTitle("Güvenli Bölge Yarıçapı")
            .setItems(radii) { _, idx ->
                val updated = policy.copy(
                    safeZone = SafeZone(
                        enabled = true,
                        name = policy.safeZone.name.ifBlank { "Ev" },
                        lat = lat,
                        lon = lon,
                        radiusMeters = radiiVals[idx]
                    )
                )
                updateAndPushPolicy(code, updated, "Güvenli bölge (${radii[idx]}) kaydedildi.")
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showAddBlockedDomainDialog(code: String, policy: PolicyConfig) {
        val input = EditText(this).apply {
            hint = "Örn: tiktok.com veya instagram.com"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        AlertDialog.Builder(this)
            .setTitle("Alan Adı Engelle")
            .setMessage("Alt alan adları (ör. m.tiktok.com) da otomatik olarak engellenir.")
            .setView(input)
            .setPositiveButton("Engelle") { _, _ ->
                val cleaned = input.text.toString().trim()
                    .removePrefix("https://")
                    .removePrefix("http://")
                    .substringBefore("/")
                    .lowercase()
                if (cleaned.length < 3 || !cleaned.contains(".")) {
                    toast("Geçerli bir alan adı girin (ör. tiktok.com).")
                } else {
                    val list = (policy.blockedDomains + cleaned).distinct()
                    updateAndPushPolicy(code, policy.copy(blockedDomains = list), "$cleaned engellendi.")
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    // =========================================================================
    // CHILD DASHBOARD
    // =========================================================================
    private fun renderChildDashboard(code: String) {
        val health = UsageStatsHelper.getPermissionHealth(this, DnsFilterVpnService.isRunning)
        val policy = prefs.getPolicyConfig()

        addHeader("👧 Çocuk Koruması Aktif", "${prefs.childName} • Şifreli kanal (${code.take(4)}••••••••)")

        // Summary card
        val summaryCard = UiKit.card(this, strokeColor = Color.parseColor("#065F46"))
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(
            UiKit.sectionTitle(this, "Koruma Durumu").apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        top.addView(
            UiKit.badge(
                this,
                "${health.grantedCount()}/7 İzin Aktif",
                if (health.grantedCount() >= 6) Color.parseColor("#065F46") else Color.parseColor("#78350F"),
                if (health.grantedCount() >= 6) Color.parseColor("#6EE7B7") else Color.parseColor("#FDE68A")
            )
        )
        summaryCard.addView(top)
        summaryCard.addView(UiKit.spacer(this, 6))
        val infoLines = buildString {
            appendLine("• Aktif uygulama süresi sınırı: ${policy.appLimitsMinutes.size}")
            appendLine("• Uyku / ders saati kilidi: ${if (policy.bedtime.enabled) policy.bedtime.formatRange() else "Kapalı"}")
            append("• Güvenli Bölge: ${if (policy.safeZone.enabled) "${policy.safeZone.name} (${policy.safeZone.radiusMeters}m)" else "Kapalı"}")
        }
        summaryCard.addView(UiKit.bodyText(this, infoLines, UiKit.COLOR_TEXT_PRIMARY, 13f))
        rootLayout.addView(summaryCard)
        rootLayout.addView(UiKit.spacer(this, 12))

        // Prominent SOS Button
        rootLayout.addView(
            UiKit.button(this, "🆘 ACİL DURUM (SOS) — EBEVEYNE KONUM GÖNDER", UiKit.COLOR_RED) {
                AlertDialog.Builder(this)
                    .setTitle("🆘 Acil Durum Sinyali")
                    .setMessage("Ebeveyninizin telefonuna anlık konumunuzla acil durum (SOS) uyarısı gönderilsin mi?")
                    .setPositiveButton("Evet, Gönder") { _, _ ->
                        val intent = Intent(this, SafetyForegroundService::class.java).apply {
                            action = SafetyForegroundService.ACTION_TRIGGER_SOS
                        }
                        ContextCompat.startForegroundService(this, intent)
                        toast("SOS sinyali ve konumunuz ebeveyne gönderildi!")
                    }
                    .setNegativeButton("İptal", null)
                    .show()
            }
        )
        rootLayout.addView(UiKit.spacer(this, 16))

        rootLayout.addView(UiKit.sectionTitle(this, "Kurulum & İzin Kontrol Listesi"))
        rootLayout.addView(UiKit.spacer(this, 10))

        // 1. Fine Location & Notifications
        rootLayout.addView(
            UiKit.permissionRow(
                this,
                "1. Konum & Bildirim İzni",
                "Konum paylaşımı ve koruma bildirimi için gereklidir.",
                health.locationFine,
                if (health.locationFine) "Tekrar Kontrol Et" else "İzin Ver"
            ) {
                val perms = mutableListOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    perms.add(Manifest.permission.POST_NOTIFICATIONS)
                }
                ActivityCompat.requestPermissions(this, perms.toTypedArray(), REQ_LOCATION_PERM)
            }
        )
        rootLayout.addView(UiKit.spacer(this, 8))

        // 2. Background Location (Android 10+)
        rootLayout.addView(
            UiKit.permissionRow(
                this,
                "2. Arka Plan Konum İzni",
                "Uygulama kapalıyken de konum güncellemek için 'Her zaman izin ver' seçin.",
                health.locationBackground,
                if (health.locationBackground) "Ayarları Aç" else "Her Zaman İzin Ver"
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && health.locationFine) {
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                        REQ_BG_LOCATION_PERM
                    )
                } else {
                    openAppDetailsSettings()
                }
            }
        )
        rootLayout.addView(UiKit.spacer(this, 8))

        // 3. Usage Access
        rootLayout.addView(
            UiKit.permissionRow(
                this,
                "3. Uygulama Kullanım Erişimi",
                "Günlük süreleri ölçmek ve sınırı dolan uygulamayı kilitlemek için.",
                health.usageStats,
                if (health.usageStats) "Ayarları Aç" else "İzni Etkinleştir"
            ) {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        )
        rootLayout.addView(UiKit.spacer(this, 8))

        // 4. Overlay Permission
        rootLayout.addView(
            UiKit.permissionRow(
                this,
                "4. Ekran Üstü Kilit İzni",
                "Süre dolduğunda tam ekran PIN kilidini gösterebilmek için.",
                health.overlay,
                if (health.overlay) "Ayarları Aç" else "Üstte Göster İzni Ver"
            ) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        )
        rootLayout.addView(UiKit.spacer(this, 8))

        // 5. Battery Optimization Exemption
        rootLayout.addView(
            UiKit.permissionRow(
                this,
                "5. Pil Kısıtlamasını Kaldır",
                "Sistemin koruma servisini uyutmasını engeller.",
                health.batteryUnrestricted,
                if (health.batteryUnrestricted) "Hazır" else "Kısıtlamayı Kaldır"
            ) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    try {
                        startActivity(intent)
                    } catch (_: Exception) {
                        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                } else {
                    toast("Pil kısıtlaması zaten kapalı.")
                }
            }
        )
        rootLayout.addView(UiKit.spacer(this, 8))

        // 6. Device Admin (Uninstall protection)
        rootLayout.addView(
            UiKit.permissionRow(
                this,
                "6. Cihaz Yöneticisi (Silme Koruması)",
                "Uygulamanın tek dokunuşla kaldırılmasını zorlaştırır.",
                health.deviceAdmin,
                if (health.deviceAdmin) "Aktif" else "Aktifleştir"
            ) {
                val comp = ComponentName(this, SafetyDeviceAdminReceiver::class.java)
                val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                if (!dpm.isAdminActive(comp)) {
                    val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, comp)
                        putExtra(
                            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "Güvenli Adımlar uygulamasının çocuk tarafından izinsiz silinmesini önler."
                        )
                    }
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, REQ_DEVICE_ADMIN)
                } else {
                    toast("Cihaz Yöneticisi zaten aktif.")
                }
            }
        )
        rootLayout.addView(UiKit.spacer(this, 8))

        // 7. Safe Web / DNS Filter VPN
        rootLayout.addView(
            UiKit.permissionRow(
                this,
                "7. Güvenli Web / DNS Koruması",
                "Zararlı ve ebeveynin engellediği alan adlarını yerel VPN ile filtreler.",
                health.dnsVpnActive,
                if (health.dnsVpnActive) "Filtreyi Durdur (PIN)" else "DNS Filtresini Başlat"
            ) {
                if (DnsFilterVpnService.isRunning) {
                    askPinThenExecute("Web & DNS filtresini kapatmak için Ebeveyn PIN girin:") {
                        prefs.dnsFilterDesired = false
                        val stop = Intent(this, DnsFilterVpnService::class.java).apply {
                            action = DnsFilterVpnService.ACTION_STOP
                        }
                        startService(stop)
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
            }
        )
        rootLayout.addView(UiKit.spacer(this, 8))

        // 8. Anti-tamper Settings Lock
        val settingsLocked = prefs.lockSettings
        rootLayout.addView(
            UiKit.permissionRow(
                this,
                "8. Ayarlar & Kapatma Koruması",
                "Ayarlar veya Paket Yükleyici açıldığında Ebeveyn PIN şifresi sorulur.",
                settingsLocked,
                if (settingsLocked) "Korumayı Kapat (PIN)" else "Korumayı Aç"
            ) {
                if (!settingsLocked) {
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
            }
        )

        rootLayout.addView(UiKit.spacer(this, 16))
        rootLayout.addView(
            UiKit.button(this, "🚀 Şimdi Ebeveynle Senkronize Et", UiKit.COLOR_VIOLET) {
                val intent = Intent(this, SafetyForegroundService::class.java).apply {
                    action = SafetyForegroundService.ACTION_SYNC_NOW
                }
                ContextCompat.startForegroundService(this, intent)
                toast("Veriler ve konum güncelleniyor...")
            }
        )
        rootLayout.addView(UiKit.spacer(this, 12))
        rootLayout.addView(
            UiKit.button(this, "🔐 Cihaz Rolünü Sıfırla (PIN İster)", UiKit.COLOR_SLATE) {
                askPinThenExecute("Çocuk korumasını kaldırmak için Ebeveyn PIN şifresini girin:") {
                    val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                    val comp = ComponentName(this, SafetyDeviceAdminReceiver::class.java)
                    if (dpm.isAdminActive(comp)) {
                        try {
                            dpm.removeActiveAdmin(comp)
                        } catch (_: Exception) {}
                    }
                    // Synchronous commit BEFORE stopping services prevents auto-restart race!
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
        val intent = Intent(this, DnsFilterVpnService::class.java)
        try {
            ContextCompat.startForegroundService(this, intent)
            toast("Güvenli Web / DNS koruması başlatıldı.")
        } catch (_: Exception) {
            toast("DNS servisi başlatılamadı.")
        }
        refreshHandler.postDelayed({ renderCurrentScreen() }, 600L)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_VPN_CONSENT -> {
                if (resultCode == Activity.RESULT_OK) {
                    startDnsVpn()
                } else {
                    toast("DNS koruması için VPN izni gereklidir.")
                }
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
                if (prefs.checkPin(input.text.toString().trim())) {
                    onSuccess()
                } else {
                    toast("Hatalı Ebeveyn PIN şifresi!")
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun addHeader(titleStr: String, subStr: String) {
        val title = TextView(this).apply {
            text = titleStr
            setTextColor(UiKit.COLOR_TEXT_PRIMARY)
            textSize = 23f
            setTypeface(null, Typeface.BOLD)
        }
        val sub = TextView(this).apply {
            text = subStr
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 13f
            setPadding(0, UiKit.dp(this@MainActivity, 4), 0, UiKit.dp(this@MainActivity, 16))
        }
        rootLayout.addView(title)
        rootLayout.addView(sub)
    }

    private fun openMaps(lat: Double, lon: Double, emptyMsg: String) {
        if (lat == 0.0 && lon == 0.0) {
            toast(emptyMsg)
            return
        }
        val uri = Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lon")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Exception) {
            toast("Harita uygulaması bulunamadı.")
        }
    }

    private fun openAppDetailsSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }
        startActivity(intent)
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        toast("Panoya kopyalandı: $text")
    }

    private fun formatMinutes(mins: Long): String {
        val h = mins / 60L
        val m = mins % 60L
        return if (h > 0L) "$h sa $m dk" else "$m dk"
    }

    private fun formatTime(tsMs: Long): String {
        return SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(Date(tsMs))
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

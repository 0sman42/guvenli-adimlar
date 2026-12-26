package com.guvenliadimlar.app.ui

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.guvenliadimlar.app.data.PrefsManager
import com.guvenliadimlar.app.model.ChildProfile
import com.guvenliadimlar.app.model.ChildStatus
import com.guvenliadimlar.app.model.ExtensionRequest
import com.guvenliadimlar.app.model.FeatureToggles
import com.guvenliadimlar.app.model.PolicyConfig
import com.guvenliadimlar.app.model.SafeZone
import com.guvenliadimlar.app.model.ScheduleRule
import com.guvenliadimlar.app.model.SosAlert
import com.guvenliadimlar.app.service.WebFilterCatalog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ParentDashboardCallbacks(
    val onSelectTab: (Int) -> Unit,
    val onSelectChild: (ChildProfile) -> Unit,
    val onAddChildDialog: () -> Unit,
    val onRemoveChildDialog: (ChildProfile) -> Unit,
    val onOpenMaps: (Double, Double, String) -> Unit,
    val onClearSos: () -> Unit,
    val onApproveExtension: (ExtensionRequest) -> Unit,
    val onDenyExtension: () -> Unit,
    val onApproveNewApp: (String, String) -> Unit,
    val onWakeAndRefresh: () -> Unit,
    val onShowRemoteLockDialog: () -> Unit,
    val onPlaySound: () -> Unit,
    val onSendFamilyMessageDialog: () -> Unit,
    val onGrantBonusQuota: (Int) -> Unit,
    val onEditDailyQuotaDialog: () -> Unit,
    val onSetAppLimitDialog: (String, String, Long?) -> Unit,
    val onUpdatePolicy: (PolicyConfig, String) -> Unit,
    val onAddScheduleDialog: () -> Unit,
    val onAddSafeZoneDialog: (Double, Double) -> Unit,
    val onAddBlockedDomainDialog: () -> Unit,
    val onShowQrDialog: (String, String) -> Unit,
    val onCopyCode: (String) -> Unit,
    val onCheckUpdates: () -> Unit,
    val onToggleParentBgAlerts: (Boolean) -> Unit,
    val onLocalPrefsChanged: () -> Unit,
    val onResetParentRole: () -> Unit
)

object ParentDashboardRenderer {

    fun render(
        context: Context,
        root: LinearLayout,
        prefs: PrefsManager,
        activeProfile: ChildProfile,
        profiles: List<ChildProfile>,
        activeTab: Int,
        status: ChildStatus?,
        localSos: SosAlert,
        localExt: ExtensionRequest,
        cb: ParentDashboardCallbacks
    ) {
        val code = activeProfile.familyCode
        val policy = prefs.getPolicyConfig(code)
        val f = policy.features

        // 1. Multi-Child Switcher Bar
        val childScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val childRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (p in profiles) {
            childRow.addView(
                UiKit.chipButton(context, "👧 ${p.name}", p.id == activeProfile.id) {
                    cb.onSelectChild(p)
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = UiKit.dp(context, 8) }
            )
        }
        childRow.addView(
            UiKit.chipButton(context, "➕ Çocuk Ekle", false, cb.onAddChildDialog)
        )
        childScroll.addView(childRow)
        root.addView(childScroll)
        root.addView(UiKit.spacer(context, 12))

        // 2. Actionable Alert Banners
        val activeSos = when {
            localSos.active -> localSos
            status?.sos?.active == true -> status.sos
            else -> null
        }
        if (activeSos != null) {
            val sosCard = UiKit.card(context, Color.parseColor("#450A0A"), UiKit.COLOR_RED)
            sosCard.addView(UiKit.sectionTitle(context, "🆘 ACİL DURUM (SOS)!", Color.parseColor("#FCA5A5")))
            sosCard.addView(UiKit.spacer(context, 4))
            val t = if (activeSos.timestampMs > 0L) formatDateTime(activeSos.timestampMs) else "-"
            sosCard.addView(UiKit.bodyText(context, "${activeSos.message}\nSaat: $t", Color.WHITE))
            sosCard.addView(UiKit.spacer(context, 8))
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(
                UiKit.button(context, "📍 Konumu Aç", UiKit.COLOR_RED) {
                    cb.onOpenMaps(activeSos.lat, activeSos.lon, "Konum alınamadı.")
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiKit.dp(context, 6)
                }
            )
            r.addView(
                UiKit.button(context, "✅ Gördüm / Kapat", UiKit.COLOR_EMERALD, onClick = cb.onClearSos),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = UiKit.dp(context, 6)
                }
            )
            sosCard.addView(r)
            root.addView(sosCard)
            root.addView(UiKit.spacer(context, 10))
        }

        val activeExt = when {
            localExt.active -> localExt
            status?.pendingExtension?.active == true -> status.pendingExtension
            else -> null
        }
        if (activeExt != null) {
            val extCard = UiKit.card(context, Color.parseColor("#451A03"), UiKit.COLOR_AMBER)
            extCard.addView(UiKit.sectionTitle(context, "⏳ Ek Süre İsteği (+${activeExt.requestedMinutes} dk)", Color.parseColor("#FDE68A")))
            extCard.addView(UiKit.spacer(context, 4))
            extCard.addView(UiKit.bodyText(context, "${activeProfile.name}, ${activeExt.appName} için ek süre istiyor.", Color.WHITE))
            extCard.addView(UiKit.spacer(context, 8))
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(
                UiKit.button(context, "✅ +${activeExt.requestedMinutes} Dk Onayla", UiKit.COLOR_EMERALD) {
                    cb.onApproveExtension(activeExt)
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiKit.dp(context, 6)
                }
            )
            r.addView(
                UiKit.button(context, "❌ Reddet", UiKit.COLOR_RED, onClick = cb.onDenyExtension),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = UiKit.dp(context, 6)
                }
            )
            extCard.addView(r)
            root.addView(extCard)
            root.addView(UiKit.spacer(context, 10))
        }

        val pendingApps = status?.pendingNewApps ?: emptyList()
        if (pendingApps.isNotEmpty()) {
            val newAppCard = UiKit.card(context, Color.parseColor("#172554"), UiKit.COLOR_BLUE)
            newAppCard.addView(UiKit.sectionTitle(context, "🆕 Onay Bekleyen Yeni Uygulamalar", Color.parseColor("#93C5FD")))
            newAppCard.addView(UiKit.spacer(context, 6))
            for (pa in pendingApps.take(5)) {
                val r = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                r.addView(
                    UiKit.bodyText(context, pa.appName, Color.WHITE, 13f).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                )
                r.addView(
                    UiKit.chipButton(context, "✅ İzin Ver", true) {
                        cb.onApproveNewApp(pa.packageName, pa.appName)
                    }
                )
                newAppCard.addView(r)
                newAppCard.addView(UiKit.spacer(context, 6))
            }
            root.addView(newAppCard)
            root.addView(UiKit.spacer(context, 10))
        }

        // 3. 4 Navigation Tabs
        val tabsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val labels = listOf("📊 Özet", "📱 Süreler", "🛡️ Kurallar", "🎛️ Özellikler")
        labels.forEachIndexed { idx, lbl ->
            tabsRow.addView(
                UiKit.tabButton(context, lbl, activeTab == idx) { cb.onSelectTab(idx) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < labels.lastIndex) marginEnd = UiKit.dp(context, 5)
                }
            )
        }
        root.addView(tabsRow)
        root.addView(UiKit.spacer(context, 14))

        when (activeTab) {
            0 -> renderOverviewTab(context, root, activeProfile, policy, f, status, cb)
            1 -> renderAppsTab(context, root, policy, f, status, cb)
            2 -> renderRulesTab(context, root, activeProfile, profiles, policy, f, status, cb)
            else -> renderFeaturesTab(context, root, prefs, policy, f, cb)
        }
    }

    // =========================================================================
    // TAB 0: ÖZET, HIZLI KOMUTLAR, KONUM GEÇMİŞİ, HAFTALIK GRAFİK
    // =========================================================================
    private fun renderOverviewTab(
        context: Context,
        root: LinearLayout,
        activeProfile: ChildProfile,
        policy: PolicyConfig,
        f: FeatureToggles,
        status: ChildStatus?,
        cb: ParentDashboardCallbacks
    ) {
        val statusCard = UiKit.card(context)
        if (status == null) {
            statusCard.addView(UiKit.sectionTitle(context, "🔴 Henüz Çocuk Verisi Gelmedi", Color.parseColor("#FCA5A5")))
            statusCard.addView(UiKit.spacer(context, 6))
            statusCard.addView(
                UiKit.bodyText(
                    context,
                    "Çocuk telefonunda '${activeProfile.familyCode}' kodunu girin veya 'Kurallar' sekmesindeki QR kodu okutun."
                )
            )
        } else {
            val diffSec = if (status.timestampMs > 0L) (System.currentTimeMillis() - status.timestampMs) / 1000L else 9999L
            val (badgeText, badgeBg, badgeFg) = when {
                diffSec <= 90L -> Triple("🟢 ÇEVRİMİÇİ", Color.parseColor("#065F46"), Color.parseColor("#6EE7B7"))
                diffSec <= 360L -> Triple("🟡 ARKA PLAN (${diffSec / 60} dk)", Color.parseColor("#78350F"), Color.parseColor("#FDE68A"))
                else -> Triple("🔴 ÇEVRİMDIŞI", Color.parseColor("#7F1D1D"), Color.parseColor("#FCA5A5"))
            }
            val top = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(UiKit.sectionTitle(context, activeProfile.name).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            top.addView(UiKit.badge(context, badgeText, badgeBg, badgeFg))
            statusCard.addView(top)
            statusCard.addView(UiKit.spacer(context, 8))

            val batStr = if (status.batteryPct >= 0) "${status.batteryPct}% ${if (status.isCharging) "⚡ Şarjda" else "🔋"}" else "Bilinmiyor"
            val locStr = if (status.lat != 0.0 || status.lon != 0.0) {
                val acc = if (status.accuracyMeters > 0f) " (±${status.accuracyMeters.toInt()}m)" else ""
                "%.5f, %.5f%s".format(status.lat, status.lon, acc)
            } else {
                "Bekleniyor"
            }
            val zoneStr = when {
                !f.safeZonesEnabled -> "Pasif"
                status.insideZoneNames.isNotEmpty() -> "✅ ${status.insideZoneNames.joinToString(", ")} içinde"
                status.safeZoneBreached -> "🚨 Bölge dışında (${status.nearestZoneText})"
                else -> "Bölge tanımlı değil"
            }
            val remoteLockStr = when {
                policy.remoteLockIndefinite -> "🔐 Süresiz Kilitli"
                policy.isRemoteLocked(System.currentTimeMillis()) -> "🔐 Kilitli"
                else -> "Açık"
            }

            val text = buildString {
                appendLine("🕒 Son Sinyal: ${status.updatedAt}")
                appendLine("🔋 Pil: $batStr")
                appendLine("⏱️ Bugünkü Ekran: ${formatMinutes(status.totalScreenMinutes)}")
                if (status.currentAppName.isNotBlank()) appendLine("📲 Aktif Uygulama: ${status.currentAppName}")
                appendLine("📍 Konum: $locStr")
                appendLine("🛡️ Güvenli Bölge: $zoneStr")
                appendLine("🔒 Ayarlar Kilidi: ${if (status.settingsLocked) "Aktif" else "Pasif"}")
                append("🔐 Uzaktan Kilit: $remoteLockStr")
            }
            statusCard.addView(UiKit.bodyText(context, text, UiKit.COLOR_TEXT_PRIMARY, 13.5f))
        }
        root.addView(statusCard)
        root.addView(UiKit.spacer(context, 12))

        // Quick Remote Actions (3x2 grid)
        val actCard = UiKit.card(context)
        actCard.addView(UiKit.sectionTitle(context, "Hızlı Uzaktan Komutlar"))
        actCard.addView(UiKit.spacer(context, 8))

        val r1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        r1.addView(
            UiKit.button(context, "📍 Harita", UiKit.COLOR_BLUE) {
                cb.onOpenMaps(status?.lat ?: 0.0, status?.lon ?: 0.0, "Henüz konum gelmedi.")
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        )
        r1.addView(
            UiKit.button(context, "🔄 Uyandır", UiKit.COLOR_EMERALD, onClick = cb.onWakeAndRefresh),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(context, 6)
            }
        )
        actCard.addView(r1)
        actCard.addView(UiKit.spacer(context, 8))

        val r2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        r2.addView(
            UiKit.button(context, "🔒 Kilitle / Aç", UiKit.COLOR_RED, onClick = cb.onShowRemoteLockDialog),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        )
        r2.addView(
            UiKit.button(context, "🔊 Çaldır", UiKit.COLOR_VIOLET, onClick = cb.onPlaySound),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(context, 6)
            }
        )
        actCard.addView(r2)
        actCard.addView(UiKit.spacer(context, 8))

        val r3 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        r3.addView(
            UiKit.button(
                context,
                "💬 Aile Mesajı",
                if (f.familyMessagesEnabled) UiKit.COLOR_BLUE else UiKit.COLOR_SLATE,
                onClick = cb.onSendFamilyMessageDialog
            ),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        )
        r3.addView(
            UiKit.button(context, "🎁 +20 Dk Ödül", UiKit.COLOR_AMBER) { cb.onGrantBonusQuota(20) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(context, 6)
            }
        )
        actCard.addView(r3)
        root.addView(actCard)
        root.addView(UiKit.spacer(context, 12))

        // Weekly Usage Chart (only when weeklyReportEnabled)
        if (f.weeklyReportEnabled && status != null && status.weeklyHistory.isNotEmpty()) {
            val wkCard = UiKit.card(context)
            wkCard.addView(UiKit.sectionTitle(context, "📈 Son 7 Gün Ekran Süresi"))
            wkCard.addView(UiKit.weeklyBarChart(context, status.weeklyHistory))
            root.addView(wkCard)
            root.addView(UiKit.spacer(context, 12))
        }

        // Daily Location History (only when locationHistoryEnabled)
        if (f.locationHistoryEnabled && status != null && status.locationHistory.isNotEmpty()) {
            val locCard = UiKit.card(context)
            locCard.addView(UiKit.sectionTitle(context, "🗺️ Bugünkü Konum Geçmişi"))
            locCard.addView(UiKit.spacer(context, 6))
            for (pt in status.locationHistory.reversed().take(8)) {
                val lbl = if (pt.label.isNotBlank()) " • ${pt.label}" else ""
                val btn = UiKit.button(
                    context,
                    "🕒 ${formatTimeOnly(pt.timeMs)} — %.4f, %.4f%s".format(pt.lat, pt.lon, lbl),
                    UiKit.COLOR_SURFACE_ALT,
                    UiKit.COLOR_BORDER
                ) { cb.onOpenMaps(pt.lat, pt.lon, "Konum açılamadı.") }
                locCard.addView(btn)
                locCard.addView(UiKit.spacer(context, 6))
            }
            root.addView(locCard)
            root.addView(UiKit.spacer(context, 12))
        }

        // Permission Health
        val healthCard = UiKit.card(context)
        val perms = status?.permissions
        healthCard.addView(UiKit.sectionTitle(context, "Çocuk Cihazı İzin Sağlığı ${if (perms != null) "(${perms.grantedCount()}/7)" else ""}"))
        healthCard.addView(UiKit.spacer(context, 6))
        if (perms == null) {
            healthCard.addView(UiKit.bodyText(context, "İlk veri alındığında izin durumu görünür."))
        } else {
            val items = listOf(
                "Konum (Hassas)" to perms.locationFine,
                "Arka Plan Konumu" to perms.locationBackground,
                "Kullanım Erişimi" to perms.usageStats,
                "Ekran Üstü Kilit" to perms.overlay,
                "Pil Kısıtlaması Kapalı" to perms.batteryUnrestricted,
                "Cihaz Yöneticisi" to perms.deviceAdmin,
                "DNS VPN Filtresi" to perms.dnsVpnActive
            )
            for ((label, ok) in items) {
                val l = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, UiKit.dp(context, 3), 0, UiKit.dp(context, 3))
                }
                l.addView(UiKit.bodyText(context, label, UiKit.COLOR_TEXT_PRIMARY, 12.5f).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                l.addView(
                    UiKit.badge(
                        context,
                        if (ok) "Aktif" else "Eksik",
                        if (ok) Color.parseColor("#065F46") else Color.parseColor("#78350F"),
                        if (ok) Color.parseColor("#6EE7B7") else Color.parseColor("#FDE68A")
                    )
                )
                healthCard.addView(l)
            }
        }
        root.addView(healthCard)
    }

    // =========================================================================
    // TAB 1: GÜNLÜK KOTA & UYGULAMA SÜRELERİ
    // =========================================================================
    private fun renderAppsTab(
        context: Context,
        root: LinearLayout,
        policy: PolicyConfig,
        f: FeatureToggles,
        status: ChildStatus?,
        cb: ParentDashboardCallbacks
    ) {
        val quotaCard = UiKit.card(context)
        val today = PrefsManager.todayDateStr()
        val bonus = if (policy.dailyQuota.bonusDate == today) policy.dailyQuota.bonusMinutesToday else 0
        quotaCard.addView(UiKit.sectionTitle(context, "⏳ Günlük Toplam Ekran Kotası"))
        quotaCard.addView(UiKit.spacer(context, 4))
        quotaCard.addView(
            UiKit.bodyText(
                context,
                "Hafta içi: ${policy.dailyQuota.weekdayMinutes} dk • Hafta sonu: ${policy.dailyQuota.weekendMinutes} dk" +
                    (if (bonus > 0) " (+$bonus dk ödül)" else "") +
                    "\nDurum: ${if (f.dailyQuotaEnabled && policy.dailyQuota.enabled) "✅ Aktif" else "Pasif"}"
            )
        )
        quotaCard.addView(UiKit.spacer(context, 8))
        val qRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        qRow.addView(
            UiKit.button(
                context,
                if (f.dailyQuotaEnabled && policy.dailyQuota.enabled) "Kotayı Kapat" else "Kotayı Aç",
                if (f.dailyQuotaEnabled && policy.dailyQuota.enabled) UiKit.COLOR_SLATE else UiKit.COLOR_EMERALD
            ) {
                val next = !(f.dailyQuotaEnabled && policy.dailyQuota.enabled)
                cb.onUpdatePolicy(
                    policy.copy(
                        features = f.copy(dailyQuotaEnabled = next),
                        dailyQuota = policy.dailyQuota.copy(enabled = next)
                    ),
                    if (next) "Günlük kota açıldı." else "Günlük kota kapatıldı."
                )
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        )
        qRow.addView(
            UiKit.button(context, "Dakika Ayarla", UiKit.COLOR_BLUE, onClick = cb.onEditDailyQuotaDialog),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(context, 6)
            }
        )
        quotaCard.addView(qRow)
        root.addView(quotaCard)
        root.addView(UiKit.spacer(context, 12))

        val headerCard = UiKit.card(context)
        headerCard.addView(UiKit.sectionTitle(context, "Uygulama Bazlı Süre Sınırları"))
        headerCard.addView(UiKit.spacer(context, 4))
        val total = status?.totalScreenMinutes ?: 0L
        headerCard.addView(
            UiKit.bodyText(
                context,
                "Bugünkü toplam: ${formatMinutes(total)} • Özellik: ${if (f.appLimitsEnabled) "Aktif" else "Pasif (Özellikler'den açın)"}"
            )
        )
        root.addView(headerCard)
        root.addView(UiKit.spacer(context, 10))

        val apps = status?.apps ?: emptyList()
        if (apps.isEmpty()) {
            val emptyCard = UiKit.card(context)
            emptyCard.addView(UiKit.bodyText(context, "Henüz uygulama kullanım raporu alınmadı."))
            root.addView(emptyCard)
            return
        }
        for (item in apps) {
            val limit = policy.appLimitsMinutes[item.packageName]
            root.addView(
                UiKit.usageProgressRow(context, item.appName, item.displayMinutes, limit) {
                    cb.onSetAppLimitDialog(item.packageName, item.appName, limit)
                }
            )
            root.addView(UiKit.spacer(context, 8))
        }
    }

    // =========================================================================
    // TAB 2: ÇOKLU ZAMAN KURALI, ÇOKLU GÜVENLİ BÖLGE, WEB KATEGORİLERİ, QR
    // =========================================================================
    private fun renderRulesTab(
        context: Context,
        root: LinearLayout,
        activeProfile: ChildProfile,
        profiles: List<ChildProfile>,
        policy: PolicyConfig,
        f: FeatureToggles,
        status: ChildStatus?,
        cb: ParentDashboardCallbacks
    ) {
        // 1. Multi-Schedule Rules
        val schedCard = UiKit.card(context)
        schedCard.addView(UiKit.sectionTitle(context, "📅 Zamanlanmış Kilitler (Uyku / Ders)"))
        schedCard.addView(UiKit.spacer(context, 4))
        schedCard.addView(UiKit.bodyText(context, "Genel durum: ${if (f.schedulesEnabled) "Aktif" else "Pasif"} (Özellikler sekmesinden de değiştirilebilir)"))
        schedCard.addView(UiKit.spacer(context, 8))

        for (rule in policy.schedules) {
            schedCard.addView(
                UiKit.featureToggleRow(
                    context,
                    rule.name,
                    "${rule.formatRange()} • ${rule.formatDays()}",
                    rule.enabled,
                    UiKit.COLOR_VIOLET
                ) { isOn ->
                    val updated = policy.schedules.map {
                        if (it.id == rule.id) it.copy(enabled = isOn) else it
                    }
                    cb.onUpdatePolicy(
                        policy.copy(
                            schedules = updated,
                            features = if (isOn) f.copy(schedulesEnabled = true) else f
                        ),
                        "${rule.name}: ${if (isOn) "Aktif" else "Pasif"}"
                    )
                }
            )
            schedCard.addView(UiKit.spacer(context, 4))
            schedCard.addView(
                UiKit.button(context, "🗑️ '${rule.name}' Kuralını Sil", UiKit.COLOR_SLATE) {
                    val remaining = policy.schedules.filterNot { it.id == rule.id }
                    cb.onUpdatePolicy(policy.copy(schedules = remaining), "${rule.name} silindi.")
                }
            )
            schedCard.addView(UiKit.spacer(context, 8))
        }
        schedCard.addView(UiKit.button(context, "➕ Yeni Zaman Kuralı Ekle", UiKit.COLOR_VIOLET, onClick = cb.onAddScheduleDialog))
        root.addView(schedCard)
        root.addView(UiKit.spacer(context, 12))

        // 2. Multi-Safe Zones
        val zoneCard = UiKit.card(context)
        zoneCard.addView(UiKit.sectionTitle(context, "🛡️ Çoklu Güvenli Bölge (Ev / Okul / Kurs)"))
        zoneCard.addView(UiKit.spacer(context, 4))
        zoneCard.addView(UiKit.bodyText(context, "Genel durum: ${if (f.safeZonesEnabled) "Aktif" else "Pasif"}"))
        zoneCard.addView(UiKit.spacer(context, 8))

        for (z in policy.safeZones) {
            zoneCard.addView(
                UiKit.featureToggleRow(
                    context,
                    z.name,
                    "Yarıçap: ${z.radiusMeters}m • %.4f, %.4f".format(z.lat, z.lon),
                    z.enabled,
                    UiKit.COLOR_BLUE
                ) { isOn ->
                    val updated = policy.safeZones.map {
                        if (it.id == z.id) it.copy(enabled = isOn) else it
                    }
                    cb.onUpdatePolicy(
                        policy.copy(
                            safeZones = updated,
                            features = if (isOn) f.copy(safeZonesEnabled = true) else f
                        ),
                        "${z.name}: ${if (isOn) "Aktif" else "Pasif"}"
                    )
                }
            )
            zoneCard.addView(UiKit.spacer(context, 4))
            zoneCard.addView(
                UiKit.button(context, "🗑️ '${z.name}' Bölgesini Sil", UiKit.COLOR_SLATE) {
                    val remaining = policy.safeZones.filterNot { it.id == z.id }
                    cb.onUpdatePolicy(policy.copy(safeZones = remaining), "${z.name} silindi.")
                }
            )
            zoneCard.addView(UiKit.spacer(context, 8))
        }
        zoneCard.addView(
            UiKit.button(context, "➕ Mevcut Konumu Güvenli Bölge Ekle", UiKit.COLOR_BLUE) {
                cb.onAddSafeZoneDialog(status?.lat ?: 0.0, status?.lon ?: 0.0)
            }
        )
        root.addView(zoneCard)
        root.addView(UiKit.spacer(context, 12))

        // 3. Web & DNS Filtering + One-Tap Categories
        val dnsCard = UiKit.card(context)
        dnsCard.addView(UiKit.sectionTitle(context, "🌐 Web & DNS İçerik Filtresi"))
        dnsCard.addView(UiKit.spacer(context, 8))
        dnsCard.addView(
            UiKit.featureToggleRow(
                context,
                "Aile DNS Koruması (1.1.1.3)",
                "Yetişkin içerik ve zararlı siteleri otomatik engeller.",
                policy.safeSearchDns,
                UiKit.COLOR_EMERALD
            ) { isOn ->
                cb.onUpdatePolicy(policy.copy(safeSearchDns = isOn), "Aile DNS: ${if (isOn) "Aktif" else "Pasif"}")
            }
        )
        dnsCard.addView(UiKit.spacer(context, 8))

        for (cat in WebFilterCatalog.CATEGORIES) {
            val isCatOn = cat.id in policy.blockedCategories
            dnsCard.addView(
                UiKit.featureToggleRow(context, cat.title, cat.description, isCatOn, UiKit.COLOR_AMBER) { isOn ->
                    val next = if (isOn) policy.blockedCategories + cat.id else policy.blockedCategories - cat.id
                    cb.onUpdatePolicy(
                        policy.copy(blockedCategories = next),
                        "${cat.title}: ${if (isOn) "Engellendi" else "Serbest"}"
                    )
                }
            )
            dnsCard.addView(UiKit.spacer(context, 6))
        }

        dnsCard.addView(UiKit.button(context, "➕ Özel Alan Adı Engelle", UiKit.COLOR_AMBER, onClick = cb.onAddBlockedDomainDialog))
        if (policy.blockedDomains.isNotEmpty()) {
            dnsCard.addView(UiKit.spacer(context, 8))
            for (d in policy.blockedDomains) {
                dnsCard.addView(
                    UiKit.button(context, "🚫 $d (Kaldır)", UiKit.COLOR_SURFACE_ALT, UiKit.COLOR_BORDER) {
                        cb.onUpdatePolicy(
                            policy.copy(blockedDomains = policy.blockedDomains.filterNot { it == d }),
                            "$d engeli kaldırıldı."
                        )
                    }
                )
                dnsCard.addView(UiKit.spacer(context, 6))
            }
        }
        if (status != null && status.recentDomains.isNotEmpty()) {
            dnsCard.addView(UiKit.spacer(context, 8))
            dnsCard.addView(UiKit.bodyText(context, "Son Ziyaret Edilen Alan Adları:", UiKit.COLOR_TEXT_PRIMARY, 12.5f))
            dnsCard.addView(UiKit.bodyText(context, status.recentDomains.joinToString("\n") { "• $it" }, sizeSp = 12f))
        }
        root.addView(dnsCard)
        root.addView(UiKit.spacer(context, 12))

        // 4. Pairing QR, Updates & Account
        val acctCard = UiKit.card(context)
        acctCard.addView(UiKit.sectionTitle(context, "📷 Eşleştirme, QR Kod & Hesap"))
        acctCard.addView(UiKit.spacer(context, 4))
        acctCard.addView(UiKit.bodyText(context, "Aktif çocuk: ${activeProfile.name} • Kod: ${activeProfile.familyCode}"))
        acctCard.addView(UiKit.spacer(context, 8))
        val qrRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        qrRow.addView(
            UiKit.button(context, "📷 QR Kod Göster", UiKit.COLOR_EMERALD) {
                cb.onShowQrDialog(activeProfile.familyCode, activeProfile.name)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        )
        qrRow.addView(
            UiKit.button(context, "📋 Kodu Kopyala", UiKit.COLOR_BLUE) {
                cb.onCopyCode(activeProfile.familyCode)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(context, 6)
            }
        )
        acctCard.addView(qrRow)
        acctCard.addView(UiKit.spacer(context, 8))
        acctCard.addView(UiKit.button(context, "🔄 Güncellemeleri Kontrol Et", UiKit.COLOR_VIOLET, onClick = cb.onCheckUpdates))
        if (profiles.size > 1) {
            acctCard.addView(UiKit.spacer(context, 8))
            acctCard.addView(
                UiKit.button(context, "🗑️ '${activeProfile.name}' Profilini Kaldır", UiKit.COLOR_RED) {
                    cb.onRemoveChildDialog(activeProfile)
                }
            )
        }
        acctCard.addView(UiKit.spacer(context, 8))
        acctCard.addView(UiKit.button(context, "⚙️ Ebeveyn Oturumunu Sıfırla", UiKit.COLOR_SLATE, onClick = cb.onResetParentRole))
        root.addView(acctCard)
    }

    // =========================================================================
    // TAB 3: DEDICATED PER-FEATURE ON/OFF CONTROL CENTER
    // =========================================================================
    private fun renderFeaturesTab(
        context: Context,
        root: LinearLayout,
        prefs: PrefsManager,
        policy: PolicyConfig,
        f: FeatureToggles,
        cb: ParentDashboardCallbacks
    ) {
        val intro = UiKit.card(context)
        intro.addView(UiKit.sectionTitle(context, "🎛️ Özellik Kontrol Merkezi (${f.enabledCount()}/15 Aktif)"))
        intro.addView(UiKit.spacer(context, 4))
        intro.addView(
            UiKit.bodyText(
                context,
                "Her özelliği buradan tek dokunuşla Aktif veya Pasif yapabilirsiniz. Değişiklikler çocuk cihazına anında şifreli gönderilir."
            )
        )
        root.addView(intro)
        root.addView(UiKit.spacer(context, 12))

        fun addChildToggle(title: String, desc: String, checked: Boolean, updater: (FeatureToggles, Boolean) -> FeatureToggles) {
            root.addView(
                UiKit.featureToggleRow(context, title, desc, checked) { isOn ->
                    cb.onUpdatePolicy(
                        policy.copy(features = updater(f, isOn)),
                        "$title: ${if (isOn) "Aktif" else "Pasif"}"
                    )
                }
            )
            root.addView(UiKit.spacer(context, 8))
        }

        root.addView(UiKit.sectionTitle(context, "Çocuk Koruması Özellikleri"))
        root.addView(UiKit.spacer(context, 8))

        addChildToggle("Ayarlar & Silme Koruması", "Ayarlar ve Paket Yükleyici açılışında Ebeveyn PIN sorulur.", f.settingsLockEnabled) { t, v -> t.copy(settingsLockEnabled = v) }
        addChildToggle("Uygulama Süre Sınırları", "Tekil uygulamalara koyduğunuz dakika limitlerini uygular.", f.appLimitsEnabled) { t, v -> t.copy(appLimitsEnabled = v) }
        addChildToggle("Günlük Toplam Ekran Kotası", "Hafta içi / hafta sonu toplam ekran süresini sınırlar.", f.dailyQuotaEnabled) { t, v -> t.copy(dailyQuotaEnabled = v) }
        addChildToggle("Zamanlanmış Kilitler (Uyku/Ders)", "Belirlenen saat ve günlerde uygulamaları kilitler.", f.schedulesEnabled) { t, v -> t.copy(schedulesEnabled = v) }
        addChildToggle("+15 Dk Ek Süre İsteği", "Kilit ekranında çocuğun ek süre talep etme butonunu gösterir.", f.allowExtensionRequests) { t, v -> t.copy(allowExtensionRequests = v) }
        addChildToggle("Hızlı Aile Mesajları", "Ebeveynin gönderdiği notların ekranda belirmesini sağlar.", f.familyMessagesEnabled) { t, v -> t.copy(familyMessagesEnabled = v) }
        addChildToggle("Çoklu Güvenli Bölge (Geofence)", "Ev/okul/kurs giriş-çıkış uyarılarını takip eder.", f.safeZonesEnabled) { t, v -> t.copy(safeZonesEnabled = v) }
        addChildToggle("Günlük Konum Geçmişi", "Gün içi hareket noktalarını saat sırasıyla kaydeder.", f.locationHistoryEnabled) { t, v -> t.copy(locationHistoryEnabled = v) }
        addChildToggle("Web & DNS İçerik Filtresi", "Aile DNS, kategori engeli ve özel alan adı filtresini çalıştırır.", f.webFilterEnabled) { t, v -> t.copy(webFilterEnabled = v) }
        addChildToggle("Yeni Uygulama Uyarısı", "Yeni uygulama kurulduğunda ebeveyne anında bildirim gönderir.", f.newAppAlertEnabled) { t, v -> t.copy(newAppAlertEnabled = v) }
        addChildToggle("Yeni Uygulamaları Onaysız Kilitle", "Siz onaylayana kadar yeni kurulan uygulamalar açılamaz.", f.lockNewAppsUntilApproved) { t, v -> t.copy(lockNewAppsUntilApproved = v) }
        addChildToggle("SOS Acil Durum Butonu", "Çocuk ekranında acil durum butonu gösterilir.", f.sosButtonEnabled) { t, v -> t.copy(sosButtonEnabled = v) }
        addChildToggle("Haftalık Kullanım Grafiği", "Son 7 günün toplam ekran süresi grafiğini toplar.", f.weeklyReportEnabled) { t, v -> t.copy(weeklyReportEnabled = v) }
        addChildToggle("Düşük Pil Uyarısı (%15)", "Pil %15'in altına indiğinde günde bir kez uyarır.", f.lowBatteryAlertEnabled) { t, v -> t.copy(lowBatteryAlertEnabled = v) }
        addChildToggle("İzin / VPN Kapatma Uyarısı", "Bir koruma izni veya DNS VPN kapatılırsa anında uyarır.", f.tamperAlertEnabled) { t, v -> t.copy(tamperAlertEnabled = v) }

        root.addView(UiKit.spacer(context, 8))
        root.addView(UiKit.sectionTitle(context, "Ebeveyn Bildirim & Uygulama Ayarları"))
        root.addView(UiKit.spacer(context, 8))

        root.addView(
            UiKit.featureToggleRow(
                context,
                "Arka Plan Bildirim Servisi",
                "Uygulama kapalıyken SOS, bölge ve süre isteği bildirimlerini dinler.",
                prefs.parentBgAlertsEnabled,
                UiKit.COLOR_BLUE
            ) { isOn -> cb.onToggleParentBgAlerts(isOn) }
        )
        root.addView(UiKit.spacer(context, 8))

        fun addLocalNotifToggle(title: String, desc: String, checked: Boolean, setter: (Boolean) -> Unit) {
            root.addView(
                UiKit.featureToggleRow(context, title, desc, checked, UiKit.COLOR_BLUE) { isOn ->
                    setter(isOn)
                    cb.onLocalPrefsChanged()
                }
            )
            root.addView(UiKit.spacer(context, 8))
        }

        addLocalNotifToggle("Bildirim: SOS Acil Durum", "Acil durum sinyallerini yüksek öncelikle bildir.", prefs.notifySos) { prefs.notifySos = it }
        addLocalNotifToggle("Bildirim: Güvenli Bölge", "Bölgeye giriş / çıkış uyarılarını bildir.", prefs.notifySafeZone) { prefs.notifySafeZone = it }
        addLocalNotifToggle("Bildirim: Düşük Pil", "Düşük pil uyarılarını bildir.", prefs.notifyLowBattery) { prefs.notifyLowBattery = it }
        addLocalNotifToggle("Bildirim: Yeni Uygulama", "Yeni uygulama kurulumlarını bildir.", prefs.notifyNewApp) { prefs.notifyNewApp = it }
        addLocalNotifToggle("Bildirim: İzin / VPN Kapatma", "Koruma değişikliklerini bildir.", prefs.notifyTamper) { prefs.notifyTamper = it }
        addLocalNotifToggle("Bildirim: Ek Süre İsteği", "Tek tıkla Onayla/Reddet bildirimlerini göster.", prefs.notifyExtension) { prefs.notifyExtension = it }
        addLocalNotifToggle("Otomatik Güncelleme Kontrolü", "Açılışta GitHub Releases üzerinde yeni sürüm ara.", prefs.autoUpdateCheckEnabled) { prefs.autoUpdateCheckEnabled = it }
    }

    private fun formatMinutes(mins: Long): String {
        val h = mins / 60L
        val m = mins % 60L
        return if (h > 0L) "$h sa $m dk" else "$m dk"
    }

    private fun formatTimeOnly(tsMs: Long): String {
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(tsMs))
    }

    private fun formatDateTime(tsMs: Long): String {
        return SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(Date(tsMs))
    }
}

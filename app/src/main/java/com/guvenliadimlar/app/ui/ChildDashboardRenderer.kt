package com.guvenliadimlar.app.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import com.guvenliadimlar.app.data.PrefsManager
import com.guvenliadimlar.app.monitor.UsageStatsHelper
import com.guvenliadimlar.app.service.DnsFilterVpnService

class ChildDashboardCallbacks(
    val onTriggerSos: () -> Unit,
    val onRequestLocation: () -> Unit,
    val onRequestBackgroundLocation: () -> Unit,
    val onOpenUsageSettings: () -> Unit,
    val onOpenOverlaySettings: () -> Unit,
    val onRequestBatteryExemption: () -> Unit,
    val onActivateDeviceAdmin: () -> Unit,
    val onToggleDnsVpn: (Boolean) -> Unit,
    val onToggleSettingsLock: (Boolean) -> Unit,
    val onSyncNow: () -> Unit,
    val onCheckUpdates: () -> Unit,
    val onResetRole: () -> Unit
)

object ChildDashboardRenderer {

    fun render(
        context: Context,
        root: LinearLayout,
        prefs: PrefsManager,
        code: String,
        cb: ChildDashboardCallbacks
    ) {
        val health = UsageStatsHelper.getPermissionHealth(context, DnsFilterVpnService.isRunning)
        val policy = prefs.getPolicyConfig(code)
        val f = policy.features

        val summaryCard = UiKit.card(context, strokeColor = Color.parseColor("#065F46"))
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(
            UiKit.sectionTitle(context, "Koruma Durumu").apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        top.addView(
            UiKit.badge(
                context,
                "${health.grantedCount()}/7 İzin Aktif",
                if (health.grantedCount() >= 6) Color.parseColor("#065F46") else Color.parseColor("#78350F"),
                if (health.grantedCount() >= 6) Color.parseColor("#6EE7B7") else Color.parseColor("#FDE68A")
            )
        )
        summaryCard.addView(top)
        summaryCard.addView(UiKit.spacer(context, 6))

        val activeSchedules = if (f.schedulesEnabled) policy.schedules.count { it.enabled } else 0
        val activeZones = if (f.safeZonesEnabled) policy.safeZones.count { it.enabled } else 0
        val lines = buildString {
            appendLine("• Aktif ebeveyn özelliği: ${f.enabledCount()}/15")
            appendLine("• Uygulama süre sınırı: ${if (f.appLimitsEnabled) "${policy.appLimitsMinutes.size} uygulama" else "Pasif"}")
            appendLine("• Zamanlanmış kilit: ${if (activeSchedules > 0) "$activeSchedules kural" else "Pasif"}")
            appendLine("• Güvenli bölge: ${if (activeZones > 0) "$activeZones bölge" else "Pasif"}")
            append("• Web & DNS filtresi: ${if (f.webFilterEnabled) "Aktif" else "Pasif"}")
        }
        summaryCard.addView(UiKit.bodyText(context, lines, UiKit.COLOR_TEXT_PRIMARY, 13f))
        root.addView(summaryCard)
        root.addView(UiKit.spacer(context, 12))

        // SOS Panic Button (honors parent's sosButtonEnabled toggle!)
        if (f.sosButtonEnabled) {
            root.addView(
                UiKit.button(context, "🆘 ACİL DURUM (SOS) — EBEVEYNE KONUM GÖNDER", UiKit.COLOR_RED) {
                    AlertDialog.Builder(context)
                        .setTitle("🆘 Acil Durum Sinyali")
                        .setMessage("Ebeveyninizin telefonuna anlık konumunuzla acil durum (SOS) uyarısı gönderilsin mi?")
                        .setPositiveButton("Evet, Gönder") { _, _ -> cb.onTriggerSos() }
                        .setNegativeButton("İptal", null)
                        .show()
                }
            )
            root.addView(UiKit.spacer(context, 14))
        }

        root.addView(UiKit.sectionTitle(context, "Kurulum & İzin Kontrol Listesi"))
        root.addView(UiKit.spacer(context, 8))

        root.addView(
            UiKit.permissionRow(
                context,
                "1. Konum & Bildirim İzni",
                "Konum paylaşımı ve koruma bildirimi için gereklidir.",
                health.locationFine,
                if (health.locationFine) "Tekrar Kontrol Et" else "İzin Ver",
                cb.onRequestLocation
            )
        )
        root.addView(UiKit.spacer(context, 8))

        root.addView(
            UiKit.permissionRow(
                context,
                "2. Arka Plan Konum İzni",
                "Uygulama kapalıyken konum için 'Her zaman izin ver' seçin.",
                health.locationBackground,
                if (health.locationBackground) "Ayarları Aç" else "Her Zaman İzin Ver",
                cb.onRequestBackgroundLocation
            )
        )
        root.addView(UiKit.spacer(context, 8))

        root.addView(
            UiKit.permissionRow(
                context,
                "3. Uygulama Kullanım Erişimi",
                "Günlük süre ölçümü ve uygulama kilitleri için.",
                health.usageStats,
                if (health.usageStats) "Ayarları Aç" else "İzni Etkinleştir",
                cb.onOpenUsageSettings
            )
        )
        root.addView(UiKit.spacer(context, 8))

        root.addView(
            UiKit.permissionRow(
                context,
                "4. Ekran Üstü Kilit İzni",
                "Süre kilidi, aile mesajı ve PIN ekranı için.",
                health.overlay,
                if (health.overlay) "Ayarları Aç" else "Üstte Göster İzni Ver",
                cb.onOpenOverlaySettings
            )
        )
        root.addView(UiKit.spacer(context, 8))

        root.addView(
            UiKit.permissionRow(
                context,
                "5. Pil Kısıtlamasını Kaldır",
                "Sistemin koruma servisini uyutmasını engeller.",
                health.batteryUnrestricted,
                if (health.batteryUnrestricted) "Hazır" else "Kısıtlamayı Kaldır",
                cb.onRequestBatteryExemption
            )
        )
        root.addView(UiKit.spacer(context, 8))

        root.addView(
            UiKit.permissionRow(
                context,
                "6. Cihaz Yöneticisi (Silme Koruması)",
                "Uygulamanın tek dokunuşla kaldırılmasını zorlaştırır.",
                health.deviceAdmin,
                if (health.deviceAdmin) "Aktif" else "Aktifleştir",
                cb.onActivateDeviceAdmin
            )
        )
        root.addView(UiKit.spacer(context, 8))

        root.addView(
            UiKit.permissionRow(
                context,
                "7. Güvenli Web / DNS Koruması",
                "Zararlı ve engellenen alan adlarını yerel VPN ile filtreler.",
                health.dnsVpnActive,
                if (health.dnsVpnActive) "Filtreyi Durdur (PIN)" else "DNS Filtresini Başlat"
            ) { cb.onToggleDnsVpn(health.dnsVpnActive) }
        )
        root.addView(UiKit.spacer(context, 8))

        val settingsLocked = if (policy.version > 0L) f.settingsLockEnabled else prefs.lockSettings
        root.addView(
            UiKit.permissionRow(
                context,
                "8. Ayarlar & Kapatma Koruması",
                "Ayarlar veya Paket Yükleyici açıldığında Ebeveyn PIN sorulur.",
                settingsLocked,
                if (settingsLocked) "Korumayı Kapat (PIN)" else "Korumayı Aç"
            ) { cb.onToggleSettingsLock(settingsLocked) }
        )

        root.addView(UiKit.spacer(context, 14))
        root.addView(UiKit.button(context, "🚀 Şimdi Ebeveynle Senkronize Et", UiKit.COLOR_VIOLET, onClick = cb.onSyncNow))
        root.addView(UiKit.spacer(context, 10))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(
            UiKit.button(context, "🔄 Güncelleme", UiKit.COLOR_BLUE, onClick = cb.onCheckUpdates),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        )
        row.addView(
            UiKit.button(context, "🔐 Rolü Sıfırla (PIN)", UiKit.COLOR_SLATE, onClick = cb.onResetRole),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = UiKit.dp(context, 6)
            }
        )
        root.addView(row)
    }
}

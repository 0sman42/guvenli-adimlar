# Güvenli Adımlar (v2.0.0)

Android için sunucusuz, uçtan uca şifreli **Ebeveyn Kontrolü ve Çocuk Güvenliği** uygulaması. GitHub Actions ile bilgisayara Android Studio kurmadan otomatik olarak APK üretir.

## Öne Çıkan Özellikler (v2.0.0)

- **Temiz Android Proje Mimarisi:** Eski ZIP + YAML içine gömülü kod yapısı kaldırıldı; tüm kaynak kodlar standart Kotlin / Gradle / Android yapısına taşındı.
- **Uçtan Uca Şifreli Haberleşme (`AES-256-GCM`):** Ebeveyn ve çocuk cihazları arasındaki tüm `ntfy.sh` verileri (konum, kullanım raporları, kurallar, komutlar, SOS) 12 haneli Aile Kodu'ndan türetilen PBKDF2 anahtarıyla şifrelenir ve kanal adları SHA-256 ile gizlenir.
- **Tuzlanmış (Salted) PIN Koruması:** Ebeveyn PIN'i düz metin yerine SHA-256 özeti olarak saklanır. Ayarlar kilidi, uygulama süresi ve uyku/uzaktan kilit için geçici PIN izinleri birbirinden bağımsızdır.
- **Gerçek Zamanlı Uzaktan Komutlar:** `ntfy.sh` NDJSON akış dinleyicisi sayesinde:
  - **Uyandır & Yenile:** Anlık GPS konumu ve durum raporu ister.
  - **Uzaktan Ekran Kilidi:** 15 / 30 / 60 dk veya süresiz kilitleme / kilidi kaldırma (acil arama uygulamaları açık kalır).
  - **Telefonu Çaldır:** Kayıp veya sessizdeki cihazı 10 sn alarm sesiyle çaldırır.
- **Hassas Uygulama Süresi Takibi & Sınırı:** `UsageEvents` tabanlı gün içi ölçüm ve kalıcı ön plan uygulama önbelleği sayesinde çocuk uygulama içinde kalsa bile süre dolduğunda kilit anında devreye girer.
- **Uyku / Ders Saati Kilidi:** Gece yarısını geçen aralıklar (ör. `22:00 - 07:00`) dahil zamanlanmış kilit.
- **Güvenli Bölge (Geofence):** Çocuğun şu anki konumunu tek dokunuşla güvenli bölge yapın; bölge dışına çıkıldığında anında uyarı üretilir.
- **Yerel Web & DNS Filtresi (VPN):** `1.1.1.3` Cloudflare Aile DNS desteği, özel alan adı engelleme (alt alan adlarıyla birlikte `NXDOMAIN`) ve son ziyaret edilen alan adları özeti.
- **Acil Durum (SOS) Butonu:** Çocuk cihazından tek onayla ebeveyne anlık konum ve yüksek öncelikli uyarı gönderir.
- **İzin Sağlığı & Silme Koruması:** Cihaz Yöneticisi (Device Admin), OEM ayarlar kilidi ve Android 14 uyumlu Ön Plan Servisi (`specialUse|location`) ile kesintisiz çalışma.

## Proje Yapısı

```text
app/src/main/java/com/guvenliadimlar/app/
├── data/PrefsManager.kt
├── model/Models.kt
├── monitor/
│   ├── LocationTracker.kt
│   ├── PolicyEnforcer.kt
│   └── UsageStatsHelper.kt
├── receiver/
│   ├── BootAndRestartReceiver.kt
│   └── SafetyDeviceAdminReceiver.kt
├── security/CryptoHelper.kt
├── service/
│   ├── DnsFilterVpnService.kt
│   ├── DnsPacketParser.kt
│   └── SafetyForegroundService.kt
├── sync/CloudSyncHelper.kt
└── ui/
    ├── MainActivity.kt
    └── UiKit.kt
```

## APK Derleme ve Test

### GitHub Actions (Otomatik)
Depoya her `push` yapıldığında **Android APK Derleyici** iş akışı birim testleri çalıştırır ve `Guvenli-Adimlar-APK` artifact dosyasını üretir.

### Yerel Derleme
```bash
gradle testDebugUnitTest assembleDebug --no-daemon
```
Üretilen APK konumu: `app/build/outputs/apk/debug/app-debug.apk`.

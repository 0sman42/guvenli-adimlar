# Güvenli Adımlar (v3.0.0)

Android için sunucusuz, uçtan uca şifreli (`GZIP + AES-256-GCM`) **Ebeveyn Kontrolü ve Çocuk Güvenliği** uygulaması. GitHub Actions ile otomatik birim test ve R8 küçültülmüş Release APK üretir.

## v3.0.0 Yenilikleri & Özellik Listesi

Her özellik **🎛️ Özellikler** sekmesinden tek dokunuşla **Aktif / Pasif** yapılabilir:

### Ebeveyn Bildirim & İletişim
- **Arka Plan Bildirim Servisi (`ParentAlertService`):** Uygulama kapalıyken SOS, güvenli bölge giriş/çıkış, düşük pil (%15), yeni uygulama, izin/VPN kapatma ve ek süre isteklerini anlık bildirim olarak gösterir.
- **+15 Dk Ek Süre İsteği:** Çocuk kilit ekranından ek süre ister; ebeveyn bildirimden veya panelden tek dokunuşla **Onayla / Reddet** yapar.
- **Hızlı Aile Mesajı:** Çocuğun ekranında *"Gördüm / Tamam"* butonuna kadar görünen anlık not gönderme.
- **QR Kod ile Eşleştirme:** 12 haneli kodu elle yazmadan QR göster / tara ile hızlı kurulum.
- **Çoklu Çocuk Profili:** Tek ebeveyn telefonundan birden fazla çocuk cihazını profil çipleriyle yönetme.

### Konum, Süre & Güvenlik
- **Çoklu Güvenli Bölge (Ev / Okul / Kurs):** Ayrı ayrı açılıp kapatılabilen bölgeler ve giriş/çıkış uyarıları.
- **Günlük Konum Geçmişi:** Gün içinde hareket ettikçe kaydedilen noktaların saat sırasıyla listesi ve haritada açılması.
- **Yeni Uygulama Uyarısı & Onayı:** Yeni kurulan uygulamalar için bildirim ve isteğe bağlı *"Ebeveyn onaylayana kadar kilitle"* modu.
- **Çoklu Zaman Kuralı & Hafta İçi / Sonu Kota:** Birden fazla zaman bloğu (Uyku, Ders vb.) + hafta içi/sonu ayrı günlük toplam ekran süresi kotası.
- **Hazır Web Filtre Kategorileri (Yerel DNS VPN):** *Sosyal Medya*, *Oyun Siteleri*, *Video & Yayın*, *Bahis & Kumar* kategorileri + Cloudflare Aile DNS (`1.1.1.3`) + özel alan adı engelleme.
- **Haftalık Kullanım Grafiği:** Son 7 günün toplam ekran süresi çubuk grafiği.
- **SOS Acil Durum, Uzaktan Kilitle/Aç, Telefonu Çaldır & İzin Sağlığı.**
- **Uygulama İçi Güncelleme Kontrolü & R8 Küçültülmüş Release APK.**

## Yerel Test ve Derleme

```bash
gradle testDebugUnitTest assembleRelease --no-daemon
```
Çıktı: `app/build/outputs/apk/release/app-release.apk`.

Opsiyonel release imzalama için ortam değişkenleri: `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (GitHub Actions'ta `KEYSTORE_BASE64`). Tanımlanmazsa debug anahtarı ile otomatik imzalanır.

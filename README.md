<div align="center">

<img src="app/src/main/res/drawable/ic_cosmic_logo.png" alt="KDE Connect COSMIC Logo" width="128" height="128" />

# KDE Connect COSMIC — Android

**COSMIC Desktop tasarım diliyle sıfırdan yazılmış, modern KDE Connect v8 Android istemcisi.**

*A modern KDE Connect v8 Android client built from scratch in Kotlin & Jetpack Compose to match the System76 COSMIC Desktop aesthetic.*

[![Release](https://img.shields.io/github/v/release/whateverxxtr/kdeconnect-cosmic-android?color=94EBEB&style=flat-square)](https://github.com/whateverxxtr/kdeconnect-cosmic-android/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026--35)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://www.android.com/)
[![Protocol](https://img.shields.io/badge/KDE%20Connect-Protocol%20v8%20mTLS-94EBEB?style=flat-square)](#)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue?style=flat-square)](LICENSE)

[📥 APK İndir (`v1.0.0`)](https://github.com/whateverxxtr/kdeconnect-cosmic-android/raw/downloads/v1.0.0/KDE-Connect-COSMIC-v1.0.0.apk) · [🏷️ Releases](https://github.com/whateverxxtr/kdeconnect-cosmic-android/releases/latest) · [🖥️ Masaüstü Uygulaması (Rust / COSMIC)](https://github.com/whateverxxtr/kdeconnect-cosmic)

</div>

---

## Nedir?

**KDE Connect COSMIC**, CachyOS / Arch Linux + **COSMIC Desktop** masaüstü istemcisi ([`whateverxxtr/kdeconnect-cosmic`](https://github.com/whateverxxtr/kdeconnect-cosmic)) ile birebir görsel ve teknik uyum için sıfırdan **Kotlin + Jetpack Compose** ile geliştirilmiş bir KDE Connect v8 Android istemcisidir. Standart KDE Connect (v7/v8) masaüstü istemcileriyle de uyumludur.

Klasik karmaşık menüler yerine **COSMIC Dark (`#18191E`, `#23252D`, `#94EBEB`)** tasarım sistemini, 120Hz dokunmatik akıcılığını, dahili SFTP sunucusunu, çevrimdışı QR eşleştirmeyi ve tek ekran izin sihirbazını bir araya getirir.

---

## Öne Çıkan Özellikler

| Kategori | Özellikler |
|---|---|
| **Ağ & Güvenlik** | **KDE Connect Protocol v8** (EC P-256 sertifika + mTLS / SHA-256 parmak izi doğrulama), UDP 1716 yayın + unicast keşif yanıtı, mDNS (`_kdeconnect._udp.`), Wi-Fi & **Tailscale VPN** `NetworkCallback` ile otomatik yeniden bağlanma, çevrimdışı **CameraX + ZXing QR** tarama |
| **Bildirim & İletişim** | Canlı **Bildirim Aynalama** (`NotificationListenerService`), masaüstünden satır içi hızlı yanıt (**Inline Reply**) ve aksiyon butonları, uygulama bazlı filtreleme, **SMS / MMS + canlı OTP kodu** senkronizasyonu, mTLS MMS ek aktarımı, **Gelen Arama / Zili Sustur**, **vCard 3.0 Rehber** eşitleme |
| **Dosya & Pano** | Çift yönlü **Pano (Clipboard)** senkronizasyonu, mTLS çoklu dosya & URL paylaşımı, Android **Paylaş Menüsü (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`)** entegrasyonu |
| **Dahili SFTP Sunucusu** | Masaüstünden telefon dosyalarına ve fotoğraf galerisine kablosuz erişim için dahili **Apache MINA SSHD** SFTP sunucusu (Android **SAF `DocumentFile`** köprüsü, ECDSA P-256 & RSA-2048 anahtar, OpenSSH 9+ / `sshfs` uyumlu) |
| **Uzaktan Kontrol** | **120Hz Çoklu Dokunmatik Touchpad** (tek/çift parmak tık, sürükle-bırak, iki parmak kaydırma), **Türkçe / Unicode Sanal Klavye**, **Jiroskop Sunum Kumandası**, **PC Ekran Kilitleme**, çift yönlü **MPRIS Medya Kontrolü**, **PipeWire / PulseAudio Sistem Ses Mikseri**, **Uzaktan Komutlar** |
| **Kamera & Araçlar** | Masaüstünden uzaktan **CameraX Fotoğraf Çekme** (`kdeconnect.photo.request`), **Ping** ve Rahatsız Etme (DND) modunu aşan tam ekran **Telefonumu Bul** alarmı, **Android Hızlı Ayarlar (Quick Settings Tile)** |
| **Pil & Telemetri** | Canlı pil yüzdesi, şarj durumu, Wi-Fi / 5G sinyal gücü ve 100% pil dostu kalıcı ön plan servisi |

---

## Kurulum (APK)

1. [**Releases**](https://github.com/whateverxxtr/kdeconnect-cosmic-android/releases/latest) sayfasından `KDE-Connect-COSMIC-v1.0.0.apk` dosyasını indirin.
2. Android cihazınızda **"Bilinmeyen kaynaklardan yüklemeye izin ver"** seçeneğini onaylayıp kurun.
3. Uygulamayı açtığınızda karşınıza çıkan **İzin Sihirbazı** ile gerekli izinleri (Bildirimler, Bildirim Erişimi, Pil Optimizasyonu Kısıtlamasız, SMS/Rehber, Kamera) tek ekrandan verin.
4. Bilgisayarınızla eşleştirmek için:
   - Aynı Wi-Fi / Tailscale ağında cihazlar otomatik görünür, **veya**
   - Masaüstü uygulamasındaki **QR Kodu** telefonun sağ üstündeki QR tarayıcıyla okutun.

### Samsung Galaxy (One UI / S22 Ultra) İpuçları

- **Arka planda kopmaması için:** Ayarlar → Uygulamalar → *KDE Connect COSMIC* → Pil → **Kısıtlanmamış (Unrestricted)** seçin.
- **Kablosuz Dosya / Galeri (SFTP):** Ayarlar sekmesindeki **SFTP Paylaşılan Klasörler** bölümünden `DCIM` veya `Download` klasörünü seçerek SAF erişimi verin.
- **Bildirim yanıtları:** *Bildirim Erişimi* iznini açtıktan sonra WhatsApp / Telegram / SMS bildirimleri bilgisayardan doğrudan yanıtlanabilir.

---

## Kaynaktan Derleme

Gereksinimler: **JDK 17**, **Android SDK (API 35 / Build-Tools 35)**, **Gradle 8.x**.

```bash
git clone https://github.com/whateverxxtr/kdeconnect-cosmic-android.git
cd kdeconnect-cosmic-android

# Debug APK derleme
gradle assembleDebug

# Birim testleri (mTLS v8, protokol, SFTP loopback dahil 23 test)
gradle testDebugUnitTest

# İmzalı Release APK derleme (kendi keystore'unuz ile)
export COSMIC_KEYSTORE_PATH="keystore/your-release.jks"
export COSMIC_KEYSTORE_PASS="your-store-password"
export COSMIC_KEY_ALIAS="your-key-alias"
export COSMIC_KEY_PASS="your-key-password"
gradle assembleRelease
```

---

## Proje Mimarisi

```text
app/src/main/java/com/cosmic/kdeconnect/
├── core/
│   ├── crypto/       # EC P-256 sertifika üretimi & SHA-256 parmak izi doğrulama
│   ├── network/      # Protocol v8 mTLS oturum, UDP 1716, mDNS, Payload transfer
│   ├── permissions/  # İzin durumu kontrolörü
│   ├── plugins/      # Battery, Ping/FindMyPhone, Clipboard, Share, Notifications,
│   │                 # Contacts, SMS/MMS, Telephony, MousePad/Presenter, MPRIS,
│   │                 # SystemVolume, RunCommand, Lock, Photo (CameraX), SFTP
│   ├── prefs/        # DataStore tercihleri & eşleştirilmiş cihaz deposu
│   ├── protocol/     # NetworkPacket v8/v7 JSON serileştirme
│   ├── qr/           # Çevrimdışı QR payload ayrıştırıcı
│   ├── service/      # Ön plan servisi, BootReceiver, Android Quick Settings Tile
│   └── sftp/         # Apache MINA SSHD sunucusu & SAF DocumentFile sanal dosya sistemi
└── ui/               # COSMIC Dark Material 3 tema, Dashboard, Touchpad, Presenter,
                      # Medya & Ses, SFTP/Komutlar, Paylaşım Hedefi, QR Tarayıcı, İzin Sihirbazı
```

---

## Eşlik Eden Masaüstü Uygulaması

Bu uygulama, CachyOS / Arch Linux + COSMIC Desktop için saf **Rust** ile yazılmış masaüstü istemcisinin resmi eşlikçisidir:

➡️ **[`whateverxxtr/kdeconnect-cosmic`](https://github.com/whateverxxtr/kdeconnect-cosmic)**

---

## Lisans

Bu proje [MIT Lisansı](LICENSE) ile lisanslanmıştır.

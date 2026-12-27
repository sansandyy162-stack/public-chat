# Private Chat — Android Kotlin (native)

Aplikasi Android native Kotlin + Jetpack Compose untuk Private Chat,
terhubung ke **database Supabase yang sama dengan web**
(https://sansandyy162-stack.github.io/public-chat/), jadi pesan dari APK
muncul di web dan sebaliknya secara realtime.

## Fitur

- Login & daftar akun email + password (alur sama persis dengan web),
  sesi tersimpan + refresh token otomatis.
- Daftar chat: foto/inisial, preview pesan terakhir, badge unread, waktu.
- Ruang chat: kirim/terima teks, tombol Buzz ⚡ (getar di penerima),
  centang terkirim ✓ / dibaca ✓✓, indikator pending/gagal, preview reply,
  render foto/stiker/video/file yang dikirim dari web.
- Pemisah tanggal gaya WA (Hari ini / Kemarin / nama hari / tanggal lengkap),
  sticky saat scroll; muat riwayat lama dengan tombol "Muat pesan lama".
- Realtime lewat WebSocket Supabase (postgres_changes) + polling cadangan
  4 detik di ruang chat (sama seperti web) dan 5 detik di daftar chat.
- Heartbeat `last_seen` tiap 15 detik; status "online/terakhir dilihat".
- Notifikasi push FCM sungguhan (sejak 2.4): notifikasi hanya muncul
  saat pesan masuk (nama pengirim, cuplikan, bunyi/getar; ketuk membuka
  ruang chat), tanpa layanan latar / notifikasi persisten. Token FCM
  disimpan ke tabel Supabase `device_tokens`; pengirimnya Edge Function
  `send-push-notification` yang dipicu Database Webhook insert pesan.
  Panduan pasang lengkap:
  `supabase/functions/send-push-notification/README.md`.
  Build tanpa `android-kotlin/app/google-services.json` tetap aman
  (plugin google-services tidak diterapkan, `BuildConfig.FCM_ENABLED`
  false, Firebase tidak disentuh) dan CI tidak menerbitkan APK itu ke
  Release — Release hanya diperbarui bila file tersebut ada.

Belum ada di versi ini: kirim foto/file/stiker dari APK, edit/hapus pesan,
typing indicator.

## Teknis

- Package `com.masdien.privatechat` (sama dengan APK Capacitor) dan signing
  keystore yang sama via GitHub Actions secrets, jadi APK ini bisa
  meng-upgrade instalasi lama di HP. Versi 2.4 (versionCode 6).
- Tanpa SDK Supabase: REST (Auth + PostgREST) dan WebSocket Realtime
  langsung lewat OkHttp; JSON bawaan Android. Publishable/anon key sama
  dengan yang terbit di `app.js` web — akses data dijaga RLS + JWT user.
- minSdk 24, target/compile SDK 36, Kotlin 2.2.10, AGP 8.13.0, Gradle 8.14.3.

## Build

Build resmi lewat GitHub Actions (`.github/workflows/build-apk-kotlin.yml`),
hasilnya di Release **apk-kotlin** sebagai `PrivateChat-Kotlin.apk`
(+ artifact workflow). Build lokal butuh Android SDK + JDK 17:

```bash
cd android-kotlin
./gradlew assembleRelease
```

Tanpa `keystore.properties`, build rilis memakai debug signing (cukup untuk
uji, tidak bisa upgrade instalasi bertanda tangan rilis).

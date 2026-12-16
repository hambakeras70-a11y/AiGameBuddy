# AiGameBuddy

Fondasi aplikasi Android Kotlin + Jetpack Compose untuk asisten game.

## Status saat ini
- UI Compose dengan tombol izin tangkap layar, aksesibilitas, Ambil Alih Main, dan STOP.
- Foreground service MediaProjection dengan callback dan pembersihan resource.
- AccessibilityService dengan fungsi tap yang dilindungi aktivasi pengguna.
- Fondasi untuk analisis visi, mesin keputusan, dan memori pengalaman.

Belum tersedia: integrasi model AI multimodal, pengiriman frame ke backend, pembelajaran dari hasil, dan loop autopilot. Jadi ini belum merupakan autopilot penuh.

## Build
Buka repo dengan Android Studio dan JDK 17, lalu lakukan Gradle Sync dan jalankan konfigurasi app.
- Android SDK 35
- Minimum Android 8.0 (API 26)
- Buat Gradle Wrapper melalui Android Studio jika belum tersedia.

## Izin Android
1. Pengguna menyetujui dialog sistem MediaProjection.
2. Aktifkan AiGameBuddy pada Settings > Accessibility.
3. STOP menonaktifkan kontrol gestur dan menghentikan tangkap layar.

## Keamanan
Jangan menaruh API key di source code atau APK. Integrasi AI sebaiknya melalui backend dengan autentikasi dan pembatasan penggunaan. Uji hanya pada game/perangkat yang memang diizinkan dan patuhi aturan game.

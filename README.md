# AiGameBuddy

Aplikasi Android Kotlin + Jetpack Compose untuk agen game berbasis penglihatan layar, pembelajaran pengalaman lokal, dan kontrol aksesibilitas yang diaktifkan pengguna.

## Fitur fondasi
- UI Compose dengan izin tangkap layar, aksesibilitas, perintah suara, Ambil Alih Main, dan STOP.
- Foreground service MediaProjection untuk mengambil frame layar.
- Vision endpoint HTTPS melalui proxy; token proxy disimpan terenkripsi menggunakan Android Keystore.
- Kategori pengalaman game: umum, aksi, strategi, balapan, dan puzzle.
- Mode Bermain Mandiri menjadi pilihan awal: setelah pengguna memberi izin tangkap layar dan aksesibilitas serta mengisi endpoint proxy, agen dapat mengirim tap/swipe berdasarkan analisis layar.
- Mode Belajar tetap tersedia untuk menganalisis dan menyimpan saran tanpa mengirim gestur.
- Experience memory lokal menyimpan hingga 40 catatan terbaru dan memberi konteks pada analisis berikutnya.

## Cakupan permainan dan status pembelajaran

Aplikasi ditujukan sebagai platform lintas game Android, tetapi tidak otomatis memahami seluruh game hanya dengan satu prompt. Versi awal memiliki kontrol generik tap/swipe; setiap genre atau game mungkin memerlukan pengenalan UI, pemetaan kontrol, dan strategi khusus. Game dengan joystick virtual, tombol tahan, multi-touch, atau mekanik real-time membutuhkan pengembangan controller tambahan.


Saat ini penilaian hasil tindakan masih berupa sinyal heuristik: apakah gambar layar berubah setelah saran/tindakan. Perubahan layar bukan bukti bahwa tindakan berhasil atau menang. Tahap berikutnya perlu menambahkan umpan balik hasil dari pengguna, pengenalan tujuan/objek per game, dan evaluasi yang lebih kuat sebelum menyebutnya pembelajaran mandiri yang matang.

## Build
- JDK 17
- Android SDK 35
- Minimum Android 8.0 (API 26)
- Jalankan `./gradlew assembleDebug` dari Android Studio/terminal, atau gunakan workflow GitHub Actions `Build Android APK`.

## Izin Android
1. Pengguna menyetujui dialog sistem MediaProjection.
2. Aktifkan AiGameBuddy pada Settings > Accessibility untuk mengirim gestur.
3. Gunakan STOP untuk menghentikan autopilot dan tangkap layar.

## Keamanan dan batasan
- Jangan menaruh API key model AI di source code atau APK. Gunakan backend/proxy dengan autentikasi dan pembatasan penggunaan.
- Mode belajar tidak mengirim gestur. Mode mandiri harus dipilih secara eksplisit.
- AI lintas game memerlukan penyesuaian kategori, tujuan, dan kontrol tiap game; tidak semua game dapat dipahami dengan model generik.
- Uji hanya pada game/perangkat yang memang diizinkan dan patuhi aturan game.

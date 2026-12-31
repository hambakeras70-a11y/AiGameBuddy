package com.example.aigamebuddy

import android.app.Activity
import android.content.Context
import android.content.ComponentName
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AiGameBuddyScreen(this) }
    }
}

@Composable
private fun AiGameBuddyScreen(activity: Activity) {
    var status by remember { mutableStateOf("Siap. Aktifkan izin sebelum memulai.") }
    var selectedGameType by remember { mutableStateOf("general") }
    var trainingMode by remember { mutableStateOf(false) }
    var experienceCount by remember { mutableStateOf(GameLearningEngine.experienceCount(activity)) }
    var instruction by remember { mutableStateOf("Amati layar dan tunggu instruksi.") }
    var activeCommand by remember { mutableStateOf("Belum ada perintah suara.") }
    var proxyEndpoint by remember { mutableStateOf(ProxyConfigStore.endpoint(activity)) }
    var proxyToken by remember { mutableStateOf(ProxyConfigStore.token(activity)) }
    var lingCoachActive by remember { mutableStateOf(false) }
    var lingScenario by remember { mutableStateOf("Serang") }
    var lingGuide by remember { mutableStateOf("Skill 1: dekati atau ambil posisi di tembok. Tunggu celah sebelum masuk.") }
    var lingUltimateUsed by remember { mutableStateOf(false) }
    var recentLogs by remember { mutableStateOf(emptyList<String>()) }
    var readinessChecks by remember { mutableStateOf(emptyList<String>()) }
    var diagnosticEvents by remember { mutableStateOf(emptyList<String>()) }

    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            AppDiagnosticLog.record(activity, "screen_capture_permission_granted")
            val serviceIntent = Intent(activity, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_DATA, result.data)
            }
            try {
                AppDiagnosticLog.record(activity, "screen_capture_service_start_requested")
                androidx.core.content.ContextCompat.startForegroundService(activity, serviceIntent)
                status = "Izin diterima. Layanan perekam layar sedang dimulai."
            } catch (error: Exception) {
                val detail = "${error.javaClass.simpleName}: ${error.message ?: "tanpa pesan"}"
                activity.getSharedPreferences("capture_diagnostics", Context.MODE_PRIVATE).edit()
                    .putString("last_error", detail)
                    .putString("last_stage", "activity_start_service_failed: $detail")
                    .putLong("last_error_at", System.currentTimeMillis())
                    .apply()
                AppDiagnosticLog.record(activity, "screen_capture_service_start_error=$detail")
                status = "Gagal menjalankan layanan perekam: $detail"
            }
        } else { AppDiagnosticLog.record(activity, "screen_capture_permission_denied_or_cancelled"); status = "Izin tangkap layar dibatalkan." }
    }

    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode == Activity.RESULT_OK && !spoken.isNullOrBlank()) {
            val phrase = spoken.lowercase(Locale.forLanguageTag("id-ID"))
            activeCommand = spoken
            when {
                phrase.contains("berhenti") || phrase.contains("stop") -> {
                    GameControlService.instance?.setUserEnabled(false)
                    status = "Perintah diterapkan: berhenti. Kontrol gestur dinonaktifkan."
                }
                phrase.contains("mulai") || phrase.contains("mainkan") || phrase.contains("gantikan saya") || phrase.contains("ambil alih") -> {
                    instruction = spoken
                    GameControlService.instance?.setStrategy(spoken)
                    GameControlService.instance?.setGameType(selectedGameType)
                    GameControlService.instance?.setTrainingMode(trainingMode)
                    GameControlService.instance?.startAutopilot()
                    status = "Mode autopilot dimulai. Sistem hanya bertindak jika endpoint Vision AI tersedia."
                }
                phrase.contains("geser kiri") || phrase.contains("ke kiri") -> {
                    GameControlService.instance?.setUserEnabled(true)
                    val sent = GameControlService.instance?.swipeHorizontal(left = true) == true
                    status = if (sent) "Perintah geser kiri dikirim." else "Gestur gagal: aktifkan aksesibilitas dan mode kontrol."
                }
                phrase.contains("geser kanan") || phrase.contains("ke kanan") -> {
                    GameControlService.instance?.setUserEnabled(true)
                    val sent = GameControlService.instance?.swipeHorizontal(left = false) == true
                    status = if (sent) "Perintah geser kanan dikirim." else "Gestur gagal: aktifkan aksesibilitas dan mode kontrol."
                }
                phrase.contains("hindari") || phrase.contains("rintangan") -> {
                    instruction = spoken
                    GameControlService.instance?.setStrategy(spoken)
                    status = "Strategi diperbarui: fokus menghindari rintangan."
                }
                else -> {
                    instruction = spoken
                    status = "Perintah diterima sebagai instruksi teks."
                }
            }
        } else status = "Perintah suara tidak terdeteksi."
    }

    fun createDiagnosticReport(): String {
        val prefs = activity.getSharedPreferences("capture_diagnostics", Context.MODE_PRIVATE)
        val captureError = prefs.getString("last_error", "Tidak ada") ?: "Tidak ada"
        val captureStage = prefs.getString("last_stage", "Belum tersedia") ?: "Belum tersedia"
        val aiHistory = GameControlService.instance?.getRecentHistory()?.takeLast(50).orEmpty()
        val events = AppDiagnosticLog.recent(activity, 100)
        val diagnosticPrefs = activity.getSharedPreferences("app_diagnostic_events", Context.MODE_PRIVATE)
        val previousCrash = diagnosticPrefs.getString("last_uncaught_crash", null)
        val previousCrashAt = diagnosticPrefs.getLong("last_uncaught_crash_at", 0L)
        val frameAvailable = ScreenCaptureService.getLatestFrameBytes() != null
        return buildString {
            appendLine("AIGAMEBUDDY - LAPORAN DIAGNOSTIK")
            appendLine("Versi: ${BuildConfig.VERSION_NAME}")
            appendLine("Waktu laporan: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(java.util.Date())}")
            appendLine("Status aplikasi: $status")
            appendLine("Frame tersedia: $frameAvailable")
            appendLine("Tahap capture terakhir: $captureStage")
            appendLine("Error capture terakhir: $captureError")
            appendLine("Crash terakhir: ${if (previousCrash.isNullOrBlank()) "Tidak ada crash tercatat" else "Tercatat pada " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(java.util.Date(previousCrashAt))}")
            if (!previousCrash.isNullOrBlank()) { appendLine(); appendLine("DETAIL CRASH TERAKHIR"); appendLine(previousCrash) }
            appendLine("Kategori game: $selectedGameType | Mode belajar: $trainingMode")
            appendLine("Endpoint HTTPS terisi: ${proxyEndpoint.trim().startsWith("https://")}")
            appendLine("Token proxy terisi: ${proxyToken.isNotBlank()}")
            appendLine()
            appendLine("PEMERIKSAAN KESIAPAN")
            readinessChecks.forEach { appendLine(it) }
            appendLine()
            appendLine("RIWAYAT AI TERBARU")
            if (aiHistory.isEmpty()) appendLine("Belum ada riwayat AI di sesi ini.")
            else aiHistory.forEach { appendLine(it) }
            appendLine()
            appendLine("RIWAYAT KEJADIAN PERANGKAT")
            if (events.isEmpty()) appendLine("Belum ada kejadian tercatat.")
            else events.forEach { appendLine(it) }
            appendLine()
            appendLine("Catatan privasi: token proxy dan isi gambar layar tidak disertakan.")
        }
    }

    MaterialTheme {
        Scaffold { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("AIGAMEBUDDY", style = MaterialTheme.typography.headlineMedium)
                Text("AI game lintas genre • bermain mandiri dan belajar dari pengalaman")
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("PROFIL PERMAINAN", style = MaterialTheme.typography.titleMedium)
                        Text("Pilih kategori agar pengalaman AI tidak tercampur antarjenis game.")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = selectedGameType == "general", onClick = { selectedGameType = "general"; GameControlService.instance?.setGameType(selectedGameType) }, label = { Text("Umum") })
                            FilterChip(selected = selectedGameType == "action", onClick = { selectedGameType = "action"; GameControlService.instance?.setGameType(selectedGameType) }, label = { Text("Aksi") })
                            FilterChip(selected = selectedGameType == "strategy", onClick = { selectedGameType = "strategy"; GameControlService.instance?.setGameType(selectedGameType) }, label = { Text("Strategi") })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = selectedGameType == "racing", onClick = { selectedGameType = "racing"; GameControlService.instance?.setGameType(selectedGameType) }, label = { Text("Balapan") })
                            FilterChip(selected = selectedGameType == "puzzle", onClick = { selectedGameType = "puzzle"; GameControlService.instance?.setGameType(selectedGameType) }, label = { Text("Puzzle") })
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(if (trainingMode) "MODE BELAJAR" else "MODE BERMAIN MANDIRI (UTAMA)", style = MaterialTheme.typography.titleSmall)
                                Text(if (trainingMode) "AI menganalisis dan memberi saran tanpa menyentuh kontrol game." else "AI boleh menjalankan aksi setelah izin dan konfigurasi aktif.", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = trainingMode, onCheckedChange = { enabled ->
                                trainingMode = enabled
                                GameControlService.instance?.setTrainingMode(enabled)
                                status = if (enabled) "Mode belajar: AI tidak mengirim gestur." else "Mode mandiri dipilih; mulai hanya saat siap."
                            })
                        }
                        Text("Catatan pengalaman tersimpan: $experienceCount")
                    }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("FULL COMBO COACH", style = MaterialTheme.typography.titleMedium)
                        Text(if (lingCoachActive) "Panduan aktif — ikuti urutan skill secara manual." else "Panduan berhenti.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = lingScenario == "Serang", onClick = {
                                lingScenario = "Serang"
                                lingGuide = "Serang: dekati lewat tembok dengan Skill 1 → arahkan Skill 2 ke target → gunakan Ultimate saat masuk area lawan → ambil pedang untuk lanjutkan serangan."
                            }, label = { Text("Serang") })
                            FilterChip(selected = lingScenario == "Kabur", onClick = {
                                lingScenario = "Kabur"
                                lingGuide = "Kabur: gunakan Skill 1 menuju tembok → manfaatkan Skill 2 untuk menjauh atau melewati lawan → simpan Ultimate untuk menghindari burst bila diperlukan."
                            }, label = { Text("Kabur") })
                        }
                        Text(lingGuide, style = MaterialTheme.typography.bodyMedium)
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("PANDUAN SETELAH ULTIMATE", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    if (lingUltimateUsed) "ULTIMATE AKTIF: cari pedang yang terlihat paling dekat dan arahkan Skill 2 ke pedang itu. Ulangi ke pedang berikutnya jika masih tersedia."
                                    else "Saat kamu sudah menekan Ultimate Ling, tekan tombol di bawah untuk menampilkan panduan arah Skill 2.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Button(
                                    onClick = {
                                        lingUltimateUsed = true
                                        lingCoachActive = true
                                        status = "Panduan pasca-Ultimate aktif. Arahkan Skill 2 sendiri ke pedang yang terlihat."
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("SAYA SUDAH TEKAN ULTIMATE") }
                                OutlinedButton(
                                    onClick = { lingUltimateUsed = false },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("RESET PANDUAN") }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { lingCoachActive = true; status = "Ling Coach aktif. Ikuti panduan secara manual." }) { Text("MULAI PANDUAN") }
                            OutlinedButton(onClick = {
                                lingCoachActive = false
                                lingUltimateUsed = false
                                status = "Ling Coach dihentikan."
                            }) { Text("STOP") }
                        }
                        Text("Panduan ini tidak membaca posisi pedang secara otomatis dan tidak menekan Skill 2. Kamu tetap mengarahkan serta menekan Skill 2 sendiri.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text("Pengaturan AiGameBuddy / Vision AI", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = proxyEndpoint,
                    onValueChange = { proxyEndpoint = it },
                    label = { Text("URL HTTPS Gemini Proxy") },
                    placeholder = { Text("https://nama-worker.workers.dev") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = proxyToken,
                    onValueChange = { proxyToken = it },
                    label = { Text("Token akses proxy") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(onClick = {
                    try {
                        ProxyConfigStore.save(activity, proxyEndpoint, proxyToken)
                        status = "Konfigurasi proxy tersimpan aman di perangkat."
                    } catch (error: Exception) {
                        status = error.message ?: "Gagal menyimpan konfigurasi proxy."
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Simpan Konfigurasi Vision AI") }
                OutlinedTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    label = { Text("Instruksi aktif") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = {
                    val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    projectionLauncher.launch(manager.createScreenCaptureIntent())
                }, modifier = Modifier.fillMaxWidth()) { Text("Aktifkan Penglihatan Layar") }
                OutlinedButton(onClick = {
                    activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    status = "Aktifkan AiGameBuddy pada layanan aksesibilitas."
                }, modifier = Modifier.fillMaxWidth()) { Text("Buka Pengaturan Aksesibilitas") }
                OutlinedButton(onClick = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Ucapkan perintah untuk AiGameBuddy")
                    }
                    try {
                        voiceLauncher.launch(intent)
                    } catch (_: Exception) {
                        status = "Pengenalan suara tidak tersedia di perangkat ini."
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Perintah Suara Bahasa Indonesia") }
                Button(onClick = {
                    val controlService = GameControlService.instance
                    if (controlService == null) {
                        status = "Belum bisa mulai: aktifkan layanan aksesibilitas AiGameBuddy terlebih dahulu, lalu kembali ke aplikasi."
                    } else {
                        controlService.setStrategy(instruction)
                        controlService.setGameType(selectedGameType)
                        controlService.setTrainingMode(trainingMode)
                        controlService.startAutopilot()
                        experienceCount = GameLearningEngine.experienceCount(activity)
                        status = if (trainingMode) {
                            "Loop mode belajar dimulai. AI menganalisis tanpa mengirim gestur."
                        } else {
                            "Loop mode mandiri dimulai. Pastikan tangkap layar, endpoint HTTPS, dan token proxy sudah aktif."
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Ambil Alih Main") }
                OutlinedButton(onClick = {
                    GameControlService.instance?.stopAutopilot()
                    activity.stopService(Intent(activity, ScreenCaptureService::class.java).apply {
                        action = ScreenCaptureService.ACTION_STOP
                    })
                    status = "STOP: kontrol dan tangkap layar dihentikan."
                }, modifier = Modifier.fillMaxWidth()) { Text("STOP") }
                Text("Perintah suara terakhir: $activeCommand")
                Text("Status: $status")
                ScreenCaptureService.getLastError(activity)?.let { error ->
                    Text("Diagnostik terakhir perekam layar: $error", color = MaterialTheme.colorScheme.error)
                }
                ScreenCaptureService.getLastStage(activity)?.let { stage ->
                    Text("Tahap terakhir perekam layar: $stage", color = MaterialTheme.colorScheme.secondary)
                }
                Text("Frame tersedia: ${if (ScreenCaptureService.getLatestFrameBase64() != null) "Ya" else "Belum"}")
                OutlinedButton(onClick = {
                    val enabledServices = Settings.Secure.getString(
                        activity.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                    ).orEmpty()
                    val serviceComponent = ComponentName(activity, GameControlService::class.java).flattenToString()
                    val accessibilityReady = enabledServices.split(':').any { it.equals(serviceComponent, ignoreCase = true) }
                    val frameReady = ScreenCaptureService.getLatestFrameBase64() != null
                    val endpointReady = proxyEndpoint.trim().startsWith("https://")
                    val tokenReady = proxyToken.isNotBlank()
                    val checks = listOf(
                        if (accessibilityReady) "OK • Layanan aksesibilitas aktif" else "BELUM • Aktifkan layanan aksesibilitas AiGameBuddy",
                        if (frameReady) "OK • Frame layar tersedia" else "BELUM • Berikan izin tangkap layar dan tunggu frame",
                        if (endpointReady) "OK • Endpoint memakai HTTPS" else "BELUM • Isi endpoint HTTPS Worker",
                        if (tokenReady) "OK • Token proxy terisi" else "BELUM • Isi token akses proxy",
                        if (GameControlService.instance != null) "OK • Layanan kontrol terhubung" else "BELUM • Layanan kontrol belum terhubung"
                    )
                    readinessChecks = checks
                    status = if (checks.all { it.startsWith("OK") }) {
                        "Pemeriksaan lokal lengkap. Koneksi server tetap perlu diuji melalui log AI."
                    } else {
                        "Masih ada prasyarat lokal yang belum terpenuhi."
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Periksa Kesiapan Sistem") }
                if (readinessChecks.isNotEmpty()) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("PEMERIKSAAN KESIAPAN", style = MaterialTheme.typography.titleSmall)
                            readinessChecks.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                OutlinedButton(onClick = {
                    recentLogs = GameControlService.instance?.getRecentHistory()?.takeLast(8)?.reversed() ?: emptyList()
                    experienceCount = GameLearningEngine.experienceCount(activity)
                    status = if (recentLogs.isEmpty()) "Belum ada log keputusan AI. Pastikan layanan aksesibilitas aktif dan autopilot sudah dijalankan." else "Log keputusan AI diperbarui."
                }, modifier = Modifier.fillMaxWidth()) { Text("Periksa Log AI Terbaru") }
                if (recentLogs.isNotEmpty()) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("DIAGNOSTIK KEPUTUSAN AI", style = MaterialTheme.typography.titleSmall)
                            recentLogs.forEach { entry ->
                                Text(entry.substringAfter(":"), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("LAPORAN DIAGNOSTIK", style = MaterialTheme.typography.titleMedium)
                        Text("Catat kejadian, error tangkap layar, dan keputusan AI. Salin atau bagikan laporan ini ke ChatGPT saat ada masalah.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = {
                            val report = createDiagnosticReport()
                            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("AiGameBuddy diagnostic report", report))
                            Toast.makeText(activity, "Laporan diagnostik disalin. Tempelkan di chat ChatGPT.", Toast.LENGTH_LONG).show()
                            AppDiagnosticLog.record(activity, "diagnostic_report_copied")
                        }, modifier = Modifier.fillMaxWidth()) { Text("SALIN LAPORAN UNTUK CHATGPT") }
                        OutlinedButton(onClick = {
                            val report = createDiagnosticReport()
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Laporan Diagnostik AiGameBuddy")
                                putExtra(Intent.EXTRA_TEXT, report)
                            }
                            activity.startActivity(Intent.createChooser(shareIntent, "Bagikan laporan diagnostik"))
                            AppDiagnosticLog.record(activity, "diagnostic_report_share_opened")
                        }, modifier = Modifier.fillMaxWidth()) { Text("BAGIKAN LAPORAN") }
                        OutlinedButton(onClick = {
                            diagnosticEvents = AppDiagnosticLog.recent(activity, 100).reversed()
                        }, modifier = Modifier.fillMaxWidth()) { Text("LIHAT RIWAYAT KEJADIAN") }
                        diagnosticEvents.take(30).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
                Text("Model Vision AI: ${BuildConfig.VISION_MODEL_NAME}")
                Text("Token proxy disimpan terenkripsi menggunakan Android Keystore. Endpoint dan token wajib diisi sebelum AI dapat bertindak.")
            }
        }
    }
}

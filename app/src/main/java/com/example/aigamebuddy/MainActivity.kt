package com.example.aigamebuddy

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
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
    var instruction by remember { mutableStateOf("Amati layar dan tunggu instruksi.") }
    var activeCommand by remember { mutableStateOf("Belum ada perintah suara.") }
    var proxyEndpoint by remember { mutableStateOf(ProxyConfigStore.endpoint(activity)) }
    var proxyToken by remember { mutableStateOf(ProxyConfigStore.token(activity)) }
    var lingCoachActive by remember { mutableStateOf(false) }
    var lingScenario by remember { mutableStateOf("Serang") }
    var lingGuide by remember { mutableStateOf("Skill 1: dekati atau ambil posisi di tembok. Tunggu celah sebelum masuk.") }
    var lingUltimateUsed by remember { mutableStateOf(false) }

    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(activity, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_DATA, result.data)
            }
            androidx.core.content.ContextCompat.startForegroundService(activity, serviceIntent)
            status = "Izin tangkap layar diberikan; menunggu frame pertama."
        } else status = "Izin tangkap layar dibatalkan."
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

    MaterialTheme {
        Scaffold { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("LING ASSISTANT", style = MaterialTheme.typography.headlineMedium)
                Text("Pelatih combo Ling • mode panduan manual")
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
                    GameControlService.instance?.setStrategy(instruction)
                    GameControlService.instance?.startAutopilot()
                    status = "Autopilot aktif. Konfigurasi Vision AI diperlukan untuk aksi otomatis."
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
                Text("Frame tersedia: ${if (ScreenCaptureService.getLatestFrameBase64() != null) "Ya" else "Belum"}")
                Text("Model Vision AI: ${BuildConfig.VISION_MODEL_NAME}")
                Text("Token proxy disimpan terenkripsi menggunakan Android Keystore. Endpoint dan token wajib diisi sebelum AI dapat bertindak.")
            }
        }
    }
}

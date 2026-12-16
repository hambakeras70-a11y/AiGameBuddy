package com.example.aigamebuddy

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.aigamebuddy.capture.ScreenCaptureService
import com.example.aigamebuddy.control.GameControlService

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
    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(activity, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_DATA, result.data)
            }
            androidx.core.content.ContextCompat.startForegroundService(activity, serviceIntent)
            status = "Izin tangkap layar diberikan."
        } else status = "Izin tangkap layar dibatalkan."
    }
    MaterialTheme {
        Scaffold { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("AiGameBuddy", style = MaterialTheme.typography.headlineMedium)
                Text("Asisten game berbasis AI — fondasi awal")
                OutlinedTextField(value = instruction, onValueChange = { instruction = it }, label = { Text("Instruksi") }, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    projectionLauncher.launch(manager.createScreenCaptureIntent())
                }, modifier = Modifier.fillMaxWidth()) { Text("Izinkan Tangkap Layar") }
                OutlinedButton(onClick = {
                    activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    status = "Aktifkan AiGameBuddy pada layanan aksesibilitas."
                }, modifier = Modifier.fillMaxWidth()) { Text("Buka Pengaturan Aksesibilitas") }
                Button(onClick = {
                    GameControlService.instance?.setUserEnabled(true)
                    status = "Kontrol gestur diaktifkan. Belum ada aksi otomatis AI."
                }, modifier = Modifier.fillMaxWidth()) { Text("Ambil Alih Main") }
                OutlinedButton(onClick = {
                    GameControlService.instance?.setUserEnabled(false)
                    activity.stopService(Intent(activity, ScreenCaptureService::class.java))
                    status = "STOP: kontrol dan tangkap layar dihentikan."
                }, modifier = Modifier.fillMaxWidth()) { Text("STOP") }
                Text("Status: $status")
                Text("Versi awal belum mengirim frame ke AI atau melakukan permainan otomatis.")
            }
        }
    }
}

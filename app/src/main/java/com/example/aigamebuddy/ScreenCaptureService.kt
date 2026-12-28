package com.example.aigamebuddy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Base64
import java.util.concurrent.atomic.AtomicReference
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.io.ByteArrayOutputStream

class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    override fun onCreate() {
        super.onCreate()
        saveDiagnosticStage("service_created")
    }

    private fun saveDiagnosticStage(stage: String) {
        AppDiagnosticLog.record(this, "capture_stage=$stage")
        getSharedPreferences("capture_diagnostics", MODE_PRIVATE).edit()
            .putString("last_stage", stage)
            .putLong("last_stage_at", System.currentTimeMillis())
            .apply()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        saveDiagnosticStage("on_start_command")
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) return START_NOT_STICKY
        if (projection != null) return START_NOT_STICKY

        try {
            // On Android 14+, this service must become a mediaProjection foreground
            // service after consent and before getMediaProjection().
            saveDiagnosticStage("before_start_foreground")
            startAsForeground()
            saveDiagnosticStage("foreground_started")
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            if (resultCode != android.app.Activity.RESULT_OK) {
                throw IllegalArgumentException("Izin layar tidak valid (resultCode=$resultCode)")
            }
            val data: Intent = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_DATA)
            } ?: throw IllegalArgumentException("Data izin layar kosong")
            saveDiagnosticStage("before_get_media_projection")
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val activeProjection = manager.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("MediaProjection tidak tersedia")
            projection = activeProjection
            saveDiagnosticStage("media_projection_created")
            activeProjection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    // The system already stopped projection; avoid calling stop() recursively.
                    releaseCaptureResources(stopProjection = false)
                    stopSelf()
                }
            }, Handler(mainLooper))

            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = metrics.widthPixels.coerceAtLeast(1)
            val height = metrics.heightPixels.coerceAtLeast(1)

            saveDiagnosticStage("before_image_reader")
            captureThread = HandlerThread("AiGameBuddyFrameCapture").also { it.start() }
            captureHandler = Handler(captureThread!!.looper)
            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader?.setOnImageAvailableListener({ reader ->
                var image: Image? = null
                try {
                    // acquireLatestImage() juga harus berada di dalam try: beberapa perangkat
                    // dapat melempar exception saat buffer belum siap atau reader ditutup.
                    image = reader.acquireLatestImage()
                    if (image == null) return@setOnImageAvailableListener

                    val jpegBytes = imageToJpegBytes(image!!)
                    latestFrameBytes.set(jpegBytes)
                    latestFrameBase64.set(Base64.encodeToString(jpegBytes, Base64.NO_WRAP))
                    saveDiagnosticStage("first_frame_received")
                } catch (error: Exception) {
                    val detail = "${error.javaClass.simpleName}: ${error.message ?: "tanpa pesan"}"
                    getSharedPreferences("capture_diagnostics", MODE_PRIVATE).edit()
                        .putString("last_error", "Frame capture: $detail")
                        .putString("last_stage", "frame_callback_error: $detail")
                        .putLong("last_error_at", System.currentTimeMillis())
                        .apply()
                    AppDiagnosticLog.record(this, "frame_callback_error=$detail")
                    android.util.Log.e("AiGameBuddy", "Gagal mengambil atau mengolah frame layar: $detail", error)
                } finally {
                    try {
                        image?.close()
                    } catch (closeError: Exception) {
                        android.util.Log.w("AiGameBuddy", "Gagal menutup image frame", closeError)
                    }
                }
            }, captureHandler)

            saveDiagnosticStage("before_virtual_display")
            virtualDisplay = activeProjection.createVirtualDisplay(
                "AiGameBuddyCapture", width, height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader?.surface, null, captureHandler
            ) ?: throw IllegalStateException("VirtualDisplay gagal dibuat")
            saveDiagnosticStage("capture_started_waiting_for_frame")
            return START_NOT_STICKY
        } catch (error: Exception) {
            val detail = "${error.javaClass.simpleName}: ${error.message ?: "tanpa pesan"}"
            getSharedPreferences("capture_diagnostics", MODE_PRIVATE).edit()
                .putString("last_error", detail)
                .putString("last_stage", "exception: $detail")
                .putLong("last_error_at", System.currentTimeMillis()).apply()
            AppDiagnosticLog.record(this, "capture_start_error=$detail")
            android.util.Log.e("AiGameBuddy", "Gagal memulai screen capture: $detail", error)
            releaseCaptureResources(stopProjection = true)
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) { }
            stopSelf(startId)
            return START_NOT_STICKY
        }
    }

    private fun imageToJpegBytes(image: Image): ByteArray {
        if (image.format != PixelFormat.RGBA_8888) {
            throw IllegalStateException("Format frame tidak sesuai: ${image.format}, diharapkan RGBA_8888")
        }

        val width = image.width
        val height = image.height
        val plane = image.planes.firstOrNull()
            ?: throw IllegalStateException("Plane RGBA tidak tersedia")
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val pixels = IntArray(width * height)

        // ImageReader RGBA dapat memiliki padding di akhir setiap baris.
        // Gunakan rowStride dan pixelStride agar aman untuk resolusi/perangkat berbeda.
        for (row in 0 until height) {
            for (col in 0 until width) {
                val index = row * rowStride + col * pixelStride
                if (index + 3 >= buffer.limit()) {
                    throw IllegalStateException("Buffer RGBA terlalu pendek pada ($col, $row)")
                }
                val red = buffer.get(index).toInt() and 0xff
                val green = buffer.get(index + 1).toInt() and 0xff
                val blue = buffer.get(index + 2).toInt() and 0xff
                pixels[row * width + col] = android.graphics.Color.rgb(red, green, blue)
            }
        }

        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val output = ByteArrayOutputStream()
        try {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 55, output)) {
                throw IllegalStateException("Gagal mengompres frame menjadi JPEG")
            }
            return output.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun startAsForeground() {
        val channelId = "aigamebuddy_capture"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "Screen capture", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("AiGameBuddy aktif")
            .setContentText("Tangkap layar berjalan sampai dihentikan.")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(41, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(41, notification)
    }

    private fun stopCapture() {
        releaseCaptureResources(stopProjection = true)
    }

    private fun releaseCaptureResources(stopProjection: Boolean) {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        imageReader = null
        captureHandler = null
        captureThread?.quitSafely()
        captureThread = null
        val oldProjection = projection
        projection = null
        if (stopProjection) {
            try { oldProjection?.stop() } catch (error: Exception) {
                android.util.Log.w("AiGameBuddy", "Gagal menghentikan MediaProjection", error)
            }
        }
        latestFrameBase64.set(null)
        latestFrameBytes.set(null)
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.example.aigamebuddy.capture.START"
        const val ACTION_STOP = "com.example.aigamebuddy.capture.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "projection_data"

        fun getLastError(context: android.content.Context): String? =
            context.getSharedPreferences("capture_diagnostics", MODE_PRIVATE).getString("last_error", null)

        fun getLastStage(context: android.content.Context): String? =
            context.getSharedPreferences("capture_diagnostics", MODE_PRIVATE).getString("last_stage", null)

        private val latestFrameBase64 = AtomicReference<String?>(null)
        private val latestFrameBytes = AtomicReference<ByteArray?>(null)

        fun getLatestFrameBase64(): String? = latestFrameBase64.get()
        fun getLatestFrameBytes(): ByteArray? = latestFrameBytes.get()?.copyOf()
    }
}

package com.example.aigamebuddy

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Base64
import android.view.accessibility.AccessibilityEvent
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit

class GameControlService : AccessibilityService() {
    @Volatile private var userEnabled = false
    @Volatile private var loopRunning = false
    @Volatile private var strategy = "Amati layar, identifikasi keadaan game, dan pilih aksi paling aman."
    @Volatile private var trainingMode = false
    @Volatile private var gameType = "general"
    @Volatile private var loopThread: Thread? = null
    private var previousDigest: String? = null
    private var stuckFrames = 0
    private val history = ArrayDeque<String>()
    private val http = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() { stopAutopilot() }

    fun setUserEnabled(enabled: Boolean) {
        userEnabled = enabled
        if (!enabled) stopAutopilot()
    }

    fun setStrategy(value: String) { strategy = value.take(500) }

    fun setTrainingMode(enabled: Boolean) { trainingMode = enabled }

    fun setGameType(value: String) { gameType = value.take(40).ifBlank { "general" } }

    fun startAutopilot() {
        userEnabled = true
        if (loopRunning) return
        loopRunning = true
        loopThread = Thread({
            try {
                while (loopRunning && userEnabled) {
                    val frame = ScreenCaptureService.getLatestFrameBytes()
                    if (frame != null) processFrame(frame)
                    Thread.sleep(LOOP_INTERVAL_MS)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                loopRunning = false
            }
        }, "AiGameBuddyDecisionLoop").also { it.start() }
    }

    fun stopAutopilot() {
        userEnabled = false
        loopRunning = false
        loopThread?.interrupt()
        loopThread = null
    }

    private fun processFrame(frame: ByteArray) {
        val digest = MessageDigest.getInstance("SHA-256").digest(frame)
            .joinToString("") { "%02x".format(it) }
        if (digest == previousDigest) stuckFrames++ else stuckFrames = 0
        previousDigest = digest
        val previousOutcome = GameLearningEngine.evaluateLatestAction(this, digest)
        remember("frame_changed=${stuckFrames == 0}; stuck_count=$stuckFrames; previous_outcome=$previousOutcome")

        // Without a configured, authenticated vision endpoint, never guess game actions.
        val endpoint = ProxyConfigStore.endpoint(this)
        val token = ProxyConfigStore.token(this)
        if (!endpoint.startsWith("https://") || token.isBlank()) {
            remember("fallback=wait; reason=proxy_not_configured")
            return
        }
        val decision = requestVisionDecision(frame, endpoint, token) ?: run {
            remember("fallback=wait; reason=vision_response_invalid")
            return
        }
        if (!userEnabled) return

        val selectedAction = decision.optString("action", "wait").lowercase()
        val decisionReason = decision.optString("reason", "no_reason")
        if (trainingMode) {
            GameLearningEngine.recordAction(this, gameType, selectedAction, decisionReason, digest)
            remember("training_suggestion=$selectedAction; reason=$decisionReason; no_gesture_sent=true")
            return
        }

        when (selectedAction) {
            "tap" -> {
                val x = decision.optDouble("x", -1.0).toFloat()
                val y = decision.optDouble("y", -1.0).toFloat()
                val metrics = resources.displayMetrics
                val px = if (x in 0f..1f) x * metrics.widthPixels else x
                val py = if (y in 0f..1f) y * metrics.heightPixels else y
                if (stuckFrames >= STUCK_LIMIT) {
                    remember("fallback=wait; reason=screen_stuck")
                } else {
                    GameLearningEngine.recordAction(this, gameType, "tap", decisionReason, digest)
                    val ok = tap(px, py)
                    remember("action=tap; accepted=$ok; reason=${decision.optString("reason")}")
                }
            }
            "swipe" -> {
                if (stuckFrames >= STUCK_LIMIT) {
                    remember("fallback=wait; reason=screen_stuck")
                } else {
                    val direction = decision.optString("direction", "left").lowercase()
                    GameLearningEngine.recordAction(this, gameType, "swipe_$direction", decisionReason, digest)
                    val ok = swipeHorizontal(left = direction != "right")
                    remember("action=swipe; direction=$direction; accepted=$ok")
                }
            }
            else -> remember("action=wait; reason=${decision.optString("reason", "model_wait")}")
        }
    }

    private fun requestVisionDecision(frame: ByteArray, endpoint: String, token: String): JSONObject? {
        return try {
            val image = Base64.encodeToString(frame, Base64.NO_WRAP)
            val prompt = """
                You are a cautious game-screen assistant. Analyze this screenshot and user strategy:
                $strategy
                Game category: $gameType.
                Recent on-device experience (screen-change outcomes are heuristic only):
                ${GameLearningEngine.learningContext(this, gameType)}
                Stuck-frame count: $stuckFrames.
                Return ONLY one JSON object:
                {"action":"tap|swipe|wait","x":0.0,"y":0.0,"direction":"left|right","reason":"short explanation"}
                For tap, x and y must be normalized from 0.0 to 1.0 relative to image dimensions.
                Use wait when uncertain, on menus/dialogs you cannot safely interpret, or when repeated actions made no progress.
                Never invent UI coordinates. Do not repeat the same action when the screen is unchanged.
            """.trimIndent()
            val payload = JSONObject()
                .put("model", BuildConfig.VISION_MODEL_NAME)
                .put("temperature", 0)
                .put("max_tokens", 250)
                .put("messages", org.json.JSONArray().put(
                    JSONObject().put("role", "user").put("content", org.json.JSONArray()
                        .put(JSONObject().put("type", "text").put("text", prompt))
                        .put(JSONObject().put("type", "image_url").put("image_url",
                            JSONObject().put("url", "data:image/jpeg;base64,$image"))))
                ))
            val request = Request.Builder()
                .url(endpoint)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer $token")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val content = JSONObject(body).optJSONArray("choices")
                    ?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
                    ?: return null
                val cleaned = content.trim().removePrefix("```json").removePrefix("```")
                    .removeSuffix("```").trim()
                val parsed = JSONObject(cleaned)
                if (parsed.optString("action") !in setOf("tap", "swipe", "wait")) null else parsed
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun remember(entry: String) {
        synchronized(history) {
            if (history.size >= HISTORY_LIMIT) history.removeFirst()
            history.addLast("${System.currentTimeMillis()}:$entry")
        }
    }

    fun getRecentHistory(): List<String> = synchronized(history) { history.toList() }

    fun tap(x: Float, y: Float, durationMs: Long = 80L): Boolean {
        if (!userEnabled || x < 0f || y < 0f || x > resources.displayMetrics.widthPixels ||
            y > resources.displayMetrics.heightPixels || durationMs !in 1L..1000L) return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs)).build()
        return dispatchGesture(gesture, null, null)
    }

    fun swipeHorizontal(left: Boolean, durationMs: Long = 220L): Boolean {
        if (!userEnabled || durationMs !in 80L..1000L) return false
        val metrics = resources.displayMetrics
        val y = metrics.heightPixels * 0.55f
        val centerX = metrics.widthPixels * 0.5f
        val distance = metrics.widthPixels * 0.28f
        val startX = if (left) centerX + distance else centerX - distance
        val endX = if (left) centerX - distance else centerX + distance
        val path = Path().apply { moveTo(startX, y); lineTo(endX, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs)).build()
        return dispatchGesture(gesture, null, null)
    }

    override fun onDestroy() {
        stopAutopilot()
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val LOOP_INTERVAL_MS = 1300L
        private const val STUCK_LIMIT = 3
        private const val HISTORY_LIMIT = 50
        @Volatile var instance: GameControlService? = null
    }
}

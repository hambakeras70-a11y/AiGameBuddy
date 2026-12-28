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
    @Volatile private var lastVisionFailureReason = "vision_not_checked"
    private val history = ArrayDeque<String>()
    private val http = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    override fun onServiceConnected() { instance = this; AppDiagnosticLog.record(this, "accessibility_service_connected") }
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
        AppDiagnosticLog.record(this, "autopilot_start_requested; training=$trainingMode; game=$gameType")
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
        AppDiagnosticLog.record(this, "autopilot_stopped")
        userEnabled = false
        loopRunning = false
        loopThread?.interrupt()
        loopThread = null
    }

    private fun processFrame(frame: ByteArray) {
        val digest = MessageDigest.getInstance("SHA-256").digest(frame)
            .joinToString("") { "%02x".format(it) }
        val frameUnchanged = digest == previousDigest
        if (frameUnchanged) stuckFrames++ else stuckFrames = 0
        previousDigest = digest
        val previousOutcome = GameLearningEngine.evaluateLatestAction(this, digest)
        remember("frame_changed=${!frameUnchanged}; stuck_count=$stuckFrames; previous_outcome=$previousOutcome")

        // An identical screenshot contains no new visual information. Avoid paying for
        // another Vision request and avoid repeating an action against a frozen frame.
        if (frameUnchanged) {
            remember("fallback=wait; reason=identical_frame_skipped_vision")
            return
        }

        // Without a configured, authenticated vision endpoint, never guess game actions.
        val endpoint = ProxyConfigStore.endpoint(this)
        val token = ProxyConfigStore.token(this)
        if (!endpoint.startsWith("https://") || token.isBlank()) {
            remember("fallback=wait; reason=proxy_not_configured")
            return
        }
        val decision = requestVisionDecision(frame, endpoint, token) ?: run {
            remember("fallback=wait; reason=$lastVisionFailureReason")
            return
        }
        if (!userEnabled) return

        val scene = decision.optJSONObject("scene")
        val gameState = scene?.optString("game_state", "unknown")?.lowercase() ?: "unknown"
        scene?.let {
            val player = it.optString("player", "unknown").take(100)
            val enemies = it.optJSONArray("enemies")?.length() ?: 0
            val obstacles = it.optJSONArray("obstacles")?.length() ?: 0
            val targets = it.optJSONArray("targets")?.length() ?: 0
            val buttons = it.optJSONArray("ui_buttons")?.length() ?: 0
            remember("scene_state=$gameState; player=$player; enemies=$enemies; obstacles=$obstacles; targets=$targets; buttons=$buttons")
        }

        // Only act when the model explicitly recognizes active gameplay with adequate confidence.
        // Menus, unknown scenes, terminal states, and uncertain detections remain observation-only.
        val sceneConfidence = scene?.optDouble("confidence", 0.0)?.toFloat() ?: 0f
        if (gameState != "playing") {
            remember("fallback=wait; reason=scene_state_$gameState")
            return
        }
        if (!sceneConfidence.isFinite() || sceneConfidence < MIN_SCENE_CONFIDENCE) {
            remember("fallback=wait; reason=low_scene_confidence; confidence=$sceneConfidence")
            return
        }

        val selectedAction = decision.optString("action", "wait").lowercase()
        val decisionReason = decision.optString("reason", "no_reason")
        if (trainingMode) {
            GameLearningEngine.recordAction(this, gameType, selectedAction, decisionReason, digest)
            remember("training_suggestion=$selectedAction; reason=$decisionReason; no_gesture_sent=true")
            return
        }

        when (selectedAction) {
            "tap" -> {
                val x = normalizedCoordinate(decision, "x", -1f)
                val y = normalizedCoordinate(decision, "y", -1f)
                if (stuckFrames >= STUCK_LIMIT) {
                    remember("fallback=wait; reason=screen_stuck")
                } else if (x < 0f || y < 0f) {
                    remember("fallback=wait; reason=invalid_tap_coordinates")
                } else {
                    val metrics = resources.displayMetrics
                    GameLearningEngine.recordAction(this, gameType, "tap", decisionReason, digest)
                    val ok = tap(x * metrics.widthPixels, y * metrics.heightPixels)
                    remember("action=tap; accepted=$ok; reason=${decision.optString("reason")}")
                }
            }
            "swipe", "joystick" -> {
                if (stuckFrames >= STUCK_LIMIT) {
                    remember("fallback=wait; reason=screen_stuck")
                } else {
                    val x1 = normalizedCoordinate(decision, "x", -1f)
                    val y1 = normalizedCoordinate(decision, "y", -1f)
                    val x2 = normalizedCoordinate(decision, "x2", -1f)
                    val y2 = normalizedCoordinate(decision, "y2", -1f)
                    val duration = decision.optLong("duration_ms", if (selectedAction == "joystick") 700L else 250L)
                        .coerceIn(80L, if (selectedAction == "joystick") 900L else 1200L)
                    if (x1 < 0f || y1 < 0f || x2 < 0f || y2 < 0f) {
                        remember("fallback=wait; reason=invalid_gesture_coordinates")
                    } else {
                        GameLearningEngine.recordAction(this, gameType, selectedAction, decisionReason, digest)
                        val ok = performPathGesture(x1, y1, x2, y2, duration)
                        remember("action=$selectedAction; accepted=$ok; duration_ms=$duration")
                    }
                }
            }
            "hold" -> {
                if (stuckFrames >= STUCK_LIMIT) {
                    remember("fallback=wait; reason=screen_stuck")
                } else {
                    val x = normalizedCoordinate(decision, "x", -1f)
                    val y = normalizedCoordinate(decision, "y", -1f)
                    val duration = decision.optLong("duration_ms", 500L).coerceIn(100L, 1800L)
                    if (x < 0f || y < 0f) {
                        remember("fallback=wait; reason=invalid_hold_coordinates")
                    } else {
                        GameLearningEngine.recordAction(this, gameType, "hold", decisionReason, digest)
                        val ok = tap(x * resources.displayMetrics.widthPixels, y * resources.displayMetrics.heightPixels, duration)
                        remember("action=hold; accepted=$ok; duration_ms=$duration")
                    }
                }
            }
            else -> remember("action=wait; reason=${decision.optString("reason", "model_wait")}")
        }
    }

    private fun requestVisionDecision(frame: ByteArray, endpoint: String, token: String): JSONObject? {
        lastVisionFailureReason = "vision_request_failed"
        return try {
            val image = Base64.encodeToString(frame, Base64.NO_WRAP)
            val prompt = """
                You are a cautious game-screen assistant. Analyze this screenshot and user strategy:
                $strategy
                Game category: $gameType.
                Recent on-device experience (screen-change outcomes are heuristic only):
                ${GameLearningEngine.learningContext(this, gameType)}
                Stuck-frame count: $stuckFrames.
                Return ONLY one JSON object with this structure:
                {"scene":{"game_state":"playing|menu|paused|won|lost|loading|unknown","player":"brief description or unknown","enemies":[{"label":"...","x":0.0,"y":0.0}],"obstacles":[{"label":"...","x":0.0,"y":0.0}],"targets":[{"label":"...","x":0.0,"y":0.0}],"ui_buttons":[{"label":"...","x":0.0,"y":0.0}],"confidence":0.0},"action":"tap|hold|swipe|joystick|wait","x":0.0,"y":0.0,"x2":0.0,"y2":0.0,"duration_ms":250,"reason":"short explanation"}
                Scene coordinates must be normalized from 0.0 to 1.0 relative to screenshot dimensions. Use empty arrays and unknown when objects cannot be identified; never fabricate detections.
                Identify visible player, enemies, obstacles, objectives/targets, UI controls, and game state. Keep labels brief and list only clearly visible objects.
                All action x/y coordinates must be normalized from 0.0 to 1.0 relative to screenshot dimensions.
                tap: brief touch at x,y. hold: press at x,y for duration_ms (100-1800).
                swipe: drag from x,y to x2,y2 (80-1200 ms). joystick: drag a virtual stick from x,y to x2,y2 (80-900 ms).
                Use wait when uncertain, on menus/dialogs you cannot safely interpret, or when repeated actions made no progress.
                Never invent UI coordinates. Do not repeat the same action when the screen is unchanged.
            """.trimIndent()
            val payload = JSONObject()
                .put("model", BuildConfig.VISION_MODEL_NAME)
                .put("temperature", 0)
                .put("max_tokens", 550)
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
                if (!response.isSuccessful) {
                    lastVisionFailureReason = when (response.code) {
                        401, 403 -> "vision_auth_error_http_${response.code}"
                        404 -> "vision_endpoint_not_found_http_404"
                        429 -> "vision_rate_limited_http_429"
                        in 500..599 -> "vision_server_error_http_${response.code}"
                        else -> "vision_http_error_${response.code}"
                    }
                    remember("vision_request_failed; category=$lastVisionFailureReason")
                    return null
                }
                val body = response.body?.string()
                if (body.isNullOrBlank()) {
                    lastVisionFailureReason = "vision_empty_response"
                    remember("vision_request_failed; category=$lastVisionFailureReason")
                    return null
                }
                val content = try {
                    JSONObject(body).optJSONArray("choices")
                        ?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
                } catch (_: Exception) { null }
                if (content.isNullOrBlank()) {
                    lastVisionFailureReason = "vision_response_format_invalid"
                    remember("vision_request_failed; category=$lastVisionFailureReason")
                    return null
                }
                val cleaned = content.trim().removePrefix("```json").removePrefix("```")
                    .removeSuffix("```").trim()
                val parsed = try { JSONObject(cleaned) } catch (_: Exception) {
                    lastVisionFailureReason = "vision_json_invalid"
                    remember("vision_request_failed; category=$lastVisionFailureReason")
                    return null
                }
                if (parsed.optString("action") !in setOf("tap", "hold", "swipe", "joystick", "wait")) {
                    lastVisionFailureReason = "vision_action_invalid"
                    remember("vision_request_failed; category=$lastVisionFailureReason")
                    null
                } else {
                    lastVisionFailureReason = "none"
                    parsed
                }
            }
        } catch (_: java.net.SocketTimeoutException) {
            lastVisionFailureReason = "vision_timeout"
            remember("vision_request_failed; category=$lastVisionFailureReason")
            null
        } catch (_: java.net.UnknownHostException) {
            lastVisionFailureReason = "vision_dns_or_network_error"
            remember("vision_request_failed; category=$lastVisionFailureReason")
            null
        } catch (_: Exception) {
            lastVisionFailureReason = "vision_connection_or_request_error"
            remember("vision_request_failed; category=$lastVisionFailureReason")
            null
        }
    }
    private fun normalizedCoordinate(decision: JSONObject, key: String, fallback: Float): Float {
        val value = decision.optDouble(key, fallback.toDouble()).toFloat()
        return if (value.isFinite() && value in 0f..1f) value else fallback
    }

    /** Sends a bounded drag gesture using normalized screen coordinates. */
    private fun performPathGesture(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long): Boolean {
        if (!userEnabled || durationMs !in 80L..1200L) return false
        if (listOf(startX, startY, endX, endY).any { !it.isFinite() || it !in 0f..1f }) return false
        val metrics = resources.displayMetrics
        val path = Path().apply {
            moveTo(startX * metrics.widthPixels, startY * metrics.heightPixels)
            lineTo(endX * metrics.widthPixels, endY * metrics.heightPixels)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return dispatchGesture(gesture, null, null)
    }
    private fun remember(entry: String) {
        synchronized(history) {
            if (history.size >= HISTORY_LIMIT) history.removeFirst()
            history.addLast("${System.currentTimeMillis()}:$entry")
            AppDiagnosticLog.record(this@GameControlService, "ai: $entry")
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
        private const val MIN_SCENE_CONFIDENCE = 0.60f
        private const val HISTORY_LIMIT = 50
        @Volatile var instance: GameControlService? = null
    }
}

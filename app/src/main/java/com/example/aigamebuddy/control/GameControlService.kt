package com.example.aigamebuddy.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class GameControlService : AccessibilityService() {
    @Volatile private var userEnabled = false
    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() { userEnabled = false }
    fun setUserEnabled(enabled: Boolean) { userEnabled = enabled }

    fun tap(x: Float, y: Float, durationMs: Long = 80L): Boolean {
        if (!userEnabled || x < 0f || y < 0f || durationMs !in 1L..1000L) return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs)).build()
        return dispatchGesture(gesture, null, null)
    }
    override fun onDestroy() {
        userEnabled = false
        if (instance === this) instance = null
        super.onDestroy()
    }
    companion object { @Volatile var instance: GameControlService? = null }
}

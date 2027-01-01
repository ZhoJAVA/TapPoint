package com.example.transform.click

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.res.Configuration
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.example.transform.core.Prefs
import com.example.transform.core.ScreenMetrics

/**
 * Performs a configured batch of taps at one target's saved coordinate using
 * accessibility gesture injection. One tap on a numbered floating button runs that
 * target's batch. A batch ends by itself after its configured click count; pressing
 * that target's button while its batch runs stops the remaining clicks. Starting a
 * different target replaces the active batch. The service never reads screen content.
 */
class AutoClickAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAP_DURATION_MS = 20L
        private const val MAX_CONSECUTIVE_CANCELS = 5

        @Volatile
        private var instance: AutoClickAccessibilityService? = null

        fun isConnected(): Boolean = instance != null

        /** Real in-memory state of the click engine, not a possibly stale preference. */
        fun isActuallyRunning(): Boolean = instance?.running == true

        fun activeTargetId(): String? = instance?.let { if (it.running) it.targetId else null }

        fun isTargetRunning(targetId: String): Boolean {
            val service = instance ?: return false
            return service.running && service.targetId == targetId
        }

        /**
         * Starts a batch for the given target. Returns the new running state, or null
         * when the accessibility service is not connected.
         */
        fun startFromControl(targetId: String): Boolean? {
            val service = instance ?: return null
            return service.startBatch(targetId)
        }

        fun stopStatic() {
            instance?.stopAutoClick()
        }

        /** Stops an active batch if its target was deleted from the list. */
        fun stopIfTargetMissing(existingIds: Set<String>) {
            val service = instance ?: return
            if (service.running && service.targetId !in existingIds) {
                service.stopAutoClick()
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    private var running = false
    private var session = 0L
    private var targetId: String? = null
    private var tapsRemaining = 0
    private var sequenceIntervalMs = 100L
    private var consecutiveCancels = 0
    private var tapX = 0
    private var tapY = 0
    private var runWidth = 0
    private var runHeight = 0

    private val nextTap = Runnable { dispatchTap() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        // A fresh connection never resumes an old clicking session automatically.
        if (Prefs.isRunning(this)) {
            Prefs.setRunning(this, false)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No screen reading is required for this service.
    }

    override fun onInterrupt() {
        stopAutoClick()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!running) return
        // Rotating or changing the display size while a batch is in flight would move
        // the meaning of the saved absolute pixel coordinate, so stop immediately.
        val info = ScreenMetrics.info(this)
        if (info.width != runWidth || info.height != runHeight) {
            stopAutoClick()
        }
    }

    override fun onDestroy() {
        stopAutoClick()
        handler.removeCallbacksAndMessages(null)
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun startBatch(newTargetId: String): Boolean {
        if (running && targetId == newTargetId) return true
        // Starting another target replaces the active batch.
        if (running) stopAutoClick()
        if (Prefs.isRunning(this)) {
            Prefs.setRunning(this, false)
        }

        val target = Prefs.findTarget(this, newTargetId)
        if (target == null) {
            Toast.makeText(this, "点位不存在，请重新添加或选择", Toast.LENGTH_LONG).show()
            return false
        }

        val info = ScreenMetrics.info(this)
        if (target.x !in 0 until info.width || target.y !in 0 until info.height) {
            Toast.makeText(this, "点位超出当前屏幕，请重新调整点击位置", Toast.LENGTH_LONG).show()
            return false
        }
        if (target.screenWidth > 0 && target.screenHeight > 0 &&
            (target.screenWidth != info.width || target.screenHeight != info.height)
        ) {
            Toast.makeText(this, "屏幕方向或分辨率已变化，请重新调整该点位的点击位置", Toast.LENGTH_LONG).show()
            return false
        }

        // Snapshot the parameters so one batch always uses the settings it started with.
        tapsRemaining = target.count.coerceIn(Prefs.MIN_CLICK_COUNT, Prefs.MAX_CLICK_COUNT)
        sequenceIntervalMs = target.intervalMs
            .coerceIn(Prefs.MIN_INTERVAL_MS, Prefs.MAX_INTERVAL_MS).toLong()
        tapX = target.x
        tapY = target.y
        runWidth = info.width
        runHeight = info.height
        consecutiveCancels = 0
        targetId = newTargetId
        running = true
        session++
        Prefs.setRunning(this, true)
        handler.removeCallbacks(nextTap)
        handler.post(nextTap)
        return true
    }

    fun stopAutoClick() {
        handler.removeCallbacks(nextTap)
        val wasRunning = running
        running = false
        targetId = null
        session++
        if (wasRunning || Prefs.isRunning(this)) {
            Prefs.setRunning(this, false)
        }
    }

    private fun dispatchTap() {
        if (!running) return
        val mySession = session
        val duration = TAP_DURATION_MS

        // A tiny non-zero length keeps the stroke valid for a point tap on all OEM builds.
        val path = Path().apply {
            moveTo(tapX.toFloat(), tapY.toFloat())
            lineTo(tapX + 0.01f, tapY.toFloat())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
            .build()

        val callback = object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription) {
                if (!running || mySession != session) return
                consecutiveCancels = 0
                tapsRemaining--
                if (tapsRemaining <= 0) {
                    // The batch is complete: return to idle automatically.
                    stopAutoClick()
                    return
                }
                val delay = (sequenceIntervalMs - duration).coerceAtLeast(0L)
                handler.removeCallbacks(nextTap)
                handler.postDelayed(nextTap, delay)
            }

            override fun onCancelled(gestureDescription: GestureDescription) {
                if (!running || mySession != session) return
                // A real finger touch or system interruption can cancel a synthetic gesture.
                // Retry a few times, but never loop forever on a persistently blocked target.
                consecutiveCancels++
                if (consecutiveCancels > MAX_CONSECUTIVE_CANCELS) {
                    stopAutoClick()
                    return
                }
                val delay = (sequenceIntervalMs - duration).coerceAtLeast(50L)
                handler.removeCallbacks(nextTap)
                handler.postDelayed(nextTap, delay)
            }
        }

        val accepted = dispatchGesture(gesture, callback, handler)
        if (!accepted) {
            stopAutoClick()
        }
    }
}
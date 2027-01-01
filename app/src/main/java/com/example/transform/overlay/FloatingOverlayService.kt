package com.example.transform.overlay

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.example.transform.MainActivity
import com.example.transform.R
import com.example.transform.click.AutoClickAccessibilityService
import com.example.transform.core.Prefs
import com.example.transform.core.ScreenMetrics
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Foreground service that owns:
 *  - one draggable numbered button per configured target,
 *  - the full-screen pixel target editor, opened either from the app or by
 *    long-pressing a button on top of any other app.
 */
class FloatingOverlayService : Service() {

    companion object {
        const val ACTION_SHOW = "com.example.transform.action.SHOW_CONTROL"
        const val ACTION_EDIT_TARGET = "com.example.transform.action.EDIT_TARGET"
        const val ACTION_HIDE = "com.example.transform.action.HIDE_CONTROL"
        const val EXTRA_TARGET_ID = "com.example.transform.extra.TARGET_ID"

        private const val CHANNEL_ID = "tap_control"
        private const val NOTIFICATION_ID = 1001
        private const val BUBBLE_SIZE_DP = 64
        private const val LONG_PRESS_MS = 480L

        @Volatile
        var isRunning: Boolean = false
            private set

        fun show(context: Context) {
            sendStart(context, ACTION_SHOW, null)
        }

        fun editTarget(context: Context, targetId: String) {
            sendStart(context, ACTION_EDIT_TARGET, targetId)
        }

        fun hide(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java).setAction(ACTION_HIDE)
            context.startService(intent)
        }

        private fun sendStart(context: Context, action: String, targetId: String?) {
            val intent = Intent(context, FloatingOverlayService::class.java).setAction(action)
            if (targetId != null) {
                intent.putExtra(EXTRA_TARGET_ID, targetId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private data class BubbleEntry(
        val targetId: String,
        val view: BubbleView,
        val params: WindowManager.LayoutParams,
        val fallbackSize: Int,
    )

    private lateinit var wm: WindowManager
    private val bubbles = mutableMapOf<String, BubbleEntry>()

    private var targetRoot: FrameLayout? = null
    private var crosshair: TargetCrosshairView? = null
    private var panel: TargetEditorPanel? = null
    private var editing = false
    private var editingTargetId: String? = null
    private var bubbleEnabled = false
    private var sessionX = 0
    private var sessionY = 0
    private var foregroundStarted = false
    private var editorInsetLeft = 0
    private var editorInsetTop = 0
    private var editorInsetRight = 0
    private var editorInsetBottom = 0

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            Prefs.KEY_RUNNING -> updateBubbleVisuals()
            Prefs.KEY_TARGETS -> {
                if (!editing) {
                    val ids = Prefs.targets(this).map { it.id }.toSet()
                    AutoClickAccessibilityService.stopIfTargetMissing(ids)
                    if (bubbleEnabled && !syncBubbles()) {
                        stopOverlayService()
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        Prefs.prefs(this).registerOnSharedPreferenceChangeListener(prefListener)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW -> {
                ensureForeground()
                bubbleEnabled = true
                if (!editing) {
                    if (syncBubbles()) {
                        Prefs.setFloatingEnabled(this, true)
                    } else {
                        stopOverlayService()
                    }
                }
            }

            ACTION_EDIT_TARGET -> {
                ensureForeground()
                AutoClickAccessibilityService.stopStatic()
                if (!editing) {
                    val wasFloating = bubbleEnabled && bubbles.isNotEmpty() &&
                        Prefs.isFloatingEnabled(this)
                    bubbleEnabled = wasFloating
                    beginTargetEditor(intent.getStringExtra(EXTRA_TARGET_ID))
                }
            }

            ACTION_HIDE -> {
                stopOverlayService()
            }

            else -> {
                if (!bubbleEnabled && !editing) {
                    stopOverlayService()
                    return START_NOT_STICKY
                }
                ensureForeground()
                if (bubbleEnabled && !editing && !syncBubbles()) {
                    stopOverlayService()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val info = ScreenMetrics.info(this)
        bubbles.values.forEach { entry ->
            val size = entry.fallbackSize
            val minX = info.leftInset + dp(2)
            val maxX = (info.width - info.rightInset - size - dp(2)).coerceAtLeast(minX)
            val minY = info.topInset + dp(2)
            val maxY = (info.height - info.bottomInset - size - dp(2)).coerceAtLeast(minY)
            entry.params.x = clamp(entry.params.x, minX, maxX)
            entry.params.y = clamp(entry.params.y, minY, maxY)
            try {
                wm.updateViewLayout(entry.view, entry.params)
            } catch (_: Exception) {
            }
        }
        targetRoot?.post {
            targetRoot?.requestApplyInsets()
            applyEditorPanelLayout()
        }
    }

    override fun onDestroy() {
        AutoClickAccessibilityService.stopStatic()
        removeTargetOverlay()
        removeBubbles()
        Prefs.prefs(this).unregisterOnSharedPreferenceChangeListener(prefListener)
        Prefs.setFloatingEnabled(this, false)
        if (Prefs.isRunning(this)) {
            Prefs.setRunning(this, false)
        }
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        isRunning = false
        editing = false
        editingTargetId = null
        bubbleEnabled = false
        super.onDestroy()
    }

    private fun stopOverlayService() {
        AutoClickAccessibilityService.stopStatic()
        bubbleEnabled = false
        editing = false
        editingTargetId = null
        removeTargetOverlay()
        removeBubbles()
        Prefs.setFloatingEnabled(this, false)
        if (Prefs.isRunning(this)) {
            Prefs.setRunning(this, false)
        }
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "悬浮按钮",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "精准点击的悬浮控制与位置调整通知"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun ensureForeground() {
        if (foregroundStarted) return

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val hideIntent = Intent(this, FloatingOverlayService::class.java).setAction(ACTION_HIDE)
        val hideIntentPending = PendingIntent.getService(
            this,
            1,
            hideIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("精准点击")
            .setContentText("悬浮控制运行中：编号按钮或位置调整已开启")
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "关闭悬浮控制", hideIntentPending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundStarted = true
    }

    // ---------------------------------------------------------- floating buttons

    /** Create/update/remove numbered buttons so an entry exists for every target. */
    private fun syncBubbles(): Boolean {
        if (!bubbleEnabled || editing) return false
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先在应用中授予悬浮窗权限", Toast.LENGTH_LONG).show()
            return false
        }

        val targets = Prefs.targets(this)
        val ids = targets.map { it.id }.toSet()
        AutoClickAccessibilityService.stopIfTargetMissing(ids)

        val staleIds = bubbles.keys.filter { it !in ids }
        staleIds.forEach { id ->
            bubbles.remove(id)?.let { entry -> removeView(entry.view) }
        }

        val info = ScreenMetrics.info(this)
        val size = dp(BUBBLE_SIZE_DP)
        targets.forEachIndexed { index, target ->
            val displayLabel = target.label.ifBlank { (index + 1).toString() }
            val existing = bubbles[target.id]
            if (existing != null) {
                existing.view.setLabel(displayLabel)
            } else {
                val params = createBubbleParams(target.id, info, size)
                val view = BubbleView(this, displayLabel).apply {
                    setRunning(AutoClickAccessibilityService.isTargetRunning(target.id))
                }
                view.setOnTouchListener(makeBubbleTouchListener(target.id, view, params, size))
                try {
                    wm.addView(view, params)
                } catch (_: Exception) {
                    Toast.makeText(this, "无法显示悬浮按钮：请检查悬浮窗权限", Toast.LENGTH_LONG).show()
                    return false
                }
                bubbles[target.id] = BubbleEntry(target.id, view, params, size)
            }
        }
        updateBubbleVisuals()
        return true
    }

    private fun createBubbleParams(
        targetId: String,
        info: ScreenMetrics.Info,
        size: Int,
    ): WindowManager.LayoutParams {
        val params = WindowManager.LayoutParams(
            size,
            size,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        val minX = info.leftInset + dp(2)
        val maxX = (info.width - info.rightInset - size - dp(2)).coerceAtLeast(minX)
        val minY = info.topInset + dp(2)
        val maxY = (info.height - info.bottomInset - size - dp(2)).coerceAtLeast(minY)
        val saved = Prefs.bubblePosition(this@FloatingOverlayService, targetId)
        val occupied = bubbles.values.map { Point(it.params.x, it.params.y) }
        val position = saved ?: defaultBubblePosition(info, size, occupied)
        params.x = clamp(position.x, minX, maxX)
        params.y = clamp(position.y, minY, maxY)
        return params
    }

    /** Find a non-overlapping grid slot for a new button, scanning from the top-right. */
    private fun defaultBubblePosition(
        info: ScreenMetrics.Info,
        size: Int,
        occupied: List<Point>,
    ): Point {
        val gap = dp(8)
        val minX = info.leftInset + dp(4)
        val maxX = (info.width - info.rightInset - size - dp(4)).coerceAtLeast(minX)
        val minY = info.topInset + dp(4)
        val maxY = (info.height - info.bottomInset - size - dp(4)).coerceAtLeast(minY)
        var x = maxX
        while (x >= minX) {
            var y = minY
            while (y <= maxY) {
                val free = occupied.none { p ->
                    abs(p.x - x) < size + gap && abs(p.y - y) < size + gap
                }
                if (free) return Point(x, y)
                y += size + gap
            }
            x -= size + gap
        }
        val fallbackY = (minY + ((maxY - minY) * 0.32f).toInt()).coerceIn(minY, maxY)
        return Point(maxX, fallbackY)
    }

    private fun updateBubbleVisuals() {
        bubbles.values.toList().forEach { entry ->
            entry.view.post {
                entry.view.setRunning(AutoClickAccessibilityService.isTargetRunning(entry.targetId))
            }
        }
    }

    private fun makeBubbleTouchListener(
        targetId: String,
        view: View,
        params: WindowManager.LayoutParams,
        fallbackSize: Int,
    ): View.OnTouchListener {
        return object : View.OnTouchListener {
            private val touchSlop = resources.displayMetrics.density * 6f
            private var downRawX = 0f
            private var downRawY = 0f
            private var startX = 0
            private var startY = 0
            private var dragging = false
            private var stoppedOnDown = false
            private var longPressFired = false
            private var dragInfo: ScreenMetrics.Info? = null
            private var longPressRunnable: Runnable? = null

            private fun cancelLongPress(v: View) {
                longPressRunnable?.let { v.removeCallbacks(it) }
                longPressRunnable = null
            }

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startX = params.x
                        startY = params.y
                        dragging = false
                        longPressFired = false
                        // Only this target's own running batch is stopped on press.
                        // Pressing another numbered button can replace the active batch on release.
                        stoppedOnDown = AutoClickAccessibilityService.isTargetRunning(targetId)
                        if (stoppedOnDown) {
                            AutoClickAccessibilityService.stopStatic()
                            updateBubbleVisuals()
                        }
                        dragInfo = ScreenMetrics.info(this@FloatingOverlayService)
                        v.isPressed = true
                        val press = Runnable {
                            if (v.isAttachedToWindow && !dragging && !longPressFired) {
                                longPressFired = true
                                v.isPressed = false
                                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                beginTargetEditor(targetId)
                            }
                        }
                        longPressRunnable = press
                        v.postDelayed(press, LONG_PRESS_MS)
                        return true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val info = dragInfo ?: ScreenMetrics.info(this@FloatingOverlayService)
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                            dragging = true
                            cancelLongPress(v)
                        }
                        if (dragging) {
                            val size = v.width.takeIf { it > 0 } ?: fallbackSize
                            val minX = info.leftInset + dp(2)
                            val maxX = (info.width - info.rightInset - size - dp(2)).coerceAtLeast(minX)
                            val minY = info.topInset + dp(2)
                            val maxY = (info.height - info.bottomInset - size - dp(2)).coerceAtLeast(minY)
                            params.x = clamp(startX + dx.roundToInt(), minX, maxX)
                            params.y = clamp(startY + dy.roundToInt(), minY, maxY)
                            try {
                                wm.updateViewLayout(v, params)
                            } catch (_: Exception) {
                            }
                        }
                        return true
                    }

                    MotionEvent.ACTION_UP -> {
                        v.isPressed = false
                        cancelLongPress(v)
                        if (dragging) {
                            Prefs.setBubblePosition(this@FloatingOverlayService, targetId, params.x, params.y)
                        } else if (!stoppedOnDown && !longPressFired) {
                            handleBubbleTap(targetId)
                        }
                        dragging = false
                        stoppedOnDown = false
                        longPressFired = false
                        return true
                    }

                    MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        cancelLongPress(v)
                        if (dragging) {
                            Prefs.setBubblePosition(this@FloatingOverlayService, targetId, params.x, params.y)
                        }
                        dragging = false
                        stoppedOnDown = false
                        longPressFired = false
                        return true
                    }
                }
                return true
            }
        }
    }

    private fun handleBubbleTap(targetId: String) {
        val result = AutoClickAccessibilityService.startFromControl(targetId)
        if (result == null) {
            Toast.makeText(this, "请先在「精准点击」中开启无障碍服务", Toast.LENGTH_LONG).show()
        }
        updateBubbleVisuals()
    }

    private fun removeView(view: View) {
        try {
            wm.removeViewImmediate(view)
        } catch (_: Exception) {
        }
    }

    private fun removeBubbles() {
        bubbles.values.toList().forEach { entry -> removeView(entry.view) }
        bubbles.clear()
    }

    // ---------------------------------------------------------- target editor

    private fun beginTargetEditor(requestedId: String?) {
        if (editing) return
        val targets = Prefs.targets(this)
        val targetId = requestedId?.takeIf { id -> targets.any { it.id == id } }
            ?: targets.firstOrNull()?.id
            ?: return
        if (!showTargetEditor(targetId)) {
            if (bubbleEnabled) {
                if (syncBubbles()) {
                    Prefs.setFloatingEnabled(this, true)
                } else {
                    stopOverlayService()
                }
            } else {
                stopOverlayService()
            }
        }
    }

    private fun showTargetEditor(targetId: String): Boolean {
        if (editing) return false
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先在应用中授予悬浮窗权限", Toast.LENGTH_LONG).show()
            return false
        }
        val target = Prefs.findTarget(this, targetId)
        if (target == null) {
            Toast.makeText(this, "点位不存在，请重新选择", Toast.LENGTH_LONG).show()
            return false
        }

        AutoClickAccessibilityService.stopStatic()
        editing = true
        editingTargetId = targetId
        editorInsetLeft = 0
        editorInsetTop = 0
        editorInsetRight = 0
        editorInsetBottom = 0
        removeBubbles()

        val info = ScreenMetrics.info(this)
        sessionX = target.x.coerceIn(0, (info.width - 1).coerceAtLeast(0))
        sessionY = target.y.coerceIn(0, (info.height - 1).coerceAtLeast(0))

        val cross = TargetCrosshairView(this)
        val controls = TargetEditorPanel(this)
        cross.setTarget(sessionX, sessionY)

        val root = FrameLayout(this)
        root.addView(
            cross,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        val controlsParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply {
            leftMargin = dp(12)
            rightMargin = dp(12)
            bottomMargin = dp(14)
        }
        root.addView(controls, controlsParams)
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                editorInsetLeft = bars.left
                editorInsetTop = bars.top
                editorInsetRight = bars.right
                editorInsetBottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                editorInsetLeft = insets.systemWindowInsetLeft
                @Suppress("DEPRECATION")
                editorInsetTop = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                editorInsetRight = insets.systemWindowInsetRight
                @Suppress("DEPRECATION")
                editorInsetBottom = insets.systemWindowInsetBottom
            }
            applyEditorPanelLayout()
            insets
        }

        fun editorBounds(): Pair<Int, Int> {
            val w = cross.width.takeIf { it > 0 } ?: info.width
            val h = cross.height.takeIf { it > 0 } ?: info.height
            return w to h
        }

        fun refreshEditor() {
            val (w, h) = editorBounds()
            sessionX = sessionX.coerceIn(0, (w - 1).coerceAtLeast(0))
            sessionY = sessionY.coerceIn(0, (h - 1).coerceAtLeast(0))
            cross.setTarget(sessionX, sessionY)
            controls.render(sessionX, sessionY)
            applyEditorPanelLayout()
        }

        cross.onTargetPicked = { rawX, rawY ->
            val (w, h) = editorBounds()
            sessionX = rawX.coerceIn(0, (w - 1).coerceAtLeast(0))
            sessionY = rawY.coerceIn(0, (h - 1).coerceAtLeast(0))
            refreshEditor()
        }
        controls.onMove = { dx, dy ->
            sessionX += dx
            sessionY += dy
            refreshEditor()
        }
        controls.onCenter = {
            val (w, h) = editorBounds()
            sessionX = w / 2
            sessionY = h / 2
            refreshEditor()
        }
        controls.onCancel = { closeTargetEditor(save = false) }
        controls.onConfirm = { closeTargetEditor(save = true) }

        cross.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                refreshEditor()
            }
        }
        controls.render(sessionX, sessionY)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            wm.addView(root, params)
        } catch (_: Exception) {
            editing = false
            editingTargetId = null
            Toast.makeText(this, "无法显示位置调整界面", Toast.LENGTH_LONG).show()
            return false
        }
        targetRoot = root
        crosshair = cross
        panel = controls
        root.post {
            root.requestApplyInsets()
            applyEditorPanelLayout()
        }
        return true
    }

    /**
     * Portrait: dock the panel at the bottom (full width).
     * Landscape: dock it as a side column on the side opposite the target so the
     * crosshair and the object underneath it stay visible while adjusting.
     */
    private fun applyEditorPanelLayout() {
        val controls = panel ?: return
        val cross = crosshair ?: return
        var w = cross.width
        var h = cross.height
        if (w <= 0 || h <= 0) {
            val info = ScreenMetrics.info(this)
            w = info.width
            h = info.height
        }
        val landscape = w > h
        controls.setSideMode(landscape)

        val desired = if (landscape) {
            val dockRight = sessionX < w / 2
            val availableWidth = (w - editorInsetLeft - editorInsetRight - dp(24))
                .coerceAtLeast(dp(200))
            val panelWidth = dp(300).coerceAtMost(availableWidth)
            FrameLayout.LayoutParams(
                panelWidth,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or (if (dockRight) Gravity.END else Gravity.START),
            ).apply {
                leftMargin = if (dockRight) 0 else editorInsetLeft + dp(12)
                rightMargin = if (dockRight) editorInsetRight + dp(12) else 0
                topMargin = editorInsetTop + dp(4)
                bottomMargin = editorInsetBottom + dp(4)
            }
        } else {
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply {
                leftMargin = dp(12) + editorInsetLeft
                rightMargin = dp(12) + editorInsetRight
                bottomMargin = dp(12) + editorInsetBottom
            }
        }

        val existing = controls.layoutParams as? FrameLayout.LayoutParams
        val changed = existing == null ||
            existing.width != desired.width ||
            existing.height != desired.height ||
            existing.gravity != desired.gravity ||
            existing.leftMargin != desired.leftMargin ||
            existing.rightMargin != desired.rightMargin ||
            existing.topMargin != desired.topMargin ||
            existing.bottomMargin != desired.bottomMargin
        if (changed) {
            controls.layoutParams = desired
        }
    }

    private fun closeTargetEditor(save: Boolean) {
        if (!editing) return
        val editingId = editingTargetId
        if (save && editingId != null) {
            val view = crosshair
            val info = ScreenMetrics.info(this)
            val w = view?.width?.takeIf { it > 0 } ?: info.width
            val h = view?.height?.takeIf { it > 0 } ?: info.height
            sessionX = sessionX.coerceIn(0, (w - 1).coerceAtLeast(0))
            sessionY = sessionY.coerceIn(0, (h - 1).coerceAtLeast(0))
            Prefs.setTargetPosition(this, editingId, sessionX, sessionY)
        }
        editing = false
        editingTargetId = null
        removeTargetOverlay()
        if (bubbleEnabled) {
            if (syncBubbles()) {
                Prefs.setFloatingEnabled(this, true)
            } else {
                stopOverlayService()
            }
        } else {
            // Opened just for positioning; do not leave buttons or the service behind.
            stopOverlayService()
        }
    }

    private fun removeTargetOverlay() {
        val root = targetRoot ?: return
        targetRoot = null
        crosshair = null
        panel = null
        root.setOnApplyWindowInsetsListener(null)
        removeView(root)
    }

    // ---------------------------------------------------------------- utils

    @Suppress("DEPRECATION")
    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun clamp(value: Int, min: Int, max: Int): Int =
        if (max <= min) min else value.coerceIn(min, max)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}

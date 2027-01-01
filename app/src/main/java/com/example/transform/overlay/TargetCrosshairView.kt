package com.example.transform.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

/**
 * Full-screen touch layer used while positioning the tap target.
 * Coordinates are stored and reported in raw screen pixels.
 */
class TargetCrosshairView(context: Context) : View(context) {

    var onTargetPicked: ((Int, Int) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private var targetX = 0
    private var targetY = 0

    private val scrimPaint = Paint().apply {
        color = Color.argb(82, 4, 14, 11)
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = Color.argb(120, 255, 209, 102)
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(5f)
        color = Color.argb(150, 0, 0, 0)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = Color.WHITE
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
        color = Color.parseColor("#FFD166")
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFD166")
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = Color.WHITE
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(230, 15, 22, 19)
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD166")
        textSize = sp(11.5f)
        typeface = android.graphics.Typeface.MONOSPACE
    }

    init {
        isClickable = true
        contentDescription = "点击位置调整层"
    }

    fun setTarget(x: Int, y: Int) {
        targetX = x
        targetY = y
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
        if (width <= 0 || height <= 0) return

        val location = IntArray(2)
        getLocationOnScreen(location)
        val cx = targetX - location[0].toFloat()
        val cy = targetY - location[1].toFloat()

        canvas.drawLine(0f, cy, width.toFloat(), cy, guidePaint)
        canvas.drawLine(cx, 0f, cx, height.toFloat(), guidePaint)

        val radius = dp(22f)
        canvas.drawCircle(cx, cy, radius + dp(1f), haloPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.drawCircle(cx, cy, dp(8f), accentPaint)
        canvas.drawCircle(cx, cy, dp(2.8f), dotPaint)

        val tickStart = radius + dp(5f)
        val tickEnd = radius + dp(14f)
        canvas.drawLine(cx, cy - tickStart, cx, cy - tickEnd, tickPaint)
        canvas.drawLine(cx, cy + tickStart, cx, cy + tickEnd, tickPaint)
        canvas.drawLine(cx - tickStart, cy, cx - tickEnd, cy, tickPaint)
        canvas.drawLine(cx + tickStart, cy, cx + tickEnd, cy, tickPaint)

        val label = "X $targetX  Y $targetY"
        val textWidth = badgeTextPaint.measureText(label)
        val padH = dp(7f)
        val badgeWidth = textWidth + padH * 2f
        val badgeHeight = dp(21f)
        var bx = cx + dp(18f)
        if (bx + badgeWidth > width - dp(4f)) {
            bx = cx - dp(18f) - badgeWidth
        }
        if (bx < dp(4f)) bx = dp(4f)
        var by = cy - dp(34f) - badgeHeight
        if (by < dp(4f)) by = cy + dp(18f)
        canvas.drawRoundRect(bx, by, bx + badgeWidth, by + badgeHeight, dp(7f), dp(7f), badgeBgPaint)
        val baseline = by + badgeHeight / 2f - (badgeTextPaint.ascent() + badgeTextPaint.descent()) / 2f
        canvas.drawText(label, bx + padH, baseline, badgeTextPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                onTargetPicked?.invoke(event.rawX.roundToInt(), event.rawY.roundToInt())
                return true
            }
            MotionEvent.ACTION_UP -> {
                performClick()
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun dp(value: Float): Float = value * density
    private fun sp(value: Float): Float = value * scaledDensity
}

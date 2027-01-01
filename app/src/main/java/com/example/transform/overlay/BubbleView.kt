package com.example.transform.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator

class BubbleView(context: Context, initialLabel: String = "1") : View(context) {

    private val density = resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private var label = initialLabel
    private var running = false
    private var pulse = 0f

    private val pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100L
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.RESTART
        interpolator = LinearInterpolator()
        addUpdateListener { animation ->
            pulse = animation.animatedValue as Float
            invalidate()
        }
    }

    fun setLabel(value: String) {
        if (label == value) return
        label = value
        invalidate()
    }

    fun setRunning(value: Boolean) {
        if (running == value) return
        running = value
        pulse = 0f
        if (running) {
            if (isAttachedToWindow) pulseAnimator.start()
        } else {
            pulseAnimator.cancel()
        }
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (running && !pulseAnimator.isStarted) {
            pulseAnimator.start()
        }
    }

    override fun onDetachedFromWindow() {
        pulseAnimator.cancel()
        pulse = 0f
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = width / 2f - dp(9f)

        if (running) {
            ringPaint.strokeWidth = dp(2f)
            ringPaint.color = Color.argb(
                ((1f - pulse) * 130f).toInt().coerceIn(0, 255),
                255,
                92,
                92,
            )
            canvas.drawCircle(cx, cy, radius + dp(3f) + dp(5f) * pulse, ringPaint)
        }

        ringPaint.strokeWidth = dp(2f)
        ringPaint.color = Color.argb(72, 255, 255, 255)
        canvas.drawCircle(cx, cy, radius + dp(1.5f), ringPaint)

        val topColor = if (running) Color.parseColor("#F06868") else Color.parseColor("#35A88F")
        val bottomColor = if (running) Color.parseColor("#C33838") else Color.parseColor("#145E50")
        fillPaint.shader = LinearGradient(
            cx, cy - radius, cx, cy + radius,
            topColor, bottomColor, Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, radius, fillPaint)
        fillPaint.shader = null

        val text = if (label.isEmpty()) "1" else label
        val textLength = text.codePointCount(0, text.length)
        labelPaint.textSize = width * if (textLength >= 3) 0.20f else 0.24f
        val measured = labelPaint.measureText(text)
        val maxTextWidth = radius * 1.75f
        if (measured > maxTextWidth && measured > 0f) {
            labelPaint.textSize = (labelPaint.textSize * maxTextWidth / measured)
                .coerceAtLeast(width * 0.11f)
        }
        val baseline = cy - (labelPaint.ascent() + labelPaint.descent()) / 2f
        canvas.drawText(text, cx, baseline, labelPaint)
    }

    private fun dp(value: Float): Float = value * density
}

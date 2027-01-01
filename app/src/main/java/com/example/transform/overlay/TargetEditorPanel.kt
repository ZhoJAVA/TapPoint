package com.example.transform.overlay

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Bottom control panel shown above the target crosshair overlay.
 */
class TargetEditorPanel(context: Context) : LinearLayout(context) {

    var onMove: ((Int, Int) -> Unit)? = null
    var onCenter: (() -> Unit)? = null
    var onConfirm: (() -> Unit)? = null
    var onCancel: (() -> Unit)? = null

    private val coordsText = TextView(context)
    private val centerLabel = TextView(context)
    private val stepOneButton = TextView(context)
    private val stepTenButton = TextView(context)
    private val hintView = TextView(context)
    private val repeatBindings = mutableListOf<Pair<View, Runnable>>()
    private var selectedStep = 1
    private var sideMode = false

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        isFocusable = true
        background = rounded(color("#F21B2420"), 24)
        setPadding(dp(16), dp(13), dp(16), dp(13))
        elevation = dp(10).toFloat()

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "调整点击位置"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
        }
        coordsText.apply {
            setTextColor(color("#FFD166"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.END
        }
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(coordsText, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        hintView.apply {
            text = "点击或拖动屏幕定位，也可用方向键逐像素微调。"
            setTextColor(color("#A8B9B2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        addView(
            hintView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
                bottomMargin = dp(8)
            },
        )

        val stepRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val stepLabel = TextView(context).apply {
            text = "步进"
            setTextColor(color("#A8B9B2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        stepRow.addView(stepLabel)

        configurePill(stepOneButton, "1 px", true)
        configurePill(stepTenButton, "10 px", false)
        stepOneButton.setOnClickListener { selectStep(1) }
        stepTenButton.setOnClickListener { selectStep(10) }
        stepRow.addView(
            stepOneButton,
            LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)).apply { marginStart = dp(8) },
        )
        stepRow.addView(
            stepTenButton,
            LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)).apply { marginStart = dp(6) },
        )
        stepRow.addView(
            View(context),
            LayoutParams(0, 1, 1f),
        )
        val centerButton = TextView(context)
        configurePill(centerButton, "居中", false)
        centerButton.setOnClickListener { onCenter?.invoke() }
        stepRow.addView(
            centerButton,
            LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)),
        )
        addView(
            stepRow,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(4)
            },
        )

        val dpad = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val up = makeArrow("▲")
        val down = makeArrow("▼")
        val left = makeArrow("◀")
        val right = makeArrow("▶")
        centerLabel.apply {
            text = "1px"
            gravity = Gravity.CENTER
            setTextColor(color("#FFD166"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val middleRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        middleRow.addView(left, LayoutParams(dp(44), dp(44)))
        middleRow.addView(centerLabel, LayoutParams(dp(62), dp(44)))
        middleRow.addView(right, LayoutParams(dp(44), dp(44)))
        dpad.addView(up, LayoutParams(dp(44), dp(44)))
        dpad.addView(
            middleRow,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            },
        )
        dpad.addView(down, LayoutParams(dp(44), dp(44)))

        bindRepeat(up) { onMove?.invoke(0, -selectedStep) }
        bindRepeat(down) { onMove?.invoke(0, selectedStep) }
        bindRepeat(left) { onMove?.invoke(-selectedStep, 0) }
        bindRepeat(right) { onMove?.invoke(selectedStep, 0) }

        addView(
            dpad,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
                bottomMargin = dp(2)
            },
        )

        val actions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val cancel = makeAction("取消", "#2B3733", "#E8EFEA", false)
        val confirm = makeAction("完成", "#2E8B75", "#FFFFFF", true)
        cancel.setOnClickListener { onCancel?.invoke() }
        confirm.setOnClickListener { onConfirm?.invoke() }
        actions.addView(cancel, LayoutParams(0, dp(44), 1f))
        actions.addView(
            confirm,
            LayoutParams(0, dp(44), 1f).apply { marginStart = dp(10) },
        )
        addView(
            actions,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(9)
            },
        )
    }

    fun render(x: Int, y: Int) {
        coordsText.text = "X $x  Y $y px"
        centerLabel.text = "${selectedStep}px"
    }

    /**
     * Docked side-panel mode for landscape: hide the hint and trim vertical padding
     * so the panel fits beside the crosshair without covering the target.
     */
    fun setSideMode(enabled: Boolean) {
        if (sideMode == enabled) return
        sideMode = enabled
        hintView.visibility = if (enabled) View.GONE else View.VISIBLE
        setPadding(dp(16), dp(if (enabled) 9 else 13), dp(16), dp(if (enabled) 9 else 13))
    }

    private fun selectStep(step: Int) {
        if (selectedStep == step) return
        selectedStep = step
        configurePill(stepOneButton, "1 px", step == 1)
        configurePill(stepTenButton, "10 px", step == 10)
        centerLabel.text = "${step}px"
    }

    private fun configurePill(view: TextView, label: String, selected: Boolean) {
        view.text = label
        view.gravity = Gravity.CENTER
        view.setPadding(dp(13), 0, dp(13), 0)
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        view.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        view.setTextColor(if (selected) Color.WHITE else color("#B8C9C2"))
        view.isClickable = true
        view.isFocusable = true
        view.background = ripple(rounded(if (selected) color("#2E8B75") else color("#27352F"), 12))
    }

    private fun makeArrow(glyph: String): TextView = TextView(context).apply {
        text = glyph
        gravity = Gravity.CENTER
        setTextColor(color("#F5F2E9"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
        typeface = Typeface.DEFAULT_BOLD
        isClickable = true
        isFocusable = true
        background = ripple(rounded(color("#2B3A34"), 13))
    }

    private fun makeAction(label: String, fill: String, textColor: String, primary: Boolean): TextView {
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(color(textColor))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = if (primary) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            isClickable = true
            isFocusable = true
            background = ripple(rounded(color(fill), 14))
        }
    }

    private fun bindRepeat(view: View, action: () -> Unit) {
        val repeat = object : Runnable {
            override fun run() {
                action()
                view.postDelayed(this, 55L)
            }
        }
        repeatBindings.add(view to repeat)
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    action()
                    v.postDelayed(repeat, 380L)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    v.removeCallbacks(repeat)
                }
            }
            true
        }
    }

    override fun onDetachedFromWindow() {
        repeatBindings.forEach { (view, runnable) -> view.removeCallbacks(runnable) }
        super.onDetachedFromWindow()
    }

    /** Blank areas, labels and gaps in the panel must not leak touches to the crosshair. */
    override fun onTouchEvent(event: MotionEvent): Boolean = true

    private fun rounded(fill: Int, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
        }
    }

    private fun ripple(content: Drawable, rippleColor: Int = 0x33FFFFFF): Drawable {
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, null)
    }

    private fun color(hex: String): Int = Color.parseColor(hex)
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}

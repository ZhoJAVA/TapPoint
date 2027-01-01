package com.example.transform.core

import android.content.Context
import android.graphics.Point
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowInsets
import android.view.WindowManager

object ScreenMetrics {
    data class Info(
        val width: Int,
        val height: Int,
        val leftInset: Int = 0,
        val topInset: Int = 0,
        val rightInset: Int = 0,
        val bottomInset: Int = 0,
    ) {
        val usableWidth: Int get() = width - leftInset - rightInset
        val usableHeight: Int get() = height - topInset - bottomInset

        fun center(): Point = Point(width / 2, height / 2)
    }

    fun info(context: Context): Info {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            val insets = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            Info(
                width = bounds.width(),
                height = bounds.height(),
                leftInset = insets.left,
                topInset = insets.top,
                rightInset = insets.right,
                bottomInset = insets.bottom,
            )
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Info(
                width = dm.widthPixels,
                height = dm.heightPixels,
                topInset = systemDimen(context, "status_bar_height"),
                bottomInset = systemDimen(context, "navigation_bar_height"),
            )
        }
    }

    private fun systemDimen(context: Context, name: String): Int {
        val id = context.resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }
}

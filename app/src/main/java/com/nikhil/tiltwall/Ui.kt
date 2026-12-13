package com.nikhil.tiltwall

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/** The few styled pieces the app's screen is built from. */
object Ui {
    const val ACCENT = 0xFF8FA8FF.toInt()
    const val PANEL = 0xF2121319.toInt()
    const val CHIP = 0xFF262833.toInt()
    const val MUTED = 0xFFA4A8B8.toInt()

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun shape(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    fun chip(c: Context, label: String, selected: Boolean, action: () -> Unit) = TextView(c).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(if (selected) 0xFF10121A.toInt() else Color.WHITE)
        setPadding(dp(c, 16), dp(c, 9), dp(c, 16), dp(c, 9))
        background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF),
            shape(if (selected) ACCENT else CHIP, dp(c, 22).toFloat()), null)
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, dp(c, 4), dp(c, 8), dp(c, 4)) }
        setOnClickListener { action() }
    }

    fun note(c: Context, value: String) = TextView(c).apply {
        text = value
        textSize = 12f
        setTextColor(MUTED)
        setPadding(0, dp(c, 6), 0, dp(c, 4))
    }

    fun row(c: Context, items: List<View>) = HorizontalScrollView(c).apply {
        isHorizontalScrollBarEnabled = false
        val line = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        items.forEach { line.addView(it) }
        addView(line)
    }

    fun rounded(view: View, radius: Float) {
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) = outline.setRoundRect(0, 0, v.width, v.height, radius)
        }
        view.clipToOutline = true
    }

    /** A labelled slider over 0..1. */
    fun slider(c: Context, label: String, at: Float, action: (Float) -> Unit) = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(note(c, label), LinearLayout.LayoutParams(dp(c, 64), -2))
        addView(SeekBar(c).apply {
            max = 1000
            progress = (at.coerceIn(0f, 1f) * 1000).toInt()
            progressTintList = ColorStateList.valueOf(ACCENT)
            thumbTintList = ColorStateList.valueOf(ACCENT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) action(p / 1000f)
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }, LinearLayout.LayoutParams(0, dp(c, 36), 1f))
    }
}

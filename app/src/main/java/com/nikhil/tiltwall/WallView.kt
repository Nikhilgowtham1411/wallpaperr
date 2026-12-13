package com.nikhil.tiltwall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.view.View
import kotlin.math.abs

/** The lock screen picture, used by both the editor and the lock screen so they match. */
class WallView(context: Context, val store: Store) : View(context) {
    private val renderer = Renderer(context, store)
    private var progress = 0f
    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = invalidate()
    }

    fun tilt(step: Int, value: Float) {
        if (step != 0) {
            // The photo that was blending in is now fully shown.
            store.step(step)
            progress = 0f
            invalidate()
        } else if (abs(value - progress) > 0.01f || (value == 0f && progress != 0f)) {
            progress = value
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) = renderer.draw(canvas, width, height, progress)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        context.registerReceiver(tick, IntentFilter(Intent.ACTION_TIME_TICK))
    }

    override fun onDetachedFromWindow() {
        context.unregisterReceiver(tick)
        super.onDetachedFromWindow()
    }
}

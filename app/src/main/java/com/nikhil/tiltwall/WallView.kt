package com.nikhil.tiltwall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.View

/** Live preview of the lock picture inside the app. */
class WallView(context: Context, val store: Store) : View(context) {
    val renderer = Renderer(context, store)
    private val change = PhotoChange(store) { invalidate() }
    var showHome = false
    var showClockGuide = false
    var showExtras = false
    val extras = LockExtras(context, store, demo = true)
    private val guide = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = invalidate()
    }

    fun step(delta: Int) = change.step(delta)
    fun tilt(step: Int, progress: Float) = change.tilt(step, progress)
    fun stopChange() = change.stop()

    override fun onDraw(canvas: Canvas) {
        if (showHome) return renderer.drawHome(canvas, width, height)
        change.draw(renderer, canvas, width, height)
        if (showClockGuide) drawGuide(canvas)
        // A video on show redraws itself at its own pace.
        val delay = renderer.playDelay()
        if (delay > 0) postInvalidateDelayed(delay)
        if (showExtras) {
            extras.draw(canvas, width, height)
            if (extras.animating()) postInvalidateOnAnimation()
        }
    }

    /** Marks roughly where most phones draw their own lock clock, so ours can be kept clear of it. */
    private fun drawGuide(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        guide.color = 0xAAFFFFFF.toInt()
        guide.style = Paint.Style.STROKE
        guide.strokeWidth = w * 0.004f
        guide.pathEffect = DashPathEffect(floatArrayOf(w * 0.02f, w * 0.015f), 0f)
        canvas.drawRoundRect(w * 0.08f, h * 0.07f, w * 0.92f, h * 0.22f, w * 0.03f, w * 0.03f, guide)
        guide.style = Paint.Style.FILL
        guide.pathEffect = null
        guide.textAlign = Paint.Align.CENTER
        guide.textSize = w * 0.032f
        canvas.drawText("phone clock ikkada vastundi", w / 2, h * 0.095f, guide)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        context.registerReceiver(tick, IntentFilter(Intent.ACTION_TIME_TICK))
    }

    override fun onDetachedFromWindow() {
        change.stop()
        context.unregisterReceiver(tick)
        super.onDetachedFromWindow()
    }
}

package com.nikhil.tiltwall

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.view.View

/** The wallpaper as a View, for the preview and the lock screen. */
open class WallView(context: Context, val store: Store) : View(context) {
    private val renderer = Renderer(context, store)
    private var previous: String? = null
    private var fade = 1f
    private var animator: ValueAnimator? = null
    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = invalidate()
    }

    fun step(delta: Int) {
        val before = store.ids.getOrNull(store.current) ?: return
        store.step(delta)
        if (store.ids.getOrNull(store.current) == before) return
        previous = before
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280
            addUpdateListener { fade = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) = renderer.draw(canvas, width, height, previous, fade)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        context.registerReceiver(tick, IntentFilter(Intent.ACTION_TIME_TICK))
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        context.unregisterReceiver(tick)
        super.onDetachedFromWindow()
    }
}

package com.nikhil.tiltwall

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.view.animation.PathInterpolator

/** Runs the animated change from one photo to the next; always plays through to the end. */
class PhotoChange(private val store: Store, private val redraw: () -> Unit) {
    private var from: String? = null
    private var t = 1f
    private var direction = 1
    private var animator: ValueAnimator? = null

    fun step(delta: Int) {
        val before = store.ids.getOrNull(store.current) ?: return
        store.step(delta)
        if (store.ids.getOrNull(store.current) == before) return
        animator?.cancel()
        from = before
        direction = delta
        t = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            interpolator = PathInterpolator(0.25f, 0.1f, 0.2f, 1f)
            addUpdateListener { t = it.animatedValue as Float; redraw() }
            start()
        }
    }

    fun stop() {
        animator?.cancel()
        from = null
        t = 1f
    }

    fun draw(renderer: Renderer, canvas: Canvas, w: Int, h: Int) = renderer.draw(canvas, w, h, from, t, direction)
}

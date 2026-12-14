package com.nikhil.tiltwall

import android.graphics.Canvas
import android.view.Choreographer
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What is on screen between two photos. [shown] is how far towards the next (+) or previous (-)
 * photo the picture is. It is pulled towards the tilt by a critically damped spring, so it starts
 * and stops gently whatever the sensor does.
 */
class PhotoChange(private val store: Store, private val redraw: () -> Unit) {
    private var shown = 0f
    private var speed = 0f
    private var target = 0f
    private var last = 0L
    private var scheduled = false

    private val frame = Choreographer.FrameCallback { now ->
        scheduled = false
        var left = if (last == 0L) 0.016f else min((now - last) / 1e9f, 0.05f)
        last = now
        while (left > 0f) {
            val dt = min(left, 0.008f)
            speed += (STIFFNESS * (target - shown) - 2 * sqrt(STIFFNESS) * speed) * dt
            shown += speed * dt
            left -= dt
        }
        if (abs(target - shown) < 0.003f && abs(speed) < 0.05f) {
            shown = target; speed = 0f; last = 0L
        } else schedule()
        redraw()
    }

    private fun schedule() {
        if (!scheduled) {
            scheduled = true
            Choreographer.getInstance().postFrameCallback(frame)
        }
    }

    /** A reading from the tilt sensor. */
    fun tilt(step: Int, progress: Float) {
        if (step != 0) commit(step)
        // A hand is never perfectly still. Ignoring the tremor lets the screen rest instead of redrawing.
        if (step == 0 && abs(progress - target) < TREMOR && !(progress == 0f && target != 0f)) return
        target = progress
        if (abs(target - shown) >= 0.003f) schedule()
    }

    /** A change asked for by hand, played as one smooth move. */
    fun step(delta: Int) {
        commit(delta)
        target = 0f
        schedule()
    }

    private fun commit(delta: Int) {
        val before = store.current
        store.step(delta)
        // Seen from the new photo, the same picture is one whole step back, so nothing jumps.
        if (store.current != before) shown = (shown - delta).coerceIn(-1f, 1f)
    }

    fun stop() {
        if (scheduled) Choreographer.getInstance().removeFrameCallback(frame)
        scheduled = false
        shown = 0f; target = 0f; speed = 0f; last = 0L
    }

    fun draw(renderer: Renderer, canvas: Canvas, w: Int, h: Int) = renderer.draw(canvas, w, h, shown)

    private companion object {
        const val STIFFNESS = 140f
        const val TREMOR = 0.025f
    }
}

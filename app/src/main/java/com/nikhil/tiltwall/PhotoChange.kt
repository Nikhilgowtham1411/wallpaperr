package com.nikhil.tiltwall

import android.graphics.Canvas
import android.view.Choreographer
import kotlin.math.abs

/**
 * What is on screen between two photos. [shown] is how far towards the next (+) or previous (-)
 * photo the picture is, and it eases towards the tilt every frame so it moves smoothly.
 */
class PhotoChange(private val store: Store, private val redraw: () -> Unit) {
    private var shown = 0f
    private var target = 0f
    private var scheduled = false

    private val frame = Choreographer.FrameCallback {
        scheduled = false
        shown += (target - shown) * 0.22f
        if (abs(target - shown) < 0.004f) shown = target else schedule()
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
        target = progress
        if (abs(target - shown) >= 0.004f) schedule()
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
        shown = 0f
        target = 0f
    }

    fun draw(renderer: Renderer, canvas: Canvas, w: Int, h: Int) = renderer.draw(canvas, w, h, shown)
}

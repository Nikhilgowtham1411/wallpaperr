package com.nikhil.tiltwall

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * The lock picture drawn straight to its own surface. Ordinary views are not redrawn while the
 * display is off; a surface is, so the picture is already there on the first frame of waking.
 */
class LockSurface(context: Context, store: Store) : SurfaceView(context), SurfaceHolder.Callback {
    private val renderer = Renderer(context, store)
    private val change = PhotoChange(store) { draw() }
    private val extras = LockExtras(context, store)
    private val frame = android.view.Choreographer.FrameCallback { nextFrame() }
    private var ready = false
    private var scheduled = false

    init {
        setZOrderOnTop(true)
        holder.addCallback(this)
    }

    fun tilt(step: Int, progress: Float) = change.tilt(step, progress)

    /** Battery or plug state changed, or the screen woke: redraw, and play the charging animation. */
    fun charge() {
        extras.pulse()
        draw()
    }

    private fun nextFrame() {
        scheduled = false
        if (ready) draw()
    }

    /** True when a tap landed on the button that clears all notifications. */
    fun tappedClear(x: Float, y: Float) = extras.hitsClear(x, y)

    private var playing = false
    private val loop = object : Runnable {
        override fun run() {
            if (!playing || !ready) return
            draw()
            val delay = renderer.playDelay()
            if (delay > 0) postDelayed(this, delay) else playing = false
        }
    }

    /** Plays a video while the screen is on; a photo needs no loop. Always stopped when the screen goes off. */
    fun play(on: Boolean) {
        removeCallbacks(loop)
        playing = on && renderer.playDelay() > 0
        if (playing) post(loop)
    }

    fun settle() {
        change.stop()
        draw()
    }

    fun draw() {
        if (!ready) return
        val canvas = try { holder.lockHardwareCanvas() } catch (e: Exception) { null } ?: return
        try {
            change.draw(renderer, canvas, canvas.width, canvas.height)
            extras.draw(canvas, canvas.width, canvas.height)
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
        // Only the few seconds of the animation redraw by themselves.
        if (extras.animating() && !scheduled) {
            scheduled = true
            android.view.Choreographer.getInstance().postFrameCallback(frame)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        ready = true
        draw()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = draw()

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        ready = false
        removeCallbacks(loop)
        android.view.Choreographer.getInstance().removeFrameCallback(frame)
        scheduled = false
        change.stop()
    }
}

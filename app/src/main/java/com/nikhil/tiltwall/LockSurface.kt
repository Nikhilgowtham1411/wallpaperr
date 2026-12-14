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
    private var ready = false

    init {
        setZOrderOnTop(true)
        holder.addCallback(this)
    }

    fun tilt(step: Int, progress: Float) = change.tilt(step, progress)

    fun settle() {
        change.stop()
        draw()
    }

    fun draw() {
        if (!ready) return
        val canvas = try { holder.lockHardwareCanvas() } catch (e: Exception) { null } ?: return
        try {
            change.draw(renderer, canvas, canvas.width, canvas.height)
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        ready = true
        draw()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = draw()

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        ready = false
        change.stop()
    }
}

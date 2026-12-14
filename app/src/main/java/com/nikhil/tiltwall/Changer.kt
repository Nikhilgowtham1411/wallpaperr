package com.nikhil.tiltwall

import android.content.Context
import android.os.Handler
import android.os.Looper

/** Feeds tilt readings to the picture while it is on screen. */
class Changer(context: Context, private val store: Store, private val tilt: (Int, Float) -> Unit) {
    private val diag = LockDiag(context)
    private val handler = Handler(Looper.getMainLooper())
    private val sensor = TiltSensor(context) { step, progress ->
        if (step != 0) diag.tilted()
        tilt(step, progress)
    }
    private var running = false
    private val check = Runnable { if (sensor.alive) diag.mark("sensor") }

    fun start() {
        if (running) return
        running = true
        sensor.start(store.threshold, store.bothNext)
        handler.postDelayed(check, 1000)
    }

    fun stop() {
        running = false
        sensor.stop()
        handler.removeCallbacks(check)
    }
}

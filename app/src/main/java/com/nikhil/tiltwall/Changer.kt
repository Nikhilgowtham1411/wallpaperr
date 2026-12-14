package com.nikhil.tiltwall

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** Decides when the lock picture moves on: by tilting, on a timer, and each time the screen wakes. */
class Changer(context: Context, private val store: Store, private val change: (Int) -> Unit) {
    private val diag = LockDiag(context)
    private val handler = Handler(Looper.getMainLooper())
    private val sensor = TiltSensor(context) {
        diag.tilted()
        change(it)
        restartTimer()
    }
    private var running = false

    private val timer = object : Runnable {
        override fun run() {
            change(1)
            restartTimer()
        }
    }
    private val check = Runnable { if (sensor.alive) diag.mark("sensor") }

    fun start() {
        if (running) return
        running = true
        if (store.tilt) {
            sensor.start(store.threshold)
            handler.postDelayed(check, 1000)
        }
        restartTimer()
    }

    fun stop() {
        running = false
        sensor.stop()
        handler.removeCallbacks(timer)
        handler.removeCallbacks(check)
    }

    private fun restartTimer() {
        handler.removeCallbacks(timer)
        if (running && store.slideSeconds > 0) handler.postDelayed(timer, store.slideSeconds * 1000L)
    }

    companion object {
        private var lastWake = 0L

        /** Moves on once per screen-off, however many of the lock screens hear about it. */
        fun onScreenOff(store: Store) {
            val now = SystemClock.elapsedRealtime()
            if (!store.changeOnWake || now - lastWake < 1500) return
            lastWake = now
            store.step(1)
        }
    }
}

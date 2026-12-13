package com.nikhil.tiltwall

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

/**
 * One live wallpaper used for both screens. While the phone is locked it shows the tilt photos;
 * once unlocked it shows the still home picture.
 */
class TiltWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = TiltEngine()

    private inner class TiltEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val context: Context = this@TiltWallpaperService
        private val store = Store(context)
        private val renderer = Renderer(context, store)
        private val keyguard = getSystemService(KeyguardManager::class.java)
        private val change = PhotoChange(store) { draw() }
        private val sensor = TiltSensor(context) { if (locked) change.step(it) }
        private val handler = Handler(Looper.getMainLooper())
        private var locked = true
        private var shown = false
        private var width = 0
        private var height = 0

        // Unlocking does not always arrive as a broadcast in time, so also check while visible.
        private val watch = object : Runnable {
            override fun run() {
                setLocked(isPreview || keyguard.isKeyguardLocked)
                if (shown) handler.postDelayed(this, 200)
            }
        }
        private val events = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent) {
                when (i.action) {
                    // Get the lock picture ready before the screen comes back on.
                    Intent.ACTION_SCREEN_OFF -> setLocked(true)
                    Intent.ACTION_USER_PRESENT -> setLocked(false)
                    else -> draw()
                }
            }
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            locked = isPreview || keyguard.isKeyguardLocked
            registerReceiver(events, IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            })
            store.prefs.registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            handler.removeCallbacks(watch)
            sensor.stop()
            change.stop()
            store.prefs.unregisterOnSharedPreferenceChangeListener(this)
            unregisterReceiver(events)
            super.onDestroy()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
            width = w; height = h
            draw()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            width = 0
            onVisibilityChanged(false)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            shown = visible
            handler.removeCallbacks(watch)
            if (visible) {
                locked = isPreview || keyguard.isKeyguardLocked
                if (locked) sensor.start(store.threshold)
                draw()
                handler.postDelayed(watch, 200)
            } else {
                sensor.stop()
                change.stop()
            }
        }

        private fun setLocked(value: Boolean) {
            if (locked == value) return
            locked = value
            change.stop()
            // The sensor only runs while the lock picture is on screen.
            if (locked && shown) sensor.start(store.threshold) else sensor.stop()
            draw()
        }

        override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
            if (key != "current") draw()
        }

        private fun draw() {
            if (width == 0) return
            val holder = surfaceHolder
            val canvas = try { holder.lockHardwareCanvas() } catch (e: Exception) { null } ?: return
            try {
                if (locked) change.draw(renderer, canvas, width, height)
                else renderer.drawHome(canvas, width, height)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }
    }
}

package com.nikhil.tiltwall

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

class TiltWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = TiltEngine()

    private inner class TiltEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val store = Store(this@TiltWallpaperService)
        private val renderer = Renderer(this@TiltWallpaperService, store)
        private val sensor = TiltSensor(this@TiltWallpaperService) { step(it) }
        private var animator: ValueAnimator? = null
        private var shown = false
        private var width = 0
        private var height = 0
        private val tick = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) = draw()
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            registerReceiver(tick, IntentFilter(Intent.ACTION_TIME_TICK))
            store.prefs.registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            sensor.stop()
            animator?.cancel()
            store.prefs.unregisterOnSharedPreferenceChangeListener(this)
            unregisterReceiver(tick)
            super.onDestroy()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
            width = w; height = h
            draw()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            shown = false
            sensor.stop()
            animator?.cancel()
            width = 0
        }

        override fun onVisibilityChanged(visible: Boolean) {
            shown = visible
            if (visible) {
                sensor.start(store.threshold)
                draw()
            } else {
                sensor.stop()
                animator?.cancel()
            }
        }

        override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
            if (key != "current") draw()
        }

        private fun step(delta: Int) {
            val before = store.ids.getOrNull(store.current) ?: return
            store.step(delta)
            if (store.ids.getOrNull(store.current) == before) return
            animator?.cancel()
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 280
                addUpdateListener { draw(before, it.animatedValue as Float) }
                start()
            }
        }

        private fun draw(previous: String? = null, fade: Float = 1f) {
            if (width == 0 || !(shown || isPreview)) return
            val holder = surfaceHolder
            val canvas = try { holder.lockHardwareCanvas() } catch (e: Exception) { null } ?: return
            try {
                renderer.draw(canvas, width, height, previous, fade)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }
    }
}

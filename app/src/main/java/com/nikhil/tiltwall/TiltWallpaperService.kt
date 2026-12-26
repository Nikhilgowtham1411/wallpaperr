package com.nikhil.tiltwall

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
        private val power = getSystemService(PowerManager::class.java)
        private val diag = LockDiag(context)
        private val change = PhotoChange(store) { draw() }
        private val changer = Changer(context, store) { step, progress -> change.tilt(step, progress) }
        private val handler = Handler(Looper.getMainLooper())
        private var locked = true
        private var width = 0
        private var height = 0

        // Some phones report the wallpaper as hidden on their lock screen, so this goes by the screen
        // being on and locked rather than by visibility.
        private val watch = object : Runnable {
            override fun run() {
                val now = isPreview || keyguard.isKeyguardLocked
                if (now != locked) {
                    locked = now
                    change.stop()
                    draw()
                }
                if (locked && power.isInteractive && !LockState.overlayShowing) {
                    if (!isPreview) diag.mark("wallpaper")
                    changer.start()
                    playVideo()
                } else changer.stop()
                if (locked && power.isInteractive) handler.postDelayed(this, if (LockState.overlayShowing) 500 else 150)
            }
        }
        private val events = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent) {
                when (i.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        // Get the next lock picture ready before the screen comes back on.
                        rest()
                        locked = true
                        draw()
                    }
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> look()
                    else -> draw()
                }
            }
        }

        private var videoOn = false
        private val video = object : Runnable {
            override fun run() {
                val delay = renderer.playDelay()
                if (!(locked && power.isInteractive && width > 0 && !LockState.overlayShowing) || delay == 0L) {
                    videoOn = false
                    return
                }
                draw()
                handler.postDelayed(this, delay)
            }
        }

        private fun playVideo() {
            if (!videoOn && renderer.playDelay() > 0) { videoOn = true; handler.post(video) }
        }

        private fun look() {
            handler.removeCallbacks(watch)
            watch.run()
            draw()
        }

        private fun rest() {
            handler.removeCallbacks(video)
            videoOn = false
            handler.removeCallbacks(watch)
            changer.stop()
            change.stop()
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            locked = isPreview || keyguard.isKeyguardLocked
            registerReceiver(events, IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            })
            store.prefs.registerOnSharedPreferenceChangeListener(this)
            if (!isPreview) LockState.onUnlock = {
                if (locked) {
                    locked = false
                    changer.stop()
                    change.stop()
                    draw()
                }
            }
        }

        override fun onDestroy() {
            if (!isPreview) LockState.onUnlock = null
            rest()
            store.prefs.unregisterOnSharedPreferenceChangeListener(this)
            unregisterReceiver(events)
            super.onDestroy()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
            width = w; height = h
            look()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            width = 0
            rest()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            // The preview in the system picker has no lock state; it follows visibility alone.
            if (isPreview && !visible) rest() else look()
        }

        override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
            if (key == "current") return
            // Pick up new timer and tilt settings.
            changer.stop()
            look()
        }

        private fun draw() {
            if (width == 0) return
            val holder = surfaceHolder
            val canvas = try { holder.lockHardwareCanvas() } catch (e: Exception) { null } ?: return
            try {
                // With our own lock screen on, only that draws a clock; a second one would sit beside the phone's.
                renderer.withClock = isPreview || !(store.onlyAppClock && LockOverlayService.isEnabled(context))
                if (locked) change.draw(renderer, canvas, width, height)
                else renderer.drawHome(canvas, width, height)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }
    }
}

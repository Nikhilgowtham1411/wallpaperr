package com.nikhil.tiltwall

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/** True while our own lock screen covers the wallpaper, so only one of the two changes photos. */
object LockState { var overlayShowing = false }

/**
 * The "only my clock" lock screen. An accessibility window is the one kind of app window that sits
 * above the system lock screen on every phone. Nothing on screen is read.
 *
 * It is not a security lock: swiping it away, or a fingerprint, leads to the phone's own lock.
 * It also gets out of the way of calls and alarms.
 */
class LockOverlayService : AccessibilityService() {
    private lateinit var store: Store
    private var view: WallView? = null
    private var changer: Changer? = null
    private val handler = Handler(Looper.getMainLooper())

    private val watch = object : Runnable {
        override fun run() {
            if (view == null) return
            if (callOrAlarm()) return remove()
            handler.postDelayed(this, 500)
        }
    }

    private val events = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    pause()
                    if (store.onlyAppClock && !callOrAlarm()) add() else remove()
                }
                Intent.ACTION_SCREEN_ON -> resume()
                Intent.ACTION_USER_PRESENT -> remove()
            }
        }
    }

    override fun onServiceConnected() {
        store = Store(this)
        registerReceiver(events, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        remove()
        runCatching { unregisterReceiver(events) }
        super.onDestroy()
    }

    private fun callOrAlarm(): Boolean {
        val audio = getSystemService(AudioManager::class.java)
        return audio.mode != AudioManager.MODE_NORMAL ||
            audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun add() {
        if (view != null) return
        val wall = WallView(this, store)
        var downY = 0f
        wall.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> downY = e.y
                MotionEvent.ACTION_UP -> if (downY - e.y > v.height * 0.12f) unlock()
            }
            true
        }
        @Suppress("DEPRECATION")
        wall.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.OPAQUE)
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        getSystemService(WindowManager::class.java).addView(wall, params)
        view = wall
        changer = Changer(this, store) { step, progress -> wall.tilt(step, progress) }
        LockState.overlayShowing = true
    }

    private fun resume() {
        if (view == null) return
        if (callOrAlarm()) return remove()
        LockDiag(this).mark("overlay")
        changer?.start()
        view?.invalidate()
        handler.removeCallbacks(watch)
        handler.postDelayed(watch, 500)
    }

    private fun pause() {
        handler.removeCallbacks(watch)
        changer?.stop()
        view?.stopChange()
        view?.invalidate()
        // A screen that is already on (first add) starts straight away.
        if (getSystemService(PowerManager::class.java).isInteractive) resume()
    }

    private fun remove() {
        handler.removeCallbacks(watch)
        changer?.stop()
        changer = null
        view?.let { getSystemService(WindowManager::class.java).removeView(it) }
        view = null
        LockState.overlayShowing = false
    }

    private fun unlock() {
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        remove()
        // Go straight on to the PIN pad where the phone allows it; otherwise its lock screen is there.
        if (locked) runCatching {
            startActivity(Intent(this, UnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    companion object {
        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, LockOverlayService::class.java)
            val on = Settings.Secure.getString(context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return on.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}

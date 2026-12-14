package com.nikhil.tiltwall

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/** What the lock screen and the wallpaper under it need to tell each other. */
object LockState {
    /** True while our own lock screen covers the wallpaper, so only one of the two changes photos. */
    var overlayShowing = false
    /** Set by the wallpaper: switch to the home picture now, without waiting to notice the unlock. */
    var onUnlock: (() -> Unit)? = null
}

/**
 * The "only my clock" lock screen. An accessibility window is the one kind of app window that sits
 * above the system lock screen on every phone. Nothing on screen is read.
 *
 * It is not a security lock: swiping it away, or a fingerprint, leads to the phone's own lock.
 * It also gets out of the way of calls and alarms.
 */
class LockOverlayService : AccessibilityService() {
    private lateinit var store: Store
    private var view: LockSurface? = null
    private var changer: Changer? = null
    private var shown = false
    private var ticks = 0
    private val handler = Handler(Looper.getMainLooper())

    private val keyguard get() = getSystemService(KeyguardManager::class.java)
    private val screenOn get() = getSystemService(PowerManager::class.java).isInteractive

    // Unlock broadcasts can arrive seconds late, so the lock state is checked directly and often.
    private val watch = object : Runnable {
        override fun run() {
            if (!shown) return
            if (screenOn && !keyguard.isKeyguardLocked) return unlocked()
            if (++ticks % 5 == 0 && callOrAlarm()) return hide()
            handler.postDelayed(this, if (screenOn) 100 else 500)
        }
    }

    private val events = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF ->
                    if (store.onlyAppClock && !callOrAlarm()) show() else hide()
                Intent.ACTION_SCREEN_ON -> wake()
                Intent.ACTION_USER_PRESENT -> unlocked()
                Intent.ACTION_TIME_TICK -> if (shown) view?.draw()
            }
        }
    }

    private val settings = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "onlyClock") {
            if (store.onlyAppClock) attach() else detach()
        }
    }

    override fun onServiceConnected() {
        store = Store(this)
        registerReceiver(events, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_TIME_TICK)
        })
        store.prefs.registerOnSharedPreferenceChangeListener(settings)
        if (store.onlyAppClock) attach()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        detach()
        runCatching { unregisterReceiver(events) }
        store.prefs.unregisterOnSharedPreferenceChangeListener(settings)
        super.onDestroy()
    }

    private fun callOrAlarm(): Boolean {
        val audio = getSystemService(AudioManager::class.java)
        return audio.mode != AudioManager.MODE_NORMAL ||
            audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM }
    }

    /**
     * The window stays attached all the time, fully see-through and untouchable until it is wanted.
     * A window added only when the screen goes off is not drawn until after the phone has woken,
     * which lets the phone's own lock screen show for a moment.
     */
    private fun params(visible: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        if (!visible) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT,
        ).apply {
            alpha = if (visible) 1f else 0f
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attach() {
        if (view != null) return
        val surface = LockSurface(this, store)
        var downY = 0f
        surface.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> downY = e.y
                MotionEvent.ACTION_UP -> if (downY - e.y > v.height * 0.12f) swipedUp()
            }
            true
        }
        getSystemService(WindowManager::class.java).addView(surface, params(false))
        view = surface
        changer = Changer(this, store) { step, progress -> surface.tilt(step, progress) }
        if (!screenOn && keyguard.isKeyguardLocked) show()
    }

    private fun detach() {
        hide()
        view?.let { getSystemService(WindowManager::class.java).removeView(it) }
        view = null
        changer = null
    }

    private fun show() {
        attach()
        val surface = view ?: return
        changer?.stop()
        shown = true
        LockState.overlayShowing = true
        surface.settle()
        getSystemService(WindowManager::class.java).updateViewLayout(surface, params(true))
        handler.removeCallbacks(watch)
        handler.post(watch)
        if (screenOn) wake()
    }

    private fun wake() {
        if (!shown) return
        if (!keyguard.isKeyguardLocked) return unlocked()
        if (callOrAlarm()) return hide()
        LockDiag(this).mark("overlay")
        view?.draw()
        changer?.start()
        handler.removeCallbacks(watch)
        handler.post(watch)
    }

    private fun hide() {
        handler.removeCallbacks(watch)
        changer?.stop()
        if (!shown) return
        shown = false
        LockState.overlayShowing = false
        view?.let {
            getSystemService(WindowManager::class.java).updateViewLayout(it, params(false))
        }
    }

    private fun unlocked() {
        // Home picture first, so nothing of the lock screen is left behind when the cover goes.
        LockState.onUnlock?.invoke()
        hide()
    }

    private fun swipedUp() {
        val locked = keyguard.isKeyguardLocked
        hide()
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

package com.nikhil.tiltwall

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.graphics.Path
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Gravity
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
 * It is not a security lock: swiping up does the same swipe on the phone's own lock screen, which
 * brings up its PIN pad; a fingerprint works as usual. If the PIN pad is left alone, this comes back.
 * It also gets out of the way of calls and alarms.
 */
class LockOverlayService : AccessibilityService() {
    private lateinit var store: Store
    private var view: LockSurface? = null
    private var changer: Changer? = null
    private var shown = false
    /** The cover was swiped away and the phone's PIN pad should be in front. */
    private var atPin = false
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

    private val toPin = Runnable {
        hide()
        atPin = true
        update(params(visible = false, watchOutside = true))
        waitAtPin()
    }

    // Nobody touched the PIN pad for a while and the phone is still locked: cover it again.
    private val backFromPin = Runnable {
        if (atPin && screenOn && keyguard.isKeyguardLocked && store.onlyAppClock && !callOrAlarm()) show()
    }

    private fun waitAtPin() {
        handler.removeCallbacks(backFromPin)
        handler.postDelayed(backFromPin, PIN_IDLE_MS)
    }

    private val events = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF ->
                    if (store.onlyAppClock && !callOrAlarm()) show() else hide()
                Intent.ACTION_SCREEN_ON ->
                    if (!shown && store.onlyAppClock && keyguard.isKeyguardLocked && !callOrAlarm()) show() else wake()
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
    private fun params(visible: Boolean, touchable: Boolean = visible, watchOutside: Boolean = false): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (watchOutside) flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val screen = screenSize()
        return WindowManager.LayoutParams(
            screen.x, screen.y,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = if (visible) 1f else 0f
            screenOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            // Without this Android 11 shrinks the window to leave the navigation bar uncovered.
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        }
    }

    /** The whole display, upright, including the areas behind the system bars. */
    @Suppress("DEPRECATION")
    private fun screenSize(): Point {
        val size = Point()
        getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size)
        return Point(minOf(size.x, size.y), maxOf(size.x, size.y))
    }

    private fun update(params: WindowManager.LayoutParams) {
        view?.let { getSystemService(WindowManager::class.java).updateViewLayout(it, params) }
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
                MotionEvent.ACTION_OUTSIDE -> if (atPin) waitAtPin()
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
        leavePin()
        changer?.stop()
        shown = true
        LockState.overlayShowing = true
        surface.settle()
        update(params(true))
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

    private fun leavePin() {
        atPin = false
        handler.removeCallbacks(toPin)
        handler.removeCallbacks(backFromPin)
    }

    private fun hide() {
        leavePin()
        handler.removeCallbacks(watch)
        changer?.stop()
        shown = false
        LockState.overlayShowing = false
        update(params(false))
    }

    private fun unlocked() {
        // Home picture first, so nothing of the lock screen is left behind when the cover goes.
        LockState.onUnlock?.invoke()
        hide()
    }

    private fun swipedUp() {
        if (!keyguard.isKeyguardLocked) return hide()
        changer?.stop()
        // Still on screen but no longer catching touches, so the swipe below reaches the phone's lock screen.
        update(params(visible = true, touchable = false))
        val screen = screenSize()
        val path = Path().apply {
            moveTo(screen.x * 0.5f, screen.y * 0.82f)
            lineTo(screen.x * 0.5f, screen.y * 0.2f)
        }
        val swipe = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 200)).build()
        val sent = dispatchGesture(swipe, object : GestureResultCallback() {
            override fun onCompleted(gesture: GestureDescription?) { handler.postDelayed(toPin, 300) }
            override fun onCancelled(gesture: GestureDescription?) = askToUnlock()
        }, handler)
        if (!sent) askToUnlock()
    }

    private fun askToUnlock() {
        runCatching { startActivity(Intent(this, UnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        toPin.run()
    }

    companion object {
        private const val PIN_IDLE_MS = 7000L

        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, LockOverlayService::class.java)
            val on = Settings.Secure.getString(context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return on.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}

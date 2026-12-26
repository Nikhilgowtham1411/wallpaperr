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
import android.graphics.Path
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.content.res.Configuration
import kotlin.math.abs
import android.view.Display
import android.view.Gravity
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.provider.Settings
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

class NotifIcon(val pkg: String, val bitmap: android.graphics.Bitmap)

object LockState {
    /** True while the accessibility service is running; false means the phone's own clock is showing. */
    var connected = false
    /** One icon per app with a notification, newest first. */
    var notifications: List<NotifIcon> = emptyList()
    /** Set by the notification listener: dismisses every notification that can be dismissed. */
    var clearNotifications: (() -> Unit)? = null
    var onNotifications: (() -> Unit)? = null
    /** A call is ringing or going on, as seen in the notifications. */
    var callNotification = false
    /** The notification listener is connected, so [callNotification] can be trusted. */
    var listening = false
    var onCall: (() -> Unit)? = null
    /** Switches the accessibility service off, for paying with apps that refuse to work while it is on. */
    var disableCover: (() -> Unit)? = null
    var overlayShowing = false
    var onUnlock: (() -> Unit)? = null
}

/**
 * Draws the app lock screen above Android's keyguard.
 * Android still owns PIN/pattern/fingerprint security. The overlay is kept attached
 * while credentials are shown, but transparent and non-touchable.
 */
class LockOverlayService : AccessibilityService() {
    private lateinit var store: Store
    private var view: LockSurface? = null
    private var changer: Changer? = null
    private var shown = false
    private var atPin = false
    private var callUiUntil = 0L
    private var callUiSeenAt = 0L
    private var ticks = 0
    private val handler = Handler(Looper.getMainLooper())

    private val keyguard get() = getSystemService(KeyguardManager::class.java)
    private val screenOn get() = getSystemService(PowerManager::class.java).isInteractive

    private val watch = object : Runnable {
        override fun run() {
            if (!shown) return
            if (screenOn && !keyguard.isKeyguardLocked) return unlocked()
            if (++ticks % 5 == 0 && callOrAlarm()) return makeWayForCall()
            handler.postDelayed(this, if (screenOn) 100 else 500)
        }
    }

    private val toPin = Runnable {
        atPin = true
        quiet()
        update(params(visible = false, touchable = false, watchOutside = true))
        shown = false
        LockState.overlayShowing = false
        handler.removeCallbacks(watch)
        scheduleKeyguardCheck()
    }

    private val keyguardCheck = object : Runnable {
        override fun run() {
            if (!atPin || !screenOn || !store.onlyAppClock) return
            if (!keyguard.isKeyguardLocked) return unlocked()
            // Credential UI is temporarily in front. Keep polling until Android
            // returns to its lock surface; no fixed idle timeout is used.
            handler.postDelayed(this, KEYGUARD_POLL_MS)
        }
    }

    private fun scheduleKeyguardCheck() {
        handler.removeCallbacks(keyguardCheck)
        handler.postDelayed(keyguardCheck, KEYGUARD_POLL_MS)
    }

    /**
     * A notification can light the screen without the cover being ready, which lets the phone's own
     * clock show. For the first moments after the screen comes on, check again and cover if needed.
     */
    private val ensure = object : Runnable {
        var n = 0
        override fun run() {
            if (!store.onlyAppClock || !screenOn) return
            if (!shown && !atPin && keyguard.isKeyguardLocked) {
                if (callOrAlarm()) { LockDiag(this@LockOverlayService).skipped("call or alarm is on"); makeWayForCall() }
                else { LockDiag(this@LockOverlayService).skipped("cover was late, put up again"); show() }
            } else if (shown && n > 0) view?.draw()
            if (++n < 8) handler.postDelayed(this, 400)
        }
    }

    private fun ensureCover() {
        handler.removeCallbacks(ensure)
        ensure.n = 0
        handler.post(ensure)
    }

    private val events = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    atPin = false
                    if (store.onlyAppClock && !callOrAlarm()) show() else hide()
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (store.onlyAppClock && keyguard.isKeyguardLocked && !callOrAlarm()) show()
                    else wake()
                    ensureCover()
                }
                Intent.ACTION_USER_PRESENT -> { callUiUntil = 0L; unlocked() }
                Intent.ACTION_TIME_TICK -> if (shown) view?.draw()
                Intent.ACTION_POWER_CONNECTED -> if (shown) view?.charge()
                Intent.ACTION_POWER_DISCONNECTED -> if (shown) view?.charge()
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
        LockState.connected = true
        LockState.disableCover = { disableSelf() }
        LockState.onCall = {
            if (!LockState.callNotification && LockState.listening) callUiUntil = 0
            if (screenOn) { if (callOrAlarm()) makeWayForCall() else callWait.run() }
        }
        LockState.onNotifications = { if (shown) view?.draw() else if (screenOn) ensureCover() }
        registerReceiver(events, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        })
        store.prefs.registerOnSharedPreferenceChangeListener(settings)
        if (store.onlyAppClock) attach()
    }

    /** Dialer and call screens of the usual phones, which the cover must never sit on. */
    private fun isCallUi(pkg: String) = CALL_UI.any { pkg.contains(it) }

    private val callWait = object : Runnable {
        override fun run() {
            if (!store.onlyAppClock || !screenOn || !keyguard.isKeyguardLocked) return
            if (callOrAlarm()) { handler.postDelayed(this, 1000); return }
            if (!shown && !atPin) show()
        }
    }

    /** The call screen is up: take the cover away and wait for the call to end. */
    private fun makeWayForCall() {
        hide()
        handler.removeCallbacks(callWait)
        handler.postDelayed(callWait, 1000)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (pkg != null && isCallUi(pkg)) {
            callUiSeenAt = SystemClock.uptimeMillis()
            callUiUntil = callUiSeenAt + 35_000
            if (shown) makeWayForCall()
            return
        }
        // With the notification listener on, the call notification says when the call is over.
        if (callUiUntil > 0 && LockState.listening && !LockState.callNotification &&
            SystemClock.uptimeMillis() - callUiSeenAt > 2000 && getSystemService(AudioManager::class.java).mode == AudioManager.MODE_NORMAL) {
            callUiUntil = 0
            callWait.run()
        }
        if (!store.onlyAppClock || !atPin || !screenOn) return
        Log.d("LockOverlay", "event=${event?.eventType} package=${event?.packageName} class=${event?.className} keyguard=${keyguard.isKeyguardLocked}")
        when (event?.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                if (!keyguard.isKeyguardLocked) {
                    unlocked()
                } else if (event.packageName == "com.android.systemui") {
                    // SystemUI reports the return from the credential bouncer to
                    // the locked surface as a window-state transition. Keyguard
                    // remains locked, so polling is not enough to detect it.
                    show()
                } else {
                    scheduleKeyguardCheck()
                }
            }
        }
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Re-measure the overlay after rotation. Never force portrait: games and videos
        // must be able to request landscape while TiltWall is running.
        view?.let {
            runCatching { update(params(visible = shown, touchable = shown, watchOutside = atPin)) }
            it.draw()
        }
    }

    override fun onDestroy() {
        LockState.connected = false
        LockState.disableCover = null
        LockState.onCall = null
        LockState.onNotifications = null
        detach()
        runCatching { unregisterReceiver(events) }
        store.prefs.unregisterOnSharedPreferenceChangeListener(settings)
        super.onDestroy()
    }

    /** No more tilt readings and no video frames: used whenever the cover is not being looked at. */
    private fun quiet() {
        changer?.stop()
        view?.play(false)
    }

    private fun callOrAlarm(): Boolean {
        if (LockState.callNotification || SystemClock.uptimeMillis() < callUiUntil) return true
        val audio = getSystemService(AudioManager::class.java)
        return audio.mode != AudioManager.MODE_NORMAL ||
            audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM }
    }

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
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        }
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): Point {
        val size = Point()
        getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size)
        return Point(size.x, size.y)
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
                MotionEvent.ACTION_UP -> when {
                    downY - e.y > v.height * 0.12f -> swipedUp()
                    abs(downY - e.y) < v.height * 0.02f && surface.tappedClear(e.x, e.y) -> LockState.clearNotifications?.invoke()
                }
                MotionEvent.ACTION_OUTSIDE -> if (atPin) scheduleKeyguardCheck()
            }
            true
        }
        getSystemService(WindowManager::class.java).addView(surface, params(false))
        view = surface
        changer = Changer(this, store) { step, progress -> surface.tilt(step, progress) }
        if (keyguard.isKeyguardLocked && !callOrAlarm()) show()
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
        atPin = false
        handler.removeCallbacks(keyguardCheck)
        handler.removeCallbacks(toPin)
        quiet()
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
        if (callOrAlarm()) return makeWayForCall()
        LockDiag(this).mark("overlay")
        view?.charge()
        changer?.start()
        view?.play(true)
        handler.removeCallbacks(watch)
        handler.post(watch)
    }

    private fun hide() {
        handler.removeCallbacks(watch)
        handler.removeCallbacks(keyguardCheck)
        quiet()
        shown = false
        LockState.overlayShowing = false
        update(params(false))
    }

    private fun unlocked() {
        atPin = false
        handler.removeCallbacks(toPin)
        handler.removeCallbacks(keyguardCheck)
        LockState.onUnlock?.invoke()
        hide()
    }

    private fun swipedUp() {
        if (!keyguard.isKeyguardLocked) return unlocked()
        quiet()
        // Make the existing accessibility window transparent before forwarding swipe.
        update(params(visible = false, touchable = false))
        shown = false
        LockState.overlayShowing = false
        handler.removeCallbacks(watch)
        val screen = screenSize()
        val path = Path().apply {
            moveTo(screen.x * 0.5f, screen.y * 0.82f)
            lineTo(screen.x * 0.5f, screen.y * 0.2f)
        }
        val swipe = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 200)).build()
        val sent = dispatchGesture(swipe, object : GestureResultCallback() {
            override fun onCompleted(gesture: GestureDescription?) { handler.postDelayed(toPin, 250) }
            override fun onCancelled(gesture: GestureDescription?) = askToUnlock()
        }, handler)
        if (!sent) askToUnlock()
    }

    private fun askToUnlock() {
        runCatching { startActivity(Intent(this, UnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        toPin.run()
    }

    companion object {
        private const val KEYGUARD_POLL_MS = 250L
        private val CALL_UI = listOf("incallui", "dialer", "telecom", "com.android.phone", "coloros.phone", "oplus.phone", "oppo.phone")

        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, LockOverlayService::class.java)
            val on = Settings.Secure.getString(context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return on.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}

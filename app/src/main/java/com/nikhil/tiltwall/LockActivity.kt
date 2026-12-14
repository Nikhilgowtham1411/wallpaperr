package com.nikhil.tiltwall

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.PowerManager
import android.view.MotionEvent

/** True while our own lock screen covers the wallpaper, so only one of the two changes photos. */
object LockState { var overlayShowing = false }

/**
 * The "only my clock" lock screen, drawn over the system keyguard. It is not a security lock:
 * swiping up hands over to the phone's own PIN, pattern or fingerprint. It must never be seen on
 * an unlocked phone: if the phone only lets it appear after unlocking, it closes at once.
 */
class LockActivity : Activity() {
    private lateinit var store: Store
    private lateinit var view: WallView
    private lateinit var changer: Changer
    private var downY = 0f
    private val events = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent) {
            when (i.action) {
                Intent.ACTION_USER_PRESENT -> finish()
                Intent.ACTION_SCREEN_OFF -> {
                    changer.stop()
                    view.stopChange()
                    Changer.onScreenOff(store)
                    view.invalidate()
                }
            }
        }
    }

    private val locked get() = getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private val screenOn get() = getSystemService(PowerManager::class.java).isInteractive

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        store = Store(this)
        view = WallView(this, store)
        changer = Changer(this, store) { view.step(it) }
        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> downY = e.y
                MotionEvent.ACTION_UP -> if (downY - e.y > view.height * 0.12f) unlock()
            }
            true
        }
        setContentView(view)
        registerReceiver(events, IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
    }

    private fun unlock() {
        if (!locked) return finish()
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = finish()
            })
    }

    override fun onResume() {
        super.onResume()
        if (screenOn && !locked) return finish()
        goFullScreen()
        LockState.overlayShowing = true
        if (screenOn) {
            LockDiag(this).mark("overlay")
            changer.start()
        }
        view.invalidate()
    }

    override fun onPause() {
        LockState.overlayShowing = false
        changer.stop()
        view.stopChange()
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!locked) finish()
    }

    override fun onDestroy() {
        unregisterReceiver(events)
        super.onDestroy()
    }
}

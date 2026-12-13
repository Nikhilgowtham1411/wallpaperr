package com.nikhil.tiltwall

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.MotionEvent

/**
 * Drawn over the system keyguard. It is not a security lock: swiping up hands over
 * to the phone's own PIN, pattern or fingerprint.
 */
class LockActivity : Activity() {
    private lateinit var view: WallView
    private lateinit var sensor: TiltSensor
    private var downY = 0f
    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = finish()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        view = WallView(this, Store(this))
        sensor = TiltSensor(this) { step, progress -> view.tilt(step, progress) }
        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> downY = e.y
                MotionEvent.ACTION_UP -> if (downY - e.y > view.height * 0.15f) unlock()
            }
            true
        }
        setContentView(view)
        registerReceiver(unlocked, IntentFilter(Intent.ACTION_USER_PRESENT))
    }

    private fun unlock() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) return finish()
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = finish()
        })
    }

    override fun onResume() {
        super.onResume()
        goFullScreen()
        sensor.start(view.store.threshold)
        view.invalidate()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Back does nothing here, as on a lock screen. Swipe up to unlock.
        if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked) finish()
    }

    override fun onPause() {
        view.tilt(0, 0f)
        sensor.stop()
        super.onPause()
    }

    override fun onDestroy() {
        unregisterReceiver(unlocked)
        super.onDestroy()
    }
}

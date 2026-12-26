package com.nikhil.tiltwall

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Turns the lock cover (the accessibility service) on or off. Payment apps such as GPay refuse to
 * pay while a downloaded accessibility service is on, so this is how to step aside for a payment.
 * With WRITE_SECURE_SETTINGS (granted once from a computer) both directions work with one tap;
 * without it only "off" works, and "on" needs the Accessibility settings page.
 */
object CoverSwitch {
    const val PERMISSION = "android.permission.WRITE_SECURE_SETTINGS"

    fun canWrite(context: Context) = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** True when it was done, false when only the Accessibility settings page can do it. */
    fun set(context: Context, on: Boolean): Boolean {
        if (!canWrite(context)) {
            if (on) return false
            LockState.disableCover?.invoke()
            return LockState.disableCover != null
        }
        val me = ComponentName(context, LockOverlayService::class.java)
        val others = (Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .split(':').filter { it.isNotEmpty() && ComponentName.unflattenFromString(it) != me }
        val next = if (on) others + me.flattenToString() else others
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next.joinToString(":"))
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, if (next.isEmpty()) 0 else 1)
        return true
    }
}

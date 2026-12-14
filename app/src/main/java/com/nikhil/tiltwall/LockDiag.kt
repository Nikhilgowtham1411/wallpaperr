package com.nikhil.tiltwall

import android.content.Context

/** What actually happened on this phone's lock screen, shown in the app so problems can be reported. */
class LockDiag(context: Context) {
    private val prefs = context.getSharedPreferences("diag", Context.MODE_PRIVATE)

    fun mark(key: String) {
        if (!prefs.getBoolean(key, false)) prefs.edit().putBoolean(key, true).apply()
    }

    fun tilted() = prefs.edit().putInt("tilts", prefs.getInt("tilts", 0) + 1).apply()

    fun summary(): String {
        fun yes(key: String) = if (prefs.getBoolean(key, false)) "yes" else "no"
        return "Lock check: wallpaper ${yes("wallpaper")}, own-clock screen ${yes("overlay")}, " +
            "sensor ${yes("sensor")}, tilt changes ${prefs.getInt("tilts", 0)}"
    }
}

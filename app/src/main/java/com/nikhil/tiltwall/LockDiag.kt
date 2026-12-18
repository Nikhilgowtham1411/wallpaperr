package com.nikhil.tiltwall

import android.content.Context

/** What actually happened on this phone's lock screen, shown in the app so problems can be reported. */
class LockDiag(context: Context) {
    private val prefs = context.getSharedPreferences("diag", Context.MODE_PRIVATE)

    fun mark(key: String) {
        if (!prefs.getBoolean(key, false)) prefs.edit().putBoolean(key, true).apply()
    }

    /** Why the cover was not up when the screen came on, so a bug report can say. */
    fun skipped(reason: String) = prefs.edit().putString("skipped", reason).putInt("skips", prefs.getInt("skips", 0) + 1).apply()

    fun tilted() = prefs.edit().putInt("tilts", prefs.getInt("tilts", 0) + 1).apply()

    fun summary(): String {
        fun yes(key: String) = if (prefs.getBoolean(key, false)) "yes" else "no"
        return "Lock check: wallpaper ${yes("wallpaper")}, own-clock screen ${yes("overlay")}, " +
            "sensor ${yes("sensor")}, tilt changes ${prefs.getInt("tilts", 0)}" +
            (prefs.getString("skipped", null)?.let { ". Cover late ${prefs.getInt("skips", 0)} times, last: $it" } ?: "")
    }
}

package com.nikhil.tiltwall

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast

/** Turns the lock screen on. Returns false if the user still has to allow drawing over apps. */
fun Activity.enableLockScreen(): Boolean {
    if (!Settings.canDrawOverlays(this)) {
        Toast.makeText(this, "TiltWall ki 'Display over other apps' allow chesi, back vachi malli Apply nokku",
            Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        return false
    }
    if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
    Store(this).lockMode = true
    startForegroundService(Intent(this, LockService::class.java))
    return true
}

fun Activity.disableLockScreen() {
    Store(this).lockMode = false
    stopService(Intent(this, LockService::class.java))
}

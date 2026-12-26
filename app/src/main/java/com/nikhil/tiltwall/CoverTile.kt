package com.nikhil.tiltwall

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: switch the lock cover off before paying with GPay, on again afterwards. */
class CoverTile : TileService() {
    override fun onStartListening() = update()

    override fun onClick() {
        if (LockOverlayService.isEnabled(this)) CoverSwitch.set(this, false)
        else if (!CoverSwitch.set(this, true)) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            else @Suppress("DEPRECATION") startActivityAndCollapse(intent)
        }
        // The setting changes a moment after the switch.
        Handler(Looper.getMainLooper()).postDelayed({ update() }, 700)
    }

    private fun update() {
        val tile = qsTile ?: return
        val on = LockOverlayService.isEnabled(this)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "TiltWall cover"
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = if (on) "On" else "Off (pay mode)"
        tile.updateTile()
    }
}

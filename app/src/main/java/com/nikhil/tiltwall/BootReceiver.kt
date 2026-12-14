package com.nikhil.tiltwall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Store(context).onlyAppClock) context.startForegroundService(Intent(context, LockService::class.java))
    }
}

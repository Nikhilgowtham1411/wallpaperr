package com.nikhil.tiltwall

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Tells the lock screen which apps have notifications. Only the app icon of each is kept, in
 * memory: no title, text or sender is read, stored or sent anywhere.
 */
class NotificationIcons : NotificationListenerService() {
    override fun onListenerConnected() {
        LockState.listening = true
        LockState.clearNotifications = { runCatching { cancelAllNotifications() } }
        refresh()
    }
    override fun onNotificationPosted(sbn: StatusBarNotification?) = refresh()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = refresh()

    override fun onListenerDisconnected() {
        LockState.clearNotifications = null
        LockState.listening = false
        LockState.callNotification = false
        LockState.notifications = emptyList()
        LockState.onNotifications?.invoke()
    }

    private fun refresh() {
        val all = try { activeNotifications.toList() } catch (e: Exception) { emptyList() }
        val seen = HashSet<String>()
        val icons = all.sortedByDescending { it.postTime }
            // Music players, downloads and the like stay on for ever and are not "new".
            .filter { !it.isOngoing && it.packageName != packageName && seen.add(it.packageName) }
            .mapNotNull { n -> icon(n)?.let { NotifIcon(n.packageName, it) } }
        val call = all.any { it.notification.category == Notification.CATEGORY_CALL &&
            (it.isOngoing || it.notification.fullScreenIntent != null) }
        if (call != LockState.callNotification) {
            LockState.callNotification = call
            LockState.onCall?.invoke()
        }
        LockState.notifications = icons
        LockState.onNotifications?.invoke()
    }

    private fun icon(n: StatusBarNotification): Bitmap? = try {
        val drawable: Drawable? = try { packageManager.getApplicationIcon(n.packageName) } catch (e: Exception) { null }
            ?: n.notification.smallIcon?.loadDrawable(createPackageContext(n.packageName, 0))?.mutate()
                ?.apply { setTint(Color.WHITE) }
        drawable?.let {
            val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            it.setBounds(0, 0, SIZE, SIZE)
            it.draw(Canvas(bitmap))
            bitmap
        }
    } catch (e: Exception) {
        null
    }

    private companion object { const val SIZE = 96 }
}

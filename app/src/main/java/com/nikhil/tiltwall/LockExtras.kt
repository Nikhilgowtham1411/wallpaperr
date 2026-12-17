package com.nikhil.tiltwall

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.BatteryManager
import android.os.SystemClock

/**
 * What sits on top of the lock picture besides the clock: a charging ring while plugged in, and one
 * small app icon per app that has a notification, down the left edge. No notification text is read.
 */
class LockExtras(private val context: Context, private val store: Store) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bolt = Path()
    private val box = RectF()
    private var level = 0
    private var charging = false
    private var pulseAt = 0L

    /** Reads the battery. Cheap, but not meant for every frame. */
    fun refresh() {
        val now = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val scale = now.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        level = now.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale
        val status = now.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    /** Plays the charging animation for a few seconds, then it settles to a still ring. */
    fun pulse() {
        refresh()
        pulseAt = SystemClock.uptimeMillis()
    }

    fun animating() = store.showCharging && charging && SystemClock.uptimeMillis() - pulseAt < PULSE_MS

    fun draw(canvas: Canvas, w: Int, h: Int) {
        if (store.showCharging && charging) drawCharging(canvas, w, h)
        if (store.notifIcons) drawIcons(canvas, w, h)
    }

    private fun drawCharging(canvas: Canvas, w: Int, h: Int) {
        val color = store.color
        val cx = w / 2f
        val cy = h * 0.8f
        val r = w * 0.095f
        val t = (SystemClock.uptimeMillis() - pulseAt).coerceAtLeast(0)
        val live = t < PULSE_MS
        ring.strokeWidth = w * 0.011f
        // Faint track, then the part that is full.
        ring.color = color and 0x00FFFFFF or 0x40000000
        canvas.drawCircle(cx, cy, r, ring)
        box.set(cx - r, cy - r, cx + r, cy + r)
        ring.color = color
        canvas.drawArc(box, -90f, 360f * level / 100f, false, ring)
        if (live) {
            // A ripple that grows and fades, and a bright dot that runs round the ring.
            val phase = (t % 1600) / 1600f
            ring.color = color and 0x00FFFFFF or ((1f - phase) * 140).toInt().shl(24)
            ring.strokeWidth = w * 0.006f
            canvas.drawCircle(cx, cy, r * (1.1f + 0.7f * phase), ring)
            val a = Math.toRadians((t % 2200) / 2200.0 * 360 - 90)
            fill.color = Color.WHITE
            canvas.drawCircle(cx + (r * Math.cos(a)).toFloat(), cy + (r * Math.sin(a)).toFloat(), w * 0.011f, fill)
        }
        // Lightning bolt above the number.
        val s = r * 0.22f
        bolt.reset()
        bolt.moveTo(cx + s * 0.3f, cy - r * 0.62f)
        bolt.lineTo(cx - s * 0.7f, cy - r * 0.2f)
        bolt.lineTo(cx - s * 0.05f, cy - r * 0.2f)
        bolt.lineTo(cx - s * 0.3f, cy + r * 0.12f)
        bolt.lineTo(cx + s * 0.7f, cy - r * 0.32f)
        bolt.lineTo(cx + s * 0.05f, cy - r * 0.32f)
        bolt.close()
        fill.color = color
        canvas.drawPath(bolt, fill)
        label.color = Color.WHITE
        label.textSize = r * 0.5f
        label.isFakeBoldText = true
        canvas.drawText("$level%", cx, cy + r * 0.62f, label)
        label.isFakeBoldText = false
    }

    private fun drawIcons(canvas: Canvas, w: Int, h: Int) {
        val icons = LockState.notifications
        if (icons.isEmpty()) return
        val size = w * 0.085f
        val gap = size * 0.4f
        val x = w * 0.045f
        var y = h * 0.3f
        fill.color = 0x55000000
        icons.take(MAX_ICONS).forEach { icon ->
            canvas.drawCircle(x + size / 2, y + size / 2, size * 0.62f, fill)
            box.set(x, y, x + size, y + size)
            canvas.drawBitmap(icon, null, box, null)
            y += size + gap
        }
        if (icons.size > MAX_ICONS) {
            label.color = Color.WHITE
            label.textSize = size * 0.55f
            canvas.drawText("+${icons.size - MAX_ICONS}", x + size / 2, y + size * 0.4f, label)
        }
    }

    private companion object {
        const val PULSE_MS = 5000L
        const val MAX_ICONS = 6
    }
}

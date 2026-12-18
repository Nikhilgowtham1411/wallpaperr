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
import kotlin.math.cos
import kotlin.math.sin

/**
 * What sits on top of the lock picture besides the clock: a charging display while plugged in, and
 * one round app icon per app with a notification down the left edge, with a button that clears them
 * all. No notification text is read. With [demo] the charging display is always on (app preview).
 */
class LockExtras(private val context: Context, private val store: Store, private val demo: Boolean = false) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val clip = Path()
    private val box = RectF()
    private val appeared = HashMap<String, Long>()
    private var level = 0
    private var charging = false
    private var pulseAt = 0L
    private var animUntil = 0L

    /** Where the "clear all" button was drawn last, for taps. */
    private val clearBox = RectF()

    /** Reads the battery. Cheap, but not meant for every frame. */
    fun refresh() {
        val now = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val scale = now.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        level = now.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale
        val status = now.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
        charging = demo || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    /** Plays the charging animation for a few seconds, and pops the icons in one after another. */
    fun pulse() {
        refresh()
        pulseAt = SystemClock.uptimeMillis()
        appeared.clear()
        animUntil = pulseAt + LockState.notifications.size * STAGGER + POP_MS
    }

    private fun charge() = store.showCharging && charging
    fun animating() = SystemClock.uptimeMillis().let { it < animUntil || (charge() && it - pulseAt < PULSE_MS) }

    /** True when a tap at [x], [y] is on the "clear all notifications" button. */
    fun hitsClear(x: Float, y: Float) = !clearBox.isEmpty && RectF(clearBox).apply { inset(-clearBox.width() * 0.3f, -clearBox.height() * 0.3f) }.contains(x, y)

    fun draw(canvas: Canvas, w: Int, h: Int) {
        if (charge()) drawCharging(canvas, w, h)
        clearBox.setEmpty()
        if (store.notifIcons) drawIcons(canvas, w, h)
    }

    private fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    private fun bolt(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        path.reset()
        path.moveTo(cx + 0.15f * size, cy - 0.5f * size)
        path.lineTo(cx - 0.35f * size, cy + 0.05f * size)
        path.lineTo(cx - 0.02f * size, cy + 0.05f * size)
        path.lineTo(cx - 0.15f * size, cy + 0.5f * size)
        path.lineTo(cx + 0.35f * size, cy - 0.1f * size)
        path.lineTo(cx + 0.02f * size, cy - 0.1f * size)
        path.close()
        fill.color = color
        canvas.drawPath(path, fill)
    }

    private fun percent(canvas: Canvas, x: Float, y: Float, size: Float) {
        label.color = Color.WHITE
        label.textSize = size
        label.isFakeBoldText = true
        canvas.drawText("$level%", x, y, label)
        label.isFakeBoldText = false
    }

    private fun drawCharging(canvas: Canvas, w: Int, h: Int) {
        val color = store.color
        val cx = w / 2f
        val cy = h * 0.8f
        val r = w * 0.095f
        val t = (SystemClock.uptimeMillis() - pulseAt).coerceAtLeast(0)
        val live = t < PULSE_MS
        when (CHARGE_STYLES[store.chargeStyle.coerceIn(0, CHARGE_STYLES.size - 1)]) {
            "Orb" -> {
                val big = r * 1.2f
                ring.strokeWidth = w * 0.008f
                ring.color = color
                canvas.drawCircle(cx, cy, big, ring)
                clip.reset()
                clip.addCircle(cx, cy, big - ring.strokeWidth, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(clip)
                fill.color = alpha(color, 50)
                canvas.drawCircle(cx, cy, big, fill)
                val top = cy + big - 2 * big * level / 100f
                val phase = if (live) t / 350.0 else 0.0
                path.reset()
                path.moveTo(cx - big, cy + big)
                var x = cx - big
                while (x <= cx + big) {
                    path.lineTo(x, top + (sin((x - cx) / big * 5 + phase) * big * 0.05).toFloat())
                    x += big / 10
                }
                path.lineTo(cx + big, cy + big)
                path.close()
                fill.color = alpha(color, 170)
                canvas.drawPath(path, fill)
                canvas.restore()
                percent(canvas, cx, cy + r * 0.2f, r * 0.55f)
            }
            "Bar" -> {
                val bw = w * 0.4f
                val bh = w * 0.05f
                val left = cx - bw / 2
                box.set(left, cy - bh / 2, left + bw, cy + bh / 2)
                fill.color = alpha(color, 70)
                canvas.drawRoundRect(box, bh / 2, bh / 2, fill)
                box.right = left + maxOf(bh, bw * level / 100f)
                fill.color = color
                canvas.drawRoundRect(box, bh / 2, bh / 2, fill)
                if (live) {
                    canvas.save()
                    canvas.clipRect(box)
                    fill.color = alpha(Color.WHITE, 130)
                    val x = left + (t % 1100) / 1100f * bw
                    canvas.drawRect(x - bw * 0.05f, box.top, x + bw * 0.05f, box.bottom, fill)
                    canvas.restore()
                }
                bolt(canvas, cx - bw / 2 - bh * 0.9f, cy, bh * 1.5f, color)
                percent(canvas, cx, cy - bh * 1.1f, bh * 0.95f)
            }
            "Pulse" -> {
                fill.color = alpha(color, 80)
                canvas.drawCircle(cx, cy, r * 0.62f, fill)
                if (live) for (k in 0..2) {
                    val p = ((t + k * 530) % 1600) / 1600f
                    ring.strokeWidth = w * 0.006f
                    ring.color = alpha(color, ((1f - p) * 190).toInt())
                    canvas.drawCircle(cx, cy, r * (0.62f + 1.2f * p), ring)
                } else {
                    ring.strokeWidth = w * 0.005f
                    ring.color = alpha(color, 90)
                    canvas.drawCircle(cx, cy, r * 0.95f, ring)
                }
                bolt(canvas, cx, cy - r * 0.2f, r * 0.5f, Color.WHITE)
                percent(canvas, cx, cy + r * 0.38f, r * 0.34f)
            }
            "Bolt" -> {
                val glow = if (live) 0.65f + 0.35f * sin(t / 170.0).toFloat() else 0.7f
                for (k in 3 downTo 1) {
                    fill.color = alpha(color, (glow * 36 / k * 2).toInt())
                    canvas.drawCircle(cx, cy - r * 0.2f, r * (0.55f + 0.32f * k), fill)
                }
                bolt(canvas, cx, cy - r * 0.2f, r * 1.25f, color)
                percent(canvas, cx, cy + r * 0.85f, r * 0.42f)
            }
            else -> {
                ring.strokeWidth = w * 0.011f
                ring.color = alpha(color, 64)
                canvas.drawCircle(cx, cy, r, ring)
                box.set(cx - r, cy - r, cx + r, cy + r)
                ring.color = color
                canvas.drawArc(box, -90f, 360f * level / 100f, false, ring)
                if (live) {
                    val p = (t % 1600) / 1600f
                    ring.color = alpha(color, ((1f - p) * 140).toInt())
                    ring.strokeWidth = w * 0.006f
                    canvas.drawCircle(cx, cy, r * (1.1f + 0.7f * p), ring)
                    val a = Math.toRadians((t % 2200) / 2200.0 * 360 - 90)
                    fill.color = Color.WHITE
                    canvas.drawCircle(cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat(), w * 0.011f, fill)
                }
                bolt(canvas, cx, cy - r * 0.34f, r * 0.55f, color)
                percent(canvas, cx, cy + r * 0.62f, r * 0.5f)
            }
        }
    }

    private fun drawIcons(canvas: Canvas, w: Int, h: Int) {
        val icons = LockState.notifications
        val now = SystemClock.uptimeMillis()
        appeared.keys.retainAll(icons.map { it.pkg }.toSet())
        if (icons.isEmpty()) return
        val d = w * 0.1f
        val gap = d * 0.3f
        val x = w * 0.04f
        var y = h * 0.28f

        // One round button that clears every notification at once.
        val cr = d * 0.34f
        val ccx = x + d / 2
        clearBox.set(ccx - cr, y + d / 2 - cr, ccx + cr, y + d / 2 + cr)
        fill.color = 0x66000000
        canvas.drawCircle(ccx, y + d / 2, cr, fill)
        ring.strokeWidth = d * 0.06f
        ring.color = 0xCCFFFFFF.toInt()
        val k = cr * 0.4f
        canvas.drawLine(ccx - k, y + d / 2 - k, ccx + k, y + d / 2 + k, ring)
        canvas.drawLine(ccx + k, y + d / 2 - k, ccx - k, y + d / 2 + k, ring)
        y += d + gap

        icons.take(MAX_ICONS).forEachIndexed { i, icon ->
            val born = appeared.getOrPut(icon.pkg) { now }
            val start = maxOf(born, pulseAt + i * STAGGER)
            animUntil = maxOf(animUntil, start + POP_MS)
            val p = ((now - start).toFloat() / POP_MS).coerceIn(0f, 1f)
            if (now >= start) {
                // Springs a little past full size, then settles.
                val s = 1f + 2.70158f * (p - 1) * (p - 1) * (p - 1) + 1.70158f * (p - 1) * (p - 1)
                val cx = x + d / 2
                val cy = y + d / 2
                canvas.save()
                canvas.scale(s, s, cx, cy)
                fill.color = alpha(0x000000, (110 * p).toInt())
                canvas.drawCircle(cx, cy, d / 2, fill)
                ring.strokeWidth = d * 0.035f
                ring.color = alpha(Color.WHITE, (90 * p).toInt())
                canvas.drawCircle(cx, cy, d / 2, ring)
                clip.reset()
                clip.addCircle(cx, cy, d * 0.36f, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(clip)
                bitmapPaint.alpha = (255 * p).toInt()
                box.set(cx - d * 0.36f, cy - d * 0.36f, cx + d * 0.36f, cy + d * 0.36f)
                canvas.drawBitmap(icon.bitmap, null, box, bitmapPaint)
                canvas.restore()
                canvas.restore()
            }
            y += d + gap
        }
        if (icons.size > MAX_ICONS) {
            label.color = Color.WHITE
            label.textSize = d * 0.42f
            canvas.drawText("+${icons.size - MAX_ICONS}", x + d / 2, y - gap * 0.2f, label)
        }
    }

    companion object {
        val CHARGE_STYLES = listOf("Ring", "Orb", "Bar", "Pulse", "Bolt")
        private const val PULSE_MS = 5000L
        private const val POP_MS = 450L
        private const val STAGGER = 90L
        private const val MAX_ICONS = 6
    }
}

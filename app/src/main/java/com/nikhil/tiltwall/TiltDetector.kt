package com.nikhil.tiltwall

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Turns gravity readings into photo steps: left edge down = +1, right edge down = -1.
 * Tilt is measured from how the phone is being held, which may not be level (lying down, say);
 * that resting angle is followed slowly. One tilt gives one step, then the phone must come back.
 */
class TiltDetector(var threshold: Float = 16f) {
    private var armed = true
    private var fx = 0f
    private var fy = 0f
    private var fz = 0f
    private var rest = 0f
    private var seeded = false

    fun reset() { seeded = false; armed = true }

    fun feed(x: Float, y: Float, z: Float): Int {
        if (!seeded) {
            fx = x; fy = y; fz = z; seeded = true
            rest = roll()
            return 0
        }
        fx += SMOOTH * (x - fx)
        fy += SMOOTH * (y - fy)
        fz += SMOOTH * (z - fz)
        val roll = roll()
        val away = roll - rest
        if (!armed) {
            rest += FOLLOW_HELD * away
            if (abs(roll - rest) < threshold / 2) armed = true
            return 0
        }
        if (abs(away) < threshold) {
            rest += FOLLOW * away
            return 0
        }
        armed = false
        return if (away > 0) 1 else -1
    }

    private fun roll() = Math.toDegrees(atan2(fx.toDouble(), sqrt((fy * fy + fz * fz).toDouble()))).toFloat()

    private companion object {
        const val SMOOTH = 0.2f
        const val FOLLOW = 0.005f
        const val FOLLOW_HELD = 0.002f
    }
}

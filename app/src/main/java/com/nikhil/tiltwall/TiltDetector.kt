package com.nikhil.tiltwall

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Turns gravity readings into photo steps. Left edge down = +1, right edge down = -1.
 * One tilt gives one step; the phone must come back near level before the next.
 */
class TiltDetector(var threshold: Float = 22f) {
    private var armed = true
    private var fx = 0f
    private var fy = 0f
    private var fz = 0f
    private var seeded = false
    private var lastStep = -COOLDOWN_MS

    fun reset() { seeded = false; armed = true }

    fun feed(x: Float, y: Float, z: Float, timeMs: Long): Int {
        if (!seeded) {
            fx = x; fy = y; fz = z; seeded = true
            // Already tilted when the screen came on: wait until it is level again.
            armed = abs(roll()) < threshold / 2
            return 0
        }
        fx += SMOOTH * (x - fx)
        fy += SMOOTH * (y - fy)
        fz += SMOOTH * (z - fz)
        val roll = roll()
        if (!armed) {
            if (abs(roll) < threshold / 2) armed = true
            return 0
        }
        if (abs(roll) < threshold || timeMs - lastStep < COOLDOWN_MS) return 0
        armed = false
        lastStep = timeMs
        return if (roll > 0) 1 else -1
    }

    private fun roll() = Math.toDegrees(atan2(fx.toDouble(), sqrt((fy * fy + fz * fz).toDouble()))).toFloat()

    private companion object {
        const val SMOOTH = 0.25f
        const val COOLDOWN_MS = 500L
    }
}

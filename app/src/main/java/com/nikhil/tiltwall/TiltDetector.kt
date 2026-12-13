package com.nikhil.tiltwall

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Follows the roll of the phone. While tilting, [progress] runs from 0 towards +1 (left edge down,
 * next photo) or -1 (right edge down, previous photo). Reaching 1 commits one step, and the phone
 * must come back near level before another.
 */
class TiltDetector(var threshold: Float = 22f) {
    var progress = 0f
        private set
    private var armed = true
    private var fx = 0f
    private var fy = 0f
    private var fz = 0f
    private var seeded = false

    fun reset() { seeded = false; armed = true; progress = 0f }

    /** Returns +1 or -1 when a step is committed, otherwise 0. */
    fun feed(x: Float, y: Float, z: Float): Int {
        if (!seeded) {
            fx = x; fy = y; fz = z; seeded = true
            // Already tilted when the screen came on: wait until it is level again.
            armed = abs(roll()) < DEAD
            return 0
        }
        fx += SMOOTH * (x - fx)
        fy += SMOOTH * (y - fy)
        fz += SMOOTH * (z - fz)
        val roll = roll()
        if (!armed) {
            if (abs(roll) < DEAD * 2) armed = true
            return 0
        }
        if (abs(roll) >= threshold) {
            armed = false
            progress = 0f
            return if (roll > 0) 1 else -1
        }
        val t = ((abs(roll) - DEAD) / (threshold - DEAD)).coerceIn(0f, 1f)
        progress = if (roll > 0) t else -t
        return 0
    }

    private fun roll() = Math.toDegrees(atan2(fx.toDouble(), sqrt((fy * fy + fz * fz).toDouble()))).toFloat()

    private companion object {
        const val SMOOTH = 0.2f
        const val DEAD = 4f
    }
}

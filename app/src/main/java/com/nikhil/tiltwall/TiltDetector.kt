package com.nikhil.tiltwall

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Follows the roll of the phone, measured from how it is being held. [progress] tracks the hand:
 * 0 at rest, towards +1 with the left edge down (next photo), towards -1 with the right edge down.
 *
 * With [keep] on, a full tilt commits one step and the phone must come back before another.
 * With it off, nothing is committed: coming back to rest brings the first photo back.
 */
class TiltDetector(var threshold: Float = 18f, var keep: Boolean = true) {
    var progress = 0f
        private set
    private var armed = true
    private var fx = 0f
    private var fy = 0f
    private var fz = 0f
    private var rest = 0f
    private var seeded = false

    fun reset() { seeded = false; armed = true; progress = 0f }

    /** Returns +1 or -1 when a step is committed, otherwise 0. */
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
        rest += (if (abs(away) < DEAD) FOLLOW else FOLLOW_TILTED) * away
        if (!armed) {
            progress = 0f
            if (abs(roll - rest) < threshold / 3) armed = true
            return 0
        }
        if (keep && abs(away) >= threshold) {
            armed = false
            progress = 0f
            return if (away > 0) 1 else -1
        }
        val t = ((abs(away) - DEAD) / (threshold - DEAD)).coerceIn(0f, 1f)
        progress = if (away > 0) t else -t
        return 0
    }

    private fun roll() = Math.toDegrees(atan2(fx.toDouble(), sqrt((fy * fy + fz * fz).toDouble()))).toFloat()

    private companion object {
        const val SMOOTH = 0.25f
        const val DEAD = 3f
        const val FOLLOW = 0.01f
        const val FOLLOW_TILTED = 0.001f
    }
}

package com.nikhil.tiltwall

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Follows the roll of the phone, measured from how it is being held. [progress] tracks the hand,
 * 0 at rest and 1 at a full tilt, which commits one step; the phone must then come back.
 *
 * With [bothNext], a tilt to either side goes to the next photo, so rocking the phone walks through
 * all of them. Without it, left edge down is next and right edge down is previous.
 */
class TiltDetector(var threshold: Float = 18f, var bothNext: Boolean = true) {
    var progress = 0f
        private set
    private var armed = true
    private var fx = 0f
    private var fy = 0f
    private var fz = 0f
    private var rest = 0f
    private var seeded = false
    private var angle = 0f

    fun reset() { seeded = false; armed = true; progress = 0f; angle = 0f }

    /** How far the phone is currently turned from the way it is being held, in degrees. */
    var away = 0f
        private set

    /**
     * A gyroscope reading: turn rates in rad/s about the screen's long axis ([wy]) and about the axis
     * out of the screen ([wz]). This also sees an upright phone being turned left or right, which
     * gravity cannot. Positive angle means left edge down, the same as with [feed].
     */
    fun turn(wy: Float, wz: Float, seconds: Float): Int {
        angle += Math.toDegrees(((wz - wy) * seconds).toDouble()).toFloat()
        if (!seeded) { seeded = true; rest = angle }
        return follow(angle)
    }

    /** Returns +1 or -1 when a step is committed, otherwise 0. For phones without a gyroscope. */
    fun feed(x: Float, y: Float, z: Float): Int {
        if (!seeded) {
            fx = x; fy = y; fz = z; seeded = true
            rest = roll()
            return 0
        }
        fx += SMOOTH * (x - fx)
        fy += SMOOTH * (y - fy)
        fz += SMOOTH * (z - fz)
        return follow(roll())
    }

    private fun follow(now: Float): Int {
        away = now - rest
        // The still zone shrinks along with a small threshold, so little tilts keep their full travel.
        val dead = minOf(DEAD, threshold * 0.35f)
        rest += (if (abs(away) < dead) FOLLOW else FOLLOW_TILTED) * away
        if (!armed) {
            progress = 0f
            if (abs(now - rest) < threshold / 3) armed = true
            return 0
        }
        val direction = if (bothNext || away > 0) 1 else -1
        if (abs(away) >= threshold) {
            armed = false
            progress = 0f
            return direction
        }
        progress = direction * ((abs(away) - dead) / (threshold - dead)).coerceIn(0f, 1f)
        return 0
    }

    private fun roll() = Math.toDegrees(atan2(fx.toDouble(), sqrt((fy * fy + fz * fz).toDouble()))).toFloat()

    private companion object {
        const val SMOOTH = 0.3f
        const val DEAD = 4f
        const val FOLLOW = 0.01f
        const val FOLLOW_TILTED = 0.001f
    }
}

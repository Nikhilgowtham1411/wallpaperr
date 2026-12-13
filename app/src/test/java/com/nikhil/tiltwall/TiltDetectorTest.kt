package com.nikhil.tiltwall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class TiltDetectorTest {
    /** Holds the phone at a roll angle for one second and returns the steps produced. */
    private fun TiltDetector.hold(degrees: Double): List<Int> {
        val x = (9.81 * sin(Math.toRadians(degrees))).toFloat()
        val y = (9.81 * cos(Math.toRadians(degrees))).toFloat()
        return (1..50).map { feed(x, y, 0f) }.filter { it != 0 }
    }

    @Test fun leftTiltStepsOnceUntilLevelAgain() {
        val d = TiltDetector()
        assertEquals(emptyList<Int>(), d.hold(0.0))
        assertEquals(listOf(1), d.hold(35.0))
        assertEquals(emptyList<Int>(), d.hold(35.0))
        d.hold(0.0)
        assertEquals(listOf(1), d.hold(35.0))
    }

    @Test fun rightTiltStepsBack() {
        val d = TiltDetector()
        d.hold(0.0)
        assertEquals(listOf(-1), d.hold(-35.0))
    }

    @Test fun partialTiltBlendsAndFallsBack() {
        val d = TiltDetector()
        d.hold(0.0)
        assertEquals(emptyList<Int>(), d.hold(13.0))
        assertEquals(0.5f, d.progress, 0.02f)
        d.hold(-13.0)
        assertTrue(d.progress < -0.4f)
        d.hold(0.0)
        assertEquals(0f, d.progress, 0f)
    }

    @Test fun startingTiltedDoesNothing() {
        assertEquals(emptyList<Int>(), TiltDetector().hold(35.0))
    }
}

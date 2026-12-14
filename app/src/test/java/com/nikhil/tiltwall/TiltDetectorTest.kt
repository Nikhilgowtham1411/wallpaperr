package com.nikhil.tiltwall

import org.junit.Assert.assertEquals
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
        assertEquals(listOf(1), d.hold(30.0))
        assertEquals(emptyList<Int>(), d.hold(30.0))
        d.hold(0.0)
        assertEquals(listOf(1), d.hold(30.0))
    }

    @Test fun rightTiltStepsBack() {
        val d = TiltDetector()
        d.hold(0.0)
        assertEquals(listOf(-1), d.hold(-30.0))
    }

    @Test fun smallWobbleDoesNothing() {
        val d = TiltDetector()
        d.hold(0.0)
        assertEquals(emptyList<Int>(), d.hold(11.0) + d.hold(-11.0))
    }

    @Test fun worksWhenHeldAtAnAngle() {
        val d = TiltDetector()
        assertEquals(emptyList<Int>(), d.hold(30.0))
        assertEquals(listOf(1), d.hold(52.0))
        d.hold(30.0)
        assertEquals(listOf(-1), d.hold(8.0))
    }
}

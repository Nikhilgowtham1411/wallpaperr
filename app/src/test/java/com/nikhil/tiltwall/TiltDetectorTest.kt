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

    @Test fun progressFollowsTheHandBothWays() {
        val d = TiltDetector()
        d.hold(0.0)
        d.hold(8.0)
        val small = d.progress
        d.hold(14.0)
        assertTrue(small > 0.1f && d.progress > small + 0.2f)
        d.hold(0.0)
        assertEquals(0f, d.progress, 0.05f)
        d.hold(-12.0)
        assertTrue(d.progress < -0.3f)
    }

    @Test fun fullTiltStepsOnceUntilBack() {
        val d = TiltDetector()
        d.hold(0.0)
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

    @Test fun returnModeNeverCommits() {
        val d = TiltDetector(keep = false)
        d.hold(0.0)
        assertEquals(emptyList<Int>(), d.hold(30.0))
        assertEquals(1f, d.progress, 0f)
        d.hold(0.0)
        assertEquals(0f, d.progress, 0.1f)
    }

    @Test fun worksWhenHeldAtAnAngle() {
        val d = TiltDetector()
        assertEquals(emptyList<Int>(), d.hold(30.0))
        assertEquals(0f, d.progress, 0f)
        assertEquals(listOf(1), d.hold(54.0))
    }
}

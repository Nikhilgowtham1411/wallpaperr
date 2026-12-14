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

    @Test fun aSmallTiltIsEnoughAtTheDefaultSetting() {
        val d = TiltDetector(threshold = 9f)
        d.hold(0.0)
        assertEquals(listOf(1), d.hold(11.0))
    }

    /** Turns the phone about its long axis, then holds still; returns the steps produced. */
    private fun TiltDetector.twist(degrees: Double): List<Int> {
        val rate = (-Math.toRadians(degrees) / 0.5).toFloat()
        return (1..15).map { turn(rate, 0f, 1f / 30) }.plus((1..15).map { turn(0f, 0f, 1f / 30) }).filter { it != 0 }
    }

    @Test fun turningAnUprightPhoneChangesPhotosBothWays() {
        val d = TiltDetector(threshold = 14f)
        d.twist(0.0)
        assertEquals(listOf(1), d.twist(20.0))
        assertEquals(emptyList<Int>(), d.twist(-20.0))
        assertEquals(listOf(1), d.twist(-20.0))
    }

    @Test fun progressFollowsTheHand() {
        val d = TiltDetector()
        d.hold(0.0)
        d.hold(8.0)
        val small = d.progress
        d.hold(14.0)
        assertTrue(small > 0.1f && d.progress > small + 0.2f)
        d.hold(0.0)
        assertEquals(0f, d.progress, 0.05f)
    }

    @Test fun rockingGoesForwardEveryTime() {
        val d = TiltDetector()
        d.hold(0.0)
        val steps = (1..6).flatMap { d.hold(if (it % 2 == 0) -30.0 else 30.0) + d.hold(0.0) }
        assertEquals(List(6) { 1 }, steps)
    }

    @Test fun rightTiltStepsBackWhenChosen() {
        val d = TiltDetector(bothNext = false)
        d.hold(0.0)
        assertEquals(listOf(-1), d.hold(-30.0))
    }

    @Test fun worksWhenHeldAtAnAngle() {
        val d = TiltDetector()
        assertEquals(emptyList<Int>(), d.hold(30.0))
        assertEquals(0f, d.progress, 0f)
        assertEquals(listOf(1), d.hold(54.0))
    }
}

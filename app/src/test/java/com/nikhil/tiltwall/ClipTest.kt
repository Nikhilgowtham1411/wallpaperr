package com.nikhil.tiltwall

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipTest {
    @Test fun playsForwardsThenBackwardsWithoutRepeatingEnds() {
        val order = (0L until 10L).map { Store.pingPong(it, 4) }
        assertEquals(listOf(0, 1, 2, 3, 2, 1, 0, 1, 2, 3), order)
    }

    @Test fun aSinglePictureStaysPut() {
        assertEquals(0, Store.pingPong(99, 1))
    }
}

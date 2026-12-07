package com.sysadmindoc.snapcrop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Issue #5: precision mode starts when the finger holds still, not 0.8 s into every drag. */
class PrecisionHoldTest {
    @Test
    fun aStillFingerEngagesAfterTheHoldTime() {
        val hold = PrecisionHold(100f, 100f, 1_000L, stillRadius = 4f)

        assertFalse(hold.sample(101f, 100f, 1_400L))
        assertFalse(hold.engaged)
        assertEquals(400L, hold.millisUntilEngaged(1_400L))

        assertTrue(hold.sample(101f, 101f, 1_800L))
        assertTrue(hold.engaged)
        assertNull(hold.millisUntilEngaged(1_900L))
        assertFalse("reported once", hold.sample(101f, 101f, 2_600L))
    }

    @Test
    fun aMovingFingerNeverEngagesHoweverLongTheDragLasts() {
        val hold = PrecisionHold(0f, 0f, 0L, stillRadius = 4f)

        // 4.8 s of steady movement, 2 px every 16 ms.
        for (i in 1..300) assertFalse(hold.sample(0f, i * 2f, i * 16L))

        assertFalse(hold.engaged)
    }

    @Test
    fun aPauseInTheMiddleOfADragCountsFromThePause() {
        val hold = PrecisionHold(0f, 0f, 0L, stillRadius = 4f)
        for (i in 1..50) hold.sample(0f, i * 5f, i * 16L)
        assertFalse(hold.engaged)
        assertEquals("the finger stopped at 800 ms", 800L, hold.millisUntilEngaged(800L))

        assertFalse(hold.sample(0f, 251f, 1_500L))
        assertTrue(hold.sample(0f, 251f, 1_600L))
    }

    @Test
    fun aJumpAfterAGapIsMovementNotAHold() {
        // A busy main thread can deliver the next position late: far away means the finger moved.
        val hold = PrecisionHold(0f, 0f, 0L, stillRadius = 4f)

        assertFalse(hold.sample(0f, 60f, 900L))

        assertFalse(hold.engaged)
    }

    @Test
    fun theWaitRunningOutEngagesWithoutAPointerEvent() {
        val hold = PrecisionHold(0f, 0f, 0L, stillRadius = 4f)
        assertEquals(800L, hold.millisUntilEngaged(0L))

        hold.engage()

        assertTrue(hold.engaged)
        assertNull(hold.millisUntilEngaged(800L))
    }
}

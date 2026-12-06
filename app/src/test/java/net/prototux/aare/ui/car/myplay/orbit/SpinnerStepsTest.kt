package net.prototux.aare.ui.car.myplay.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** LB-10: the spinner turns once a second in whole steps, 12 frames a second rather than every frame. */
class SpinnerStepsTest {
    @Test fun twelveStepsATurn() {
        assertEquals(0f, SpinnerSteps.angle(0), 0f)
        assertEquals(0f, SpinnerSteps.angle(SpinnerSteps.STEP_MS - 1), 0f)
        assertEquals(30f, SpinnerSteps.angle(SpinnerSteps.STEP_MS), 0f)
        assertEquals(330f, SpinnerSteps.angle(SpinnerSteps.STEP_MS * 11), 0f)
        assertEquals("round again", 0f, SpinnerSteps.angle(SpinnerSteps.STEP_MS * 12), 0f)
    }

    @Test fun aboutATurnASecond() {
        assertEquals(83L, SpinnerSteps.STEP_MS)
        assertTrue(SpinnerSteps.STEP_MS * SpinnerSteps.PER_TURN in 990L..1_000L)
    }

    @Test fun neverBeforeTheStart() {
        assertEquals(0f, SpinnerSteps.angle(-500), 0f)
    }
}

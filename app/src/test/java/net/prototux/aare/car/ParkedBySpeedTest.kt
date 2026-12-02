package net.prototux.aare.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** SO-3: parked from the car's own speed: 0 held for 3 s; moving at once; unknown until it speaks. */
class ParkedBySpeedTest {
    @Test fun unknownUntilTheCarSendsASpeed() {
        val p = ParkedBySpeed()
        assertNull(p.parked(0))
        p.sample(null, 10)
        assertNull(p.parked(5_000))
    }

    @Test fun zeroHeldThreeSecondsIsParked() {
        val p = ParkedBySpeed()
        p.sample(0f, 1_000)
        assertEquals(false, p.parked(3_999))
        assertEquals(true, p.parked(4_000))
        // A standing 0 the car doesn't resend still counts.
        assertEquals(true, p.parked(60_000))
    }

    @Test fun anySpeedIsMovingAtOnce() {
        val p = ParkedBySpeed()
        p.sample(0f, 0)
        assertEquals(true, p.parked(5_000))
        p.sample(4f, 5_001)
        assertEquals(false, p.parked(5_001))
        // Stopping again needs a fresh 3 s.
        p.sample(0f, 6_000)
        assertEquals(false, p.parked(8_000))
        assertEquals(true, p.parked(9_000))
    }

    @Test fun creepingUnder1KmhIsStill() {
        val p = ParkedBySpeed()
        p.sample(0.4f, 0)
        p.sample(0.8f, 1_000)
        assertEquals(true, p.parked(3_000))
    }

    /** The Reviewer: a negative speed (reverse, on some head units) is moving, however long it lasts. */
    @Test fun reversingIsMoving() {
        val p = ParkedBySpeed()
        p.sample(-3f, 0)
        assertEquals(false, p.parked(10_000))
        p.sample(-0.5f, 10_000)
        assertEquals(true, p.parked(13_000))
    }
}

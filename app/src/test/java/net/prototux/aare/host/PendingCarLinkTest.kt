package net.prototux.aare.host

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** LB-3: a link sent before the car connects waits (in memory) for at most 10 minutes, once. */
class PendingCarLinkTest {
    @After fun letGo() {
        PendingCarLink.take(0)
        PendingCarLink.take(Long.MAX_VALUE / 2)
    }

    @Test fun opensWhenTheCarConnectsSoon() {
        PendingCarLink.hold("https://youtu.be/dQw4w9WgXcQ", 1_000)
        assertTrue(PendingCarLink.waiting)
        assertEquals("https://youtu.be/dQw4w9WgXcQ" to 1_000L, PendingCarLink.take(1_000 + 60_000))
        assertFalse(PendingCarLink.waiting)
        assertNull("only once", PendingCarLink.take(1_000 + 61_000))
    }

    @Test fun droppedAfterTenMinutes() {
        PendingCarLink.hold("https://youtu.be/dQw4w9WgXcQ", 1_000)
        assertNull(PendingCarLink.take(1_000 + CarVideo.WAIT_MS + 1))
        assertFalse("let go too", PendingCarLink.waiting)
    }

    @Test fun exactlyTenMinutesStillOpens() {
        PendingCarLink.hold("https://youtu.be/dQw4w9WgXcQ", 1_000)
        assertEquals("https://youtu.be/dQw4w9WgXcQ", PendingCarLink.take(1_000 + CarVideo.WAIT_MS)?.first)
    }

    @Test fun theNewestLinkWins() {
        PendingCarLink.hold("https://youtu.be/aaaaaaaaaaa", 1_000)
        PendingCarLink.hold("https://youtu.be/bbbbbbbbbbb", 2_000)
        assertEquals("https://youtu.be/bbbbbbbbbbb" to 2_000L, PendingCarLink.take(3_000))
    }

    @Test fun aClockFromBeforeTheShareDropsIt() {
        // elapsedRealtime restarts with the phone: a "now" before the share means a reboot in between.
        PendingCarLink.hold("https://youtu.be/dQw4w9WgXcQ", 50_000)
        assertNull(PendingCarLink.take(10_000))
    }

    @Test fun nothingHeld() {
        assertNull(PendingCarLink.take(1_000))
    }
}

package net.prototux.aare.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** DC-2: the car's Bluetooth offer set aside during a session reconnects right after it ends. */
class ReconnectAfterDropTest {
    @Test fun anOfferJustBeforeASilentEndReconnects() {
        // The owner's log: offer at 16:21:58, "head unit silent" at 16:21:59.
        assertTrue(ProjectionService.reconnectAfterDrop(true, "head unit silent for 20334 ms", offerAt = 1_000, endedAt = 2_000))
    }

    @Test fun notAfterTheUserStopped() {
        assertFalse(ProjectionService.reconnectAfterDrop(true, "stopped by phone", offerAt = 1_000, endedAt = 2_000))
    }

    @Test fun notForUsbOrAnOldOffer() {
        assertFalse(ProjectionService.reconnectAfterDrop(false, "read failed", offerAt = 1_000, endedAt = 2_000))
        assertFalse(ProjectionService.reconnectAfterDrop(true, "read failed", offerAt = 0, endedAt = ProjectionService.OFFER_KEEP_MS + 1))
    }
}

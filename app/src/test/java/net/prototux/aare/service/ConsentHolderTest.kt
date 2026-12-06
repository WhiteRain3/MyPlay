package net.prototux.aare.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** LB-7 (a late stop of a replaced consent) and LB-8 (the foreground types to try). */
class ConsentHolderTest {
    private class Token(val name: String) { override fun toString() = name }

    @Test fun aLateStopOfTheOldConsentKeepsTheNewOne() {
        val held = ConsentHolder<Token>()
        val old = Token("old")
        val new = Token("new")
        assertNull(held.replace(old))
        assertSame("the old one, to stop", old, held.replace(new))
        assertFalse(held.stopped(old))
        assertSame(new, held.current)
    }

    @Test fun theConsentHeldStopping() {
        val held = ConsentHolder<Token>()
        val t = Token("t")
        held.replace(t)
        assertTrue(held.stopped(t))
        assertNull(held.current)
        assertFalse("only once", held.stopped(t))
    }

    @Test fun aStopWhileBeingReplaced() {
        // The old consent's stop can come before the new one is held (cleared first, then stopped).
        val held = ConsentHolder<Token>()
        val old = Token("old")
        held.replace(old)
        assertSame(old, held.replace(null))
        assertFalse(held.stopped(old))
        val new = Token("new")
        held.replace(new)
        assertSame(new, held.current)
    }

    @Test fun replacingWithTheSameOneStopsNothing() {
        val held = ConsentHolder<Token>()
        val t = Token("t")
        held.replace(t)
        assertNull(held.replace(t))
    }

    private val device = 0x10
    private val projection = 0x20
    private val mic = 0x80
    private val location = 0x08

    @Test fun withTheConsentTheLastTryLeavesItsTypeOut() {
        assertEquals(
            listOf(device or projection or mic or location, device or projection or mic, device or projection or location, device or projection, device),
            foregroundAttempts(device, projection, true, mic, location),
        )
    }

    @Test fun withoutTheConsentNoProjectionType() {
        assertEquals(listOf(device or mic or location, device or mic, device or location, device), foregroundAttempts(device, projection, false, mic, location))
        assertEquals("no mic, no location", listOf(device), foregroundAttempts(device, projection, false, 0, 0))
        assertEquals(listOf(device or projection, device), foregroundAttempts(device, projection, true, 0, 0))
    }
}

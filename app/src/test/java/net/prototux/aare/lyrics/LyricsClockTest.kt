package net.prototux.aare.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** LY-1: the song's position carried on smoothly from the player's reports. */
class LyricsClockTest {
    @Test fun carriesOnWhilePlaying() {
        val c = LyricsClock(10_000, 1_000, 1f, playing = true, durationMs = 200_000)
        assertEquals(12_500, c.at(3_500))
        assertEquals(15_000, c.copy(speed = 2f).at(3_500))
        assertEquals(200_000, c.at(10_000_000)) // never past the end
    }

    @Test fun standsStillWhenPaused() {
        assertEquals(10_000, LyricsClock(10_000, 1_000, 0f, playing = false).at(9_000))
    }

    @Test fun aSeekIsAJump() {
        val c = LyricsClock(10_000, 1_000, 1f, true)
        assertFalse(c.jumped(LyricsClock(12_000, 3_000, 1f, true)))
        assertTrue(c.jumped(LyricsClock(60_000, 3_000, 1f, true)))
    }
}

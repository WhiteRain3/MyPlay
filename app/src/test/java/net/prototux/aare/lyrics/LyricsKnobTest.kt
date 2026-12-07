package net.prototux.aare.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** LY-1: the knob in the lyrics view. */
class LyricsKnobTest {
    private val lyrics = Lrc.parse("[00:01.00]a\n[00:05.00]b\n[00:09.00]c")

    @Test fun turnBrowsesThenFollowsAgain() {
        val k = LyricsKnob()
        k.turn(1, 1_000, 3, current = 0)
        assertEquals(1, k.shown(0, 2_000))
        k.turn(5, 2_000, 3, current = 0)
        assertEquals("never past the last", 2, k.shown(0, 3_000))
        assertEquals("follows again 5 s after", 0, k.shown(0, 7_000))
        assertNull(k.browse)
    }

    @Test fun pushJumpsToTheLineShown() {
        val k = LyricsKnob()
        k.turn(1, 0, 3, current = 0)
        k.pushDown(100)
        assertEquals(LyricsKnob.Action.Seek(5_000), k.pushUp(lyrics, current = 0, offsetMs = 0))
        k.pushDown(200)
        assertEquals("not browsing: the current line's start, with the nudge", LyricsKnob.Action.Seek(1_250), k.pushUp(lyrics, current = 0, offsetMs = 250))
    }

    @Test fun turnWhileHeldNudges() {
        val k = LyricsKnob()
        k.pushDown(0)
        assertEquals(LyricsKnob.Action.Nudge(250), k.turn(1, 10, 3, 0))
        assertEquals(LyricsKnob.Action.Nudge(-250), k.turn(-1, 20, 3, 0))
        assertEquals(LyricsKnob.Action.None, k.pushUp(lyrics, 0, 0))
    }

    @Test fun plainLyricsDontSeek() {
        val k = LyricsKnob()
        k.pushDown(0)
        assertEquals(LyricsKnob.Action.None, k.pushUp(Lrc.plain("a\nb"), 0, 0))
    }

    /** The Reviewer: a release without its push (the push that opened the lyrics) does nothing. */
    @Test fun aReleaseWithoutItsPushDoesNothing() {
        val k = LyricsKnob()
        assertEquals(LyricsKnob.Action.None, k.pushUp(lyrics, current = 1, offsetMs = 0))
        k.turn(1, 0, 3, current = 0)
        assertEquals(LyricsKnob.Action.None, k.pushUp(lyrics, current = 0, offsetMs = 0))
        assertNull("and browsing ends", k.browse)
    }
}

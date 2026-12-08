package net.prototux.aare.ui.car.myplay

import net.prototux.aare.lyrics.Lrc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** LY-2: the two lines by the song on the home. */
class HomeLyricsTest {
    private val l = Lrc.parse("[00:10.00]one\n[00:20.00]\n[00:30.00]three")

    @Test fun theLineSungAndTheNext() {
        assertEquals(HomeLyric("♪", "one"), HomeLyrics.lines(l, 5_000, 0))
        assertEquals(HomeLyric("one", ""), HomeLyrics.lines(l, 12_000, 0))
        assertEquals("a gap shows a note", HomeLyric("♪", "three"), HomeLyrics.lines(l, 25_000, 0))
        assertEquals(HomeLyric("three", ""), HomeLyrics.lines(l, 99_000, 0))
        // The nudge: lines 0.25 s later.
        assertEquals(HomeLyric("♪", "one"), HomeLyrics.lines(l, 10_100, 250))
    }

    @Test fun plainLyricsGiveNoLines() {
        assertNull(HomeLyrics.lines(Lrc.plain("a\nb"), 1_000, 0))
    }

    @Test fun theSongSlotSwapsItsLines() {
        val s = SongSlot("Title", "Artist", true, null)
        assertEquals("Title" to "Artist", s.lines)
        assertEquals("one" to "two", s.copy(lyric = HomeLyric("one", "two")).lines)
    }
}

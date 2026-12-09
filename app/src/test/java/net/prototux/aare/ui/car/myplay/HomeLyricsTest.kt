package net.prototux.aare.ui.car.myplay

import net.prototux.aare.lyrics.Lrc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** LY-2, LY-3: the home card's lines. */
class HomeLyricsTest {
    private val l = Lrc.parse("[00:10.00]one\n[00:20.00]\n[00:30.00]three")

    @Test fun theLineSungAndTheNextWithWords() {
        assertEquals(HomeLyric("one", "three"), HomeLyrics.lines(l, 12_000, 0))
        assertEquals(HomeLyric("three", ""), HomeLyrics.lines(l, 99_000, 0))
    }

    @Test fun theIntroIsAGapWhoseDotsFill() {
        assertEquals(HomeLyric("", "one", gap = true, dots = 1), HomeLyrics.lines(l, 1_000, 0))
        assertEquals(HomeLyric("", "one", gap = true, dots = 2), HomeLyrics.lines(l, 4_000, 0))
        assertEquals(HomeLyric("", "one", gap = true, dots = 3), HomeLyrics.lines(l, 9_000, 0))
    }

    @Test fun aBlankLineIsAGapToTheNextWords() {
        assertEquals(HomeLyric("", "three", gap = true, dots = 1), HomeLyrics.lines(l, 21_000, 0))
        assertEquals(HomeLyric("", "three", gap = true, dots = 3), HomeLyrics.lines(l, 29_500, 0))
    }

    @Test fun theNudgeStillMovesTheLines() {
        // Lines 0.25 s later: at 10.1 s the first line hasn't come yet.
        assertEquals(true, HomeLyrics.lines(l, 10_100, 250)!!.gap)
        assertEquals("one", HomeLyrics.lines(l, 10_300, 250)!!.current)
    }

    @Test fun plainLyricsGiveNoLines() {
        assertNull(HomeLyrics.lines(Lrc.plain("a\nb"), 1_000, 0))
    }
}

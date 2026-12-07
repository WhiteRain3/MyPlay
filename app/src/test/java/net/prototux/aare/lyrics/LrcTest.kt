package net.prototux.aare.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** LY-1: LRC parsing and the line at a moment. */
class LrcTest {
    @Test fun manyTimesOnALineTagsAndOffset() {
        val l = Lrc.parse("""
            [ar:Someone]
            [ti:Song]
            [offset:+500]
            [00:12.00][01:30.50]Chorus line
            [00:05.5]Intro
            [00:20.123]Third <00:20.50>word <00:21.00>times
            [00:25.00]
        """.trimIndent())
        assertTrue(l.synced)
        assertEquals(listOf(5_000L, 11_500L, 19_623L, 24_500L, 90_000L), l.lines.map { it.timeMs })
        assertEquals(listOf("Intro", "Chorus line", "Third word times", "", "Chorus line"), l.lines.map { it.text })
    }

    @Test fun plainWhenNoTimes() {
        val l = Lrc.parse("\n\nFirst\n\nSecond\n\n")
        assertFalse(l.synced)
        assertEquals(listOf("First", "", "Second"), l.lines.map { it.text })
    }

    @Test fun theCurrentLine() {
        val l = Lrc.parse("[00:01.00]a\n[00:05.00]b\n[00:09.00]c")
        assertEquals(-1, Lrc.current(l, 500))
        assertEquals(0, Lrc.current(l, 1_000))
        assertEquals(1, Lrc.current(l, 8_999))
        assertEquals(2, Lrc.current(l, 60_000))
        // A nudge of +0.25 s shows lines later.
        assertEquals(0, Lrc.current(l, 5_100, offsetMs = 250))
    }

    @Test fun proportionalForPlain() {
        val l = Lrc.plain("a\nb\nc\nd\ne")
        assertEquals(0, Lrc.proportional(l, 0, 100_000))
        assertEquals(2, Lrc.proportional(l, 50_000, 100_000))
        assertEquals(4, Lrc.proportional(l, 200_000, 100_000))
    }

    @Test fun nothingUsable() {
        assertTrue(Lrc.parse("[ar:x]\n[ti:y]").isEmpty)
        assertTrue(Lrc.parse("").isEmpty)
    }
}

package net.prototux.aare.dj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BeatGridTest {
    private val bent = BeatGrid(doubleArrayOf(1.0, 1.5, 2.1, 2.6, 3.0, 3.5), 1, 1, 1)

    @Test fun `there and back, also past the ends`() {
        for (g in listOf(BeatGrid.steady(0.4, 122.0), bent)) for (i in -20..80) {
            val b = i / 3.0
            assertEquals(b, g.beatAt(g.timeAt(b)), 1e-9)
        }
    }

    @Test fun `next beat, bar and phrase`() {
        val g = BeatGrid.steady(0.5, 120.0, bar = 2, phrase = 6)
        assertEquals(0, g.nextBeat(0.5))
        assertEquals(1, g.nextBeat(0.51))
        assertEquals(2, g.nextBar(0.6))
        assertEquals(6, g.nextBar(g.timeAt(2) + 0.01))
        assertEquals(6, g.nextPhrase(0.0))
        assertEquals(38, g.nextPhrase(g.timeAt(7)))
        assertTrue(g.startsBar(-2))
        assertTrue(g.startsPhrase(-26))
    }

    @Test fun `put right by hand`() {
        for (g in listOf(BeatGrid.steady(0.5, 100.0, bar = 3, phrase = 7), bent)) {
            val barTime = g.timeAt(g.bar)
            val d = g.doubled()
            assertEquals(g.bpm * 2, d.bpm, 1e-6)
            assertTrue(d.startsBar(Math.round(d.beatAt(barTime)).toInt()))
            assertEquals(Math.rint(d.beatAt(barTime)), d.beatAt(barTime), 1e-6)
            val h = g.halved()
            assertEquals("bar stays on a beat", Math.rint(h.beatAt(barTime)), h.beatAt(barTime), 1e-6)
            assertTrue(h.startsBar(Math.round(h.beatAt(barTime)).toInt()))
            assertTrue(g.barMoved(1).startsBar(g.bar + 1))
        }
    }

    @Test fun `half and double time go together`() {
        assertEquals(1.0, BeatGrid.beatsPerBeat(122.0, 126.0), 0.0)
        assertEquals(0.5, BeatGrid.beatsPerBeat(70.0, 140.0), 0.0)
        assertEquals(2.0, BeatGrid.beatsPerBeat(172.0, 88.0), 0.0)
    }
}

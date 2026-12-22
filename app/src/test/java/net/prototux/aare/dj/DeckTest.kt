package net.prototux.aare.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One deck: speed, loops and jumps. */
class DeckTest {
    private val rate = 48_000
    private val grid = BeatGrid.steady(0.5, 120.0)

    private fun clicks(bpm: Double = 120.0) = MadeUpSongs.clicks(bpm, 100, rate, 0.5, true).let { m ->
        LoadedSong("c", MemoryPcm(m.sound), SongAnalysis(m.seconds, 0.5, m.seconds, BeatGrid.steady(0.5, bpm), 1f, 0, 5, -14f, emptyList(), ByteArray(0)))
    }

    private fun Deck.hear(seconds: Double, at: (Int) -> Unit = {}): FloatArray {
        val out = FloatArray(2 * (seconds * rate).toInt() / 960 * 960)
        val buf = FloatArray(960)
        for (n in 0 until out.size step 960) { at(n / 2); buf.fill(0f); render(buf, 480); System.arraycopy(buf, 0, out, n, 960) }
        return out
    }

    private fun hits(x: FloatArray): List<Int> {
        val out = ArrayList<Int>()
        var i = 0
        while (i < x.size / 2) if (abs(x[2 * i]) > 0.02f) { out += i; i += rate / 10 } else i++
        return out
    }

    @Test fun `at its own speed the song comes out untouched`() {
        val m = MadeUpSongs.band(MadeUpSongs.steady(120.0, 12), rate)
        val d = Deck(rate, 480)
        d.load(LoadedSong("x", MemoryPcm(m.sound), null))
        d.play()
        val y = d.hear(5.0)
        for (i in 2000 until y.size) assertEquals(m.sound[i], y[i], 0f)
    }

    @Test fun `every beat in its place at every speed, for a whole song`() {
        for (speed in listOf(0.92, 0.95, 0.98, 0.99, 1.01, 1.02, 1.05, 1.08)) for (bpm in listOf(62.0, 120.0, 198.0)) {
            val d = Deck(rate, 480)
            d.load(clicks(bpm))
            d.speed(speed)
            d.play()
            val h = hits(d.hear(28.0))
            assertTrue(h.size > 20)
            for ((k, at) in h.withIndex()) {
                val want = (0.5 + k * 60 / bpm) / speed
                assertEquals("$bpm at $speed, beat $k", want * 1000, at / 48.0, 5.0)
            }
        }
    }

    @Test fun `the pitch stays when the speed changes much`() {
        val g = BeatGrid.steady(0.0, 120.0)
        val x = FloatArray(2 * rate * 30) { (0.3 * sin(2 * PI * 440 * (it / 2) / rate)).toFloat() }
        val d = Deck(rate, 480)
        d.load(LoadedSong("t", MemoryPcm(x), SongAnalysis(30.0, 0.0, 30.0, g, 1f, 0, 5, -14f, emptyList(), ByteArray(0))))
        d.speed(1.08)
        d.play()
        val y = d.hear(20.0)
        var up = 0
        for (i in 1 until y.size / 2) if (y[2 * i - 2] < 0 && y[2 * i] >= 0) up++
        assertEquals(440.0, up / 20.0, 1.5)
        // And its level hardly moves at the joins.
        for (k in 5 until 190) assertEquals(0.0, gainToDb(rms(y, k * 9600, k * 9600 + 9600) / rms(y, 9600, 96_000)), 0.6)
    }

    @Test fun `loops are exact and never break the beat`() {
        for (beats in listOf(1, 2, 4, 8)) for (speed in listOf(1.0, 1.06)) {
            val d = Deck(rate, 480)
            d.load(clicks())
            d.speed(speed)
            d.play()
            var line = -1.0
            val h = hits(d.hear(24.0) { n ->
                if (n == rate * 4) assertTrue(d.loop(beats))
                if (n == rate * 14) line = d.position
                if (n == rate * 16) d.endLoop()
            })
            for ((k, at) in h.withIndex()) assertEquals("$beats beats at $speed, click $k", (0.5 + k * 0.5) / speed * 1000, at / 48.0, 5.0)
            // Ten seconds in, the song has not gone past the loop.
            assertTrue("$line", line < 4 * speed + beats * 0.5 + 0.02)
            assertTrue("went on after it", d.position > line + 3)
        }
    }

    @Test fun `the beat count runs on through loops`() {
        val d = Deck(rate, 480)
        d.load(clicks())
        d.play()
        d.hear(3.0)
        d.loop(2)
        d.hear(10.0)
        assertEquals(grid.beatAt(13.0), d.beat, 0.01)
        assertEquals(0, d.loopBeats % 2)
        assertEquals(d.position, d.lineOf(d.beat) / rate - (d.line / rate - d.position), 1e-6)
    }

    @Test fun `jumps wait for the beat and land on it`() {
        val d = Deck(rate, 480)
        d.load(clicks())
        d.play()
        val h = hits(d.hear(12.0) { n -> if (n == rate * 3 + 4800) d.seek(grid.timeAt(40)) })
        for ((k, at) in h.withIndex()) assertEquals("click $k", 500.0 + k * 500, at / 48.0, 1.0)
        assertEquals(12.0 + grid.timeAt(40) - 3.5, d.position, 0.02)
    }

    @Test fun `seams do not click`() {
        val x = FloatArray(2 * rate * 20) { (0.3 * sin(2 * PI * 97 * (it / 2) / rate)).toFloat() }
        val own = 0.3 * 2 * PI * 97 / rate
        val d = Deck(rate, 480)
        d.load(LoadedSong("t", MemoryPcm(x), SongAnalysis(20.0, 0.0, 20.0, grid, 1f, 0, 5, -14f, emptyList(), ByteArray(0))))
        d.play()
        val y = d.hear(12.0) { n ->
            if (n == rate) d.loop(1)
            if (n == rate * 5) d.seek(9.13, onBeat = false)
            if (n == rate * 7) d.pause()
            if (n == rate * 8) d.play()
            if (n == rate * 9) d.speed(1.06, 0.02)
        }
        val worst = (1 until y.size / 2).maxOf { abs(y[2 * it] - y[2 * it - 2]) }
        assertTrue("$worst, the tone's own is $own", worst < own * 3)
    }

    @Test fun `coming back to its own speed is not heard`() {
        val x = FloatArray(2 * rate * 40) { (0.3 * sin(2 * PI * 97 * (it / 2) / rate)).toFloat() }
        val own = 0.3 * 2 * PI * 97 / rate
        val d = Deck(rate, 480)
        d.load(LoadedSong("t", MemoryPcm(x), SongAnalysis(40.0, 0.0, 40.0, grid, 1f, 0, 5, -14f, emptyList(), ByteArray(0))))
        d.speed(1.05)
        d.play()
        d.speed(1.0, 0.01)
        val y = d.hear(12.0)
        assertEquals(1.0, d.speed, 0.0)
        assertTrue((1 until y.size / 2).maxOf { abs(y[2 * it] - y[2 * it - 2]) } < own * 2.5)
        assertEquals("then it really is untouched", 0.0, d.stray, 0.0)
    }

    @Test fun `nothing is asked of a deck that cannot do it`() {
        val d = Deck(rate, 480)
        d.play()
        assertFalse(d.playing)
        assertFalse(d.loop(4))
        d.seek(3.0)
        assertFalse(d.render(FloatArray(960), 480))
        d.load(LoadedSong("n", MemoryPcm(FloatArray(2 * rate)), null))
        assertFalse("no beat, no loop", d.loop(4))
        d.speed(1.5)
        assertEquals(1.08, d.speed, 1e-9)
        d.play()
        d.hear(2.0)
        assertTrue(d.ended)
        assertFalse(d.playing)
    }
}

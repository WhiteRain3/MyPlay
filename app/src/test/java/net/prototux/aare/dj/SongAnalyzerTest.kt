package net.prototux.aare.dj

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finds the beat of made-up songs whose beats are known. */
class SongAnalyzerTest {
    private val rate = 22_050

    /** The tempo found over the tempo played: 1, or 2 or a half, which mix just as well. */
    private fun times(found: Double, played: Double) = doubleArrayOf(0.5, 1.0, 2.0).minBy { abs(found / played - it) }

    /** Milliseconds each played beat lies from the nearest one found (or halfway, for a grid at half speed). */
    private fun off(a: SongAnalysis, m: MadeUpSongs.Made): List<Double> {
        val g = a.grid!!
        val n = times(g.bpm, 60 * (m.beats.size - 1) / (m.beats.last() - m.beats.first()))
        return m.beats.map { t ->
            val b = if (n < 1) round(g.beatAt(t) * 2) / 2 else round(g.beatAt(t))
            abs(g.timeAt(b) - t) * 1000
        }.sorted()
    }

    @Test fun `steady songs from 60 to 200 BPM`() {
        var sure = 0
        for (bpm in listOf(60.0, 70.0, 77.5, 84.0, 93.3, 101.0, 110.0, 122.0, 128.0, 137.7, 150.0, 165.0, 174.0, 190.0, 200.0)) {
            val m = MadeUpSongs.band(MadeUpSongs.steady(bpm, 96), rate, bar = 1)
            val a = MadeUpSongs.analyse(m)
            // So plain a song may leave open which of its eighths are the beats; then it says so, but never that it knows nothing.
            assertTrue("$bpm: unsure, ${a.confidence}", a.confidence > 0.4)
            if (a.sure) sure++
            assertTrue("$bpm: not steady", a.grid!!.steady)
            assertEquals("$bpm", bpm, a.grid.bpm / times(a.grid.bpm, bpm), 0.05)
            assertTrue("$bpm: beats off by ${off(a, m).last()} ms", off(a, m).last() < 10)
        }
        assertTrue("$sure of 15", sure >= 12)
    }

    @Test fun `bars start on the first beat of the bar`() {
        for (bpm in listOf(93.3, 122.0, 137.7)) for (bar in 0..3) {
            val m = MadeUpSongs.band(MadeUpSongs.steady(bpm, 80), rate, bar = bar)
            val g = MadeUpSongs.analyse(m).grid!!
            assertTrue("$bpm, bar $bar", g.startsBar(round(g.beatAt(m.beats[bar])).toInt()))
        }
    }

    @Test fun `a drummer who drifts`() {
        var t = 0.3
        val beats = DoubleArray(150) { i -> t.also { t += 0.5 * (1 + 0.04 * sin(i / 18.0)) } }
        val m = MadeUpSongs.band(beats, rate)
        val a = MadeUpSongs.analyse(m)
        assertTrue(a.sure)
        assertFalse(a.grid!!.steady)
        assertTrue("worst ${off(a, m).last()}", off(a, m).last() < 12)
        assertTrue("95% ${off(a, m)[142]}", off(a, m)[142] < 8)
    }

    @Test fun `phrases and parts`() {
        // Two beats early, then 8 bars each of: chords, drums, all, chords, all, drums, all.
        val m = MadeUpSongs.band(MadeUpSongs.steady(126.0, 32 * 7 + 3), 44_100, bar = 2, parts = intArrayOf(0, 1, 2, 0, 2, 1, 2))
        val a = MadeUpSongs.analyse(m)
        val g = a.grid!!
        assertTrue(g.startsPhrase(round(g.beatAt(m.beats[2])).toInt()))
        assertEquals(m.beats[2 + 96], a.cue(SongAnalysis.Cue.Kind.BREAK)!!, 0.05)
        val full = a.cue(SongAnalysis.Cue.Kind.FULL)!!
        assertTrue("full at $full", full in m.beats[2 + 32] - 0.05..m.beats[2 + 64] + 0.05)
        assertTrue("ends ${a.end} of ${a.duration}", a.end in m.beats.last() - 0.7..a.duration)
    }

    @Test fun `no beat where there is none`() {
        for (seed in 1L..4L) {
            assertFalse("speech $seed", MadeUpSongs.analyse(MadeUpSongs.speech(40.0, rate, seed)).sure)
            assertFalse("free piano $seed", MadeUpSongs.analyse(MadeUpSongs.free(50.0, rate, 0.5, seed)).sure)
        }
        val r = Random(1)
        assertFalse("noise", MadeUpSongs.analyse(MadeUpSongs.Made(FloatArray(rate * 60) { (0.1 * r.nextGaussian()).toFloat() }, rate, doubleArrayOf())).sure)
        val silent = MadeUpSongs.analyse(MadeUpSongs.Made(FloatArray(rate * 30), rate, doubleArrayOf()))
        assertNull(silent.grid)
        assertFalse(silent.sure)
        assertEquals(-1, silent.key)
    }

    @Test fun `nothing, or next to nothing, is not a problem`() {
        for (n in listOf(0, 1, 100, 5000, rate, rate * 4)) {
            val a = MadeUpSongs.analyse(MadeUpSongs.Made(FloatArray(2 * n) { 0.3f * (it % 7 - 3) / 3 }, rate, doubleArrayOf()))
            assertFalse(a.sure)
        }
    }

    @Test fun `loudness of a tone is what the standard says`() {
        val tone = FloatArray(44_100 * 10) { (0.1 * sin(2 * PI * 1000 * (it / 2) / 44_100)).toFloat() }
        assertEquals(-20f, MadeUpSongs.analyse(MadeUpSongs.Made(tone, 44_100, doubleArrayOf())).loudness, 0.3f)
    }

    @Test fun `key of the chords A minor, F, C, G`() {
        val a = MadeUpSongs.analyse(MadeUpSongs.band(MadeUpSongs.steady(110.0, 64), rate))
        assertTrue("key ${a.key}", Keys.distance(a.key, 21) <= 0.5) // A minor, or C major with the same notes
    }

    @Test fun `any sample rate gives the same`() {
        for (r in listOf(16_000, 32_000, 44_100, 48_000)) {
            val m = MadeUpSongs.band(MadeUpSongs.steady(122.0, 64), r)
            val a = MadeUpSongs.analyse(m)
            assertEquals("$r", 122.0, a.grid!!.bpm, 0.05)
            assertTrue("$r: ${off(a, m).last()}", off(a, m).last() < 10)
            assertEquals("$r", m.seconds, a.duration, 0.02)
        }
    }

    @Test fun `a song cut to start just after its first beat`() {
        for (late in listOf(0.01, 0.02, 0.03, 0.04)) {
            val made = MadeUpSongs.band(MadeUpSongs.steady(126.0, 32 * 5), rate, parts = intArrayOf(2, 2, 0, 2, 2))
            val from = 2 * ((0.3 + late) * rate).toInt()
            val a = MadeUpSongs.analyse(MadeUpSongs.Made(made.sound.copyOfRange(from, made.sound.size), rate, made.beats))
            assertEquals(126.0, a.grid!!.bpm, 0.05)
            assertTrue("$late: ${a.cues}", a.cues.isNotEmpty())
        }
    }

    @Test fun `kept and read back`() {
        val a = MadeUpSongs.analyse(MadeUpSongs.band(MadeUpSongs.steady(126.0, 32 * 5), rate, parts = intArrayOf(0, 2, 2, 0, 2)))
        val bytes = a.toBytes()
        val b = SongAnalysis.fromBytes(bytes)
        assertNotNull(b)
        assertEquals(a.grid!!.bpm, b!!.grid!!.bpm, 1e-9)
        assertEquals(a.grid.phrase, b.grid.phrase)
        assertEquals(a.cues, b.cues)
        assertEquals(a.loudness, b.loudness)
        assertTrue(a.wave.contentEquals(b.wave))
        assertTrue("${bytes.size} bytes for ${a.duration} s", bytes.size < a.duration * 112 + 500)
        assertEquals(a.parts, b.parts)
        assertEquals(a.drive, b.drive)
        assertEquals(a.bars.count, b.bars.count)
        for (k in 0 until a.bars.count) assertEquals(a.bars.level(k), b.bars.level(k), 0.0)
        assertNull(SongAnalysis.fromBytes(bytes.copyOf(bytes.size / 2)))
        assertNull(SongAnalysis.fromBytes(ByteArray(0)))
        assertNull(SongAnalysis.fromBytes(ByteArray(300) { 7 }))
    }
}

package net.prototux.aare.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two decks worked by hand, offline: what comes out, sample by sample. Deck A clicks on the left, B on the right. */
class TwoDecksTest {
    private val rate = 48_000
    private val mixer = Mixer(rate)
    private val two = TwoDecks(mixer)
    private val auto = AutoDj(mixer)
    private val out = ArrayList<FloatArray>()
    private var frames = 0

    private fun clicks(id: String, bpm: Double, first: Double, left: Boolean, count: Int = 160, sure: Boolean = true): LoadedSong {
        val m = MadeUpSongs.clicks(bpm, count, rate, first, left)
        val b = 60 / bpm
        val cues = listOf(0, 16, 32, 64).map { SongAnalysis.Cue(SongAnalysis.Cue.Kind.FULL, first + it * b) }
        return LoadedSong(id, MemoryPcm(m.sound), SongAnalysis(m.seconds, first, m.beats.last() + b, BeatGrid.steady(first, bpm), if (sure) 1f else 0f, 0, 5, -14f, cues, ByteArray(0)))
    }

    private fun tone(id: String, hz: Double) = LoadedSong(id, MemoryPcm(FloatArray(2 * rate * 60) { (0.3 * sin(2 * PI * hz * (it / 2) / rate)).toFloat() }),
        SongAnalysis(60.0, 0.0, 60.0, BeatGrid.steady(0.0, 120.0), 1f, 0, 5, -14f, emptyList(), ByteArray(0)))

    private fun hear(seconds: Double, by: (FloatArray, Int) -> Unit = { x, n -> two.render(x, n) }): FloatArray {
        val n = (seconds * rate / 480).toInt()
        val all = FloatArray(n * 960)
        val buf = FloatArray(960)
        for (i in 0 until n) { by(buf, 480); buf.copyInto(all, i * 960) }
        out += all
        frames += n * 480
        return all
    }

    private fun hits(x: FloatArray, ear: Int): List<Int> {
        val l = ArrayList<Int>()
        var i = 0
        while (i < x.size / 2) if (abs(x[2 * i + ear]) > 0.004f) { l += i; i += rate / 6 } else i++
        return l
    }

    /** How far, in ms, each hit on the right is from the nearest on the left. */
    private fun apart(x: FloatArray): List<Double> {
        val l = hits(x, 0)
        return hits(x, 1).filter { it > l.first() - 2000 && it < l.last() + 2000 }.map { r -> l.minOf { abs(it - r) } / 48.0 }
    }

    private fun middle() = two.fade(10)

    @Test fun `a synced deck starts on the next beat, bar on bar, and stays there`() {
        two.load(Side.A, clicks("a", 122.0, 0.5, true))
        two.load(Side.B, clicks("b", 126.0, 0.25, false))
        middle()
        two.play(Side.A)
        hear(3.1)
        two.play(Side.B)
        assertTrue(two.waiting(Side.B))
        hear(0.6)
        assertFalse("within a beat", two.waiting(Side.B))
        assertTrue(two.locked)
        val off = apart(hear(20.0)).sorted()
        assertTrue("${off.size}", off.size > 35)
        assertTrue("worst ${off.last()} ms", off.last() <= 8 && off[(off.size * 0.95).toInt()] <= 5)
        val a = two.deck(Side.A)
        val b = two.deck(Side.B)
        val bars = a.grid!!.beatAt(a.position) - b.grid!!.beatAt(b.position)
        assertEquals("bar on bar", 0.0, abs(bars / 4 - Math.rint(bars / 4)), 0.03)
        assertEquals(122.0 / 126, b.speed, 0.002)
    }

    @Test fun `sync brings two decks together that play apart, and the speed of one moves both`() {
        two.load(Side.A, clicks("a", 122.0, 0.5, true))
        two.load(Side.B, clicks("b", 126.0, 0.25, false))
        middle()
        assertTrue(two.sync(Side.B)) // off
        assertFalse(two.sync)
        two.play(Side.A); hear(2.0); two.play(Side.B)
        hear(6.0)
        assertFalse(two.locked)
        assertEquals("each at its own speed", 1.0, two.deck(Side.B).speed, 0.0)
        assertTrue(two.sync(Side.B))
        hear(1.0)
        assertTrue(two.locked)
        assertTrue(apart(hear(8.0)).max() <= 8)
        // The leading deck: both go.
        two.tempo(Side.A, 8)
        hear(1.0)
        assertEquals(1.016, two.deck(Side.A).speed, 1e-6)
        assertTrue(two.locked)
        assertEquals(1.016 * 122 / 126, two.deck(Side.B).speed, 0.003)
        assertTrue(apart(hear(8.0)).max() <= 8)
        // Never past 8% for either.
        repeat(60) { two.tempo(Side.A, 1) }
        assertTrue(two.locked)
        hear(3.0)
        assertTrue(two.deck(Side.A).speed <= 1.08 && two.deck(Side.B).speed <= 1.08)
        // The other one: the lock lets go.
        two.tempo(Side.B, -2)
        assertFalse(two.locked || two.sync)
    }

    @Test fun `songs too far apart or without a beat are not synced`() {
        two.load(Side.A, clicks("a", 122.0, 0.5, true))
        two.load(Side.B, clicks("b", 96.0, 0.25, false))
        two.play(Side.A); hear(1.0); two.play(Side.B); hear(1.0)
        assertTrue(two.deck(Side.B).playing)
        assertFalse(two.locked)
        assertFalse(two.sync(Side.B))
        two.load(Side.B, clicks("c", 122.0, 0.25, false, sure = false))
        assertFalse(two.sync(Side.B))
        assertFalse(two.loop(Side.B, 4))
        two.play(Side.B)
        assertFalse("nothing to wait for", two.waiting(Side.B))
    }

    @Test fun `cues and loops never break the beat`() {
        two.load(Side.A, clicks("a", 122.0, 0.5, true))
        two.load(Side.B, clicks("b", 126.0, 0.25, false))
        middle()
        two.play(Side.A); hear(2.0); two.play(Side.B); hear(1.3)
        two.cueBy(Side.B, 1)
        two.cueBy(Side.B, 1) // before the first has happened: one further
        hear(2.0)
        assertEquals("near the third cue", 32.0, two.deck(Side.B).run { grid!!.beatAt(position) }, 7.0)
        for (beats in listOf(1, 2, 4, 8)) {
            assertTrue(two.loop(Side.B, beats))
            assertEquals(beats, two.deck(Side.B).loopBeats)
            val x = hear(6.0)
            assertTrue("loop $beats: ${apart(x).max()} ms", apart(x).max() <= 8)
        }
        assertTrue(two.loop(Side.A, 4))
        assertTrue(apart(hear(6.0)).max() <= 8)
        two.loop(Side.A, 4)
        two.loop(Side.B, 8)
        assertEquals(0, two.deck(Side.B).loopBeats)
        assertTrue(two.locked)
        two.cueBy(Side.B, -1)
        assertTrue(apart(hear(6.0)).max() <= 8)
    }

    @Test fun `on a deck that stands still a cue is exact`() {
        val s = clicks("a", 120.0, 0.5, true)
        two.load(Side.A, s)
        assertEquals(0.5, two.deck(Side.A).position, 1e-4)
        two.cue(Side.A, 2)
        assertEquals(16.5, two.deck(Side.A).position, 1e-4)
        two.cueBy(Side.A, 1)
        assertEquals(32.5, two.deck(Side.A).position, 1e-4)
        two.cueBy(Side.A, 1)
        assertEquals("no further one", 32.5, two.deck(Side.A).position, 1e-4)
        repeat(9) { two.cueBy(Side.A, -1) }
        assertEquals(0.5, two.deck(Side.A).position, 1e-4)
        assertFalse(two.playing)
    }

    @Test fun `the crossfader holds the level and the ends are silent`() {
        two.load(Side.A, tone("a", 440.0)); two.load(Side.B, tone("b", 554.0))
        two.play(Side.A); hear(0.5); two.play(Side.B); hear(1.0)
        val before = rms(hear(1.0), 0, 48_000)
        repeat(20) {
            two.fade(1)
            hear(0.1)
            assertEquals("at ${two.fader}", 0.0, gainToDb(rms(hear(1.0), 0, 96_000) / before), 0.8)
        }
        assertEquals(1.0, two.fader, 0.0)
        assertEquals(0f, two.deck(Side.A).low, 0f)
        two.fade(5)
        assertEquals(1.0, two.fader, 0.0)
    }

    @Test fun `a call holds both and they go on in step`() {
        two.load(Side.A, clicks("a", 122.0, 0.5, true)); two.load(Side.B, clicks("b", 126.0, 0.25, false))
        middle()
        two.play(Side.A); hear(2.0); two.play(Side.B); hear(2.0)
        two.hold()
        assertFalse(two.playing)
        hear(0.1)
        assertTrue(hear(0.5).all { abs(it) < 1e-6f })
        two.goOn()
        assertTrue(two.locked)
        assertTrue(apart(hear(6.0)).max() <= 8)
    }

    // ---- to and from Auto DJ ----

    private fun jumpiest(x: FloatArray): Float { var m = 0f; for (i in 2 until x.size) m = maxOf(m, abs(x[i] - x[i - 2])); return m }

    @Test fun `opening takes Auto DJ's songs as they play, without a gap`() {
        auto.start(tone("a", 440.0)); auto.queue(tone("b", 554.0))
        hear(3.0) { x, n -> auto.render(x, n) }
        two.open(auto)
        assertEquals(Side.A, two.louder)
        assertEquals("b", two.deck(Side.B).song!!.id)
        assertTrue(two.deck(Side.A).playing && !two.deck(Side.B).playing)
        assertNull(auto.now)
        hear(2.0)
        val all = FloatArray(out.sumOf { it.size }).also { a -> var o = 0; for (x in out) { x.copyInto(a, o); o += x.size } }
        assertTrue("level ${rms(all, 96_000 * 2, all.size)}", rms(all, 96_000 * 2, all.size) > 0.1)
        assertTrue("jump ${jumpiest(all)}", jumpiest(all) < 0.05)
    }

    private fun mixed(fade: Int) {
        two.load(Side.A, clicks("a", 122.0, 0.5, true)); two.load(Side.B, clicks("b", 126.0, 0.25, false))
        two.play(Side.A); hear(2.0); two.play(Side.B); hear(2.0)
        two.fade(fade); hear(1.0)
    }

    @Test fun `driving off in the middle of a fade - it is finished within 16 beats, still on the beat`() {
        mixed(8)
        two.turnFilter(Side.B, 4); two.turnEq(Side.A, Band.LOW, -10); two.loop(Side.B, 4)
        hear(1.0)
        val g = two.handOver(auto)
        assertEquals("a", g.now); assertEquals("b", g.next); assertTrue(g.mixing && g.playing)
        var over = false
        auto.onMixed = { over = true }
        val x = hear(16 * 60 / 122.0 + 0.1) { b, n -> auto.render(b, n) }
        assertTrue(over)
        assertTrue(apart(x.copyOf(x.size / 2)).max() <= 8)
        assertEquals("b", auto.now!!.id)
        assertTrue(auto.deck.playing && auto.deck.loopBeats == 0)
        assertEquals(1f, auto.deck.low, 0f); assertEquals(0f, auto.deck.filter, 0f)
        hear(60.0) { b, n -> auto.render(b, n) }
        assertEquals("back at its own speed", 1.0, auto.speed, 1e-6)
    }

    @Test fun `driving off when the new one is the louder already`() {
        mixed(14)
        val g = two.handOver(auto)
        assertEquals("b", g.now); assertEquals("a", g.last); assertNull(g.next)
        assertEquals("b", auto.now!!.id)
        two.stop()
    }

    @Test fun `driving off with one deck playing - it plays on and the other song comes next`() {
        two.load(Side.A, clicks("a", 122.0, 0.5, true)); two.load(Side.B, clicks("b", 126.0, 0.25, false))
        two.play(Side.B); two.fade(20); two.tempo(Side.B, 5); hear(3.0)
        val g = two.handOver(auto)
        assertEquals("b", g.now); assertEquals("a", g.next); assertFalse(g.mixing)
        auto.mixNow()
        hear(20.0) { b, n -> auto.render(b, n) }
        assertTrue(auto.now!!.id == "a" || auto.mixing)
    }

    @Test fun `driving off with only the faded-out deck playing - it is brought up within 4 beats`() {
        two.load(Side.A, tone("a", 440.0))
        two.play(Side.A); two.fade(20); hear(1.0)
        assertTrue(hear(0.5).all { abs(it) < 1e-4f })
        two.handOver(auto)
        val x = hear(3.0) { b, n -> auto.render(b, n) }
        assertTrue("level ${rms(x, 2 * 96_000, x.size)}", rms(x, 2 * 96_000, x.size) > 0.1)
        assertTrue("no jump", jumpiest(x) < 0.05)
    }

    @Test fun `driving off never starts sound`() {
        two.load(Side.A, clicks("a", 122.0, 0.5, true)); two.load(Side.B, clicks("b", 126.0, 0.25, false))
        val g = two.handOver(auto)
        assertFalse(g.playing)
        assertEquals("a", g.now)
        assertTrue(hear(3.0) { b, n -> auto.render(b, n) }.all { it == 0f })
        auto.resume()
        assertTrue(hear(3.0) { b, n -> auto.render(b, n) }.any { abs(it) > 0.1f })
        auto.stop()
        two.stop()
        val none = two.handOver(auto)
        assertNull(none.now)
        assertTrue(hear(1.0) { b, n -> auto.render(b, n) }.all { it == 0f })
    }

    @Test fun `there and back in the middle of Auto DJ's own mix`() {
        auto.style = MixStyle.SMOOTH
        auto.start(clicks("a", 122.0, 0.5, true, count = 80)); auto.queue(clicks("b", 126.0, 0.25, false))
        var guard = 0
        while (!(auto.mixing && auto.progress > 0.3) && guard++ < 100) hear(0.5) { b, n -> auto.render(b, n) }
        two.open(auto)
        assertTrue(two.locked)
        assertTrue(two.fader in 0.2..0.5)
        assertTrue(apart(hear(3.0)).max() <= 8)
        val g = two.handOver(auto)
        assertTrue(g.mixing); assertEquals("b", g.next)
        hear(10.0) { b, n -> auto.render(b, n) }
        assertEquals("b", auto.now!!.id)
        assertFalse(auto.mixing)
    }
}

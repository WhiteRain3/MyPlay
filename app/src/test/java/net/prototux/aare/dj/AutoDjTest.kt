package net.prototux.aare.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The whole engine, offline: what comes out, sample by sample. */
class AutoDjTest {
    private val rate = 48_000

    private fun clicks(id: String, bpm: Double, count: Int, first: Double, left: Boolean): LoadedSong {
        val m = MadeUpSongs.clicks(bpm, count, rate, first, left)
        val a = SongAnalysis(m.seconds, first, m.beats.last() + 60 / bpm, BeatGrid.steady(first, bpm), 1f, 0, 5, -14f, emptyList(), ByteArray(0))
        return LoadedSong(id, MemoryPcm(m.sound), a)
    }

    private fun tone(id: String, hz: Double, seconds: Double, a: SongAnalysis? = null) =
        LoadedSong(id, MemoryPcm(FloatArray(2 * (rate * seconds).toInt()) { (0.3 * sin(2 * PI * hz * (it / 2) / rate)).toFloat() }), a)

    private class Heard(val sound: FloatArray, val mixFrom: Int, val mixTo: Int)

    private fun hear(dj: AutoDj, seconds: Double, block: Int = 480, at: (Int) -> Unit = {}): Heard {
        val out = FloatArray(2 * (seconds * rate).toInt())
        val buf = FloatArray(2 * block)
        var n = 0
        var a = -1
        var b = -1
        while (n + block <= out.size / 2) {
            at(n)
            dj.render(buf, block)
            System.arraycopy(buf, 0, out, 2 * n, 2 * block)
            n += block
            if (dj.mixing && a < 0) a = n - block
            if (!dj.mixing && a >= 0 && b < 0) b = n
        }
        return Heard(out, a, b)
    }

    /** Where clicks start in one ear, in frames of the song's clock. */
    private fun hits(x: FloatArray, ear: Int, from: Int, to: Int, delay: Int, gap: Int): List<Double> {
        val out = ArrayList<Double>()
        var i = from + delay
        while (i < to) if (abs(x[2 * i + ear]) > 0.01f) { out += (i - delay).toDouble(); i += gap } else i++
        return out
    }

    @Test fun `122 and 126 BPM stay on one beat for the whole mix`() {
        for (style in MixStyle.entries) for ((bpmA, bpmB) in listOf(122.0 to 126.0, 126.0 to 122.0, 128.0 to 119.0, 124.0 to 124.0, 140.0 to 70.6)) {
            val mixer = Mixer(rate)
            val dj = AutoDj(mixer).apply { this.style = style }
            dj.start(clicks("a", bpmA, 100, 0.5, true))
            dj.queue(clicks("b", bpmB, 100, 0.25, false))
            val h = hear(dj, 58.0)
            assertTrue("$style $bpmA", h.mixFrom > 0 && h.mixTo > h.mixFrom)
            val beat = 60 * rate / bpmA
            val start = 0.0 // the first click of A is heard at the very start
            val each = if (bpmB < 80) beat * 2 else beat
            val a = hits(h.sound, 0, h.mixFrom, h.mixTo, mixer.delay, rate / 6).map { (it - start) / beat }.map { abs(it - Math.rint(it)) * beat / 48 }
            val b = hits(h.sound, 1, h.mixFrom, h.mixTo, mixer.delay, rate / 6).map { (it - start) / each }.map { abs(it - Math.rint(it)) * each / 48 }.sorted()
            assertTrue("$style: heard ${a.size} and ${b.size}", a.size >= style.beats * 0.7 && b.size >= style.beats * 0.7 * beat / each)
            assertTrue("$style $bpmA+$bpmB: A off by ${a.max()} ms", a.max() < 1.0)
            assertTrue("$style $bpmA+$bpmB: B 95% ${b[(b.size * 0.95).toInt()]} ms", b[(b.size * 0.95).toInt()] <= 5.0)
            assertTrue("$style $bpmA+$bpmB: B worst ${b.last()} ms", b.last() <= 8.0)
        }
    }

    @Test fun `the block size does not matter`() {
        fun run(block: Int): Pair<Float, Heard> {
            val dj = AutoDj(Mixer(rate))
            dj.start(clicks("a", 122.0, 80, 0.5, true))
            dj.queue(clicks("b", 126.0, 80, 0.25, false))
            val h = hear(dj, 40.0, block)
            return h.sound.maxOf { abs(it) } to h
        }
        val one = run(480)
        val two = run(1111)
        assertEquals(one.second.mixFrom.toDouble(), two.second.mixFrom.toDouble(), 1200.0)
        assertTrue(one.first <= 0.981f && two.first <= 0.981f)
    }

    @Test fun `now changes once a mix, at the middle, and the speed eases back`() {
        val dj = AutoDj(Mixer(rate))
        val said = ArrayList<String>()
        var mixed = 0
        dj.onNow = { said += it.id; assertTrue(dj.progress >= 0.5) }
        dj.onMixed = { mixed++ }
        dj.start(clicks("a", 122.0, 80, 0.5, true))
        dj.queue(clicks("b", 126.0, 200, 0.25, false))
        assertEquals("a", dj.now!!.id)
        hear(dj, 40.0)
        assertEquals(listOf("b"), said)
        assertEquals(1, mixed)
        assertTrue("still easing: ${dj.speed}", dj.speed in 0.968..0.9999)
        hear(dj, 35.0)
        assertEquals(1.0, dj.speed, 1e-9)
        assertTrue(dj.playing)
    }

    @Test fun `mix now takes over where the next phrase begins, pushed again at once`() {
        val dj = AutoDj(Mixer(rate)).apply { style = MixStyle.QUICK }
        dj.start(clicks("a", 120.0, 300, 0.5, true))
        dj.queue(clicks("b", 126.0, 300, 0.25, false))
        var asked = -1
        var said = Double.NaN
        val h = hear(dj, 40.0) { n -> if (asked < 0 && n >= 5 * rate) { asked = n; dj.mixNow(); said = dj.untilOver; assertEquals(MixPlace.PHRASE, dj.place) } }
        val wait = (h.mixFrom - asked) / 48_000.0
        assertTrue("started $wait s later, said $said", wait in 0.0..TransitionPlanner.LATEST && said >= 5 && wait < said)
        assertEquals("b", dj.now!!.id)
        assertTrue(dj.next == null && !dj.mixing)
        dj.mixNow()
        assertFalse(dj.mixing)

        val again = AutoDj(Mixer(rate)).apply { style = MixStyle.QUICK }
        again.start(clicks("a", 120.0, 300, 0.5, true))
        again.queue(clicks("b", 126.0, 300, 0.25, false))
        asked = -1
        hear(again, 20.0) { n -> if (asked < 0 && n >= 5 * rate) { asked = n; again.mixNow(); again.mixNow(); assertEquals("b", again.now!!.id); assertEquals(0.25, again.position, 0.01) } }
        assertEquals(15.25, again.position, 0.05)
    }

    @Test fun `a change at once does not click`() {
        val dj = AutoDj(Mixer(rate))
        val a = tone("a", 300.0, 20.0)
        dj.start(a)
        dj.queue(tone("b", 300.0, 20.0))
        val h = hear(dj, 4.0) { n -> if (n == 2 * rate) dj.cut() }
        fun steep(from: Int, to: Int) = (from until to).maxOf { abs(h.sound[2 * it + 2] - h.sound[2 * it]) }
        val steepest = steep(rate, 2 * rate - 480)
        assertTrue("${steep(2 * rate - 480, 3 * rate)} against $steepest", steep(2 * rate - 480, 3 * rate) < 2.1f * steepest)
        assertEquals("b", dj.now!!.id)
        // Paused, nothing changes.
        dj.queue(a)
        dj.pause()
        dj.cut()
        assertEquals("b", dj.now!!.id)
    }

    @Test fun `two loud songs do not clip and the level holds`() {
        val g = BeatGrid.steady(0.0, 120.0)
        fun s(id: String, hz: Double) = tone(id, hz, 60.0, SongAnalysis(60.0, 0.0, 60.0, g, 1f, 0, 5, -8f, emptyList(), ByteArray(0)))
        val dj = AutoDj(Mixer(rate))
        dj.start(s("a", 440.0))
        dj.queue(s("b", 554.0))
        val h = hear(dj, 60.0)
        assertTrue(h.sound.maxOf { abs(it) } <= 0.981f)
        val before = rms(h.sound, 2 * rate, 4 * rate)
        var i = h.mixFrom
        while (i + rate / 2 < h.mixTo) {
            assertEquals("at ${i / 48_000.0}", 0.0, gainToDb(rms(h.sound, 2 * i, 2 * i + rate) / before), 0.7)
            i += rate / 2
        }
    }

    @Test fun `songs without a beat are faded over 4 seconds`() {
        val dj = AutoDj(Mixer(rate))
        dj.start(tone("a", 300.0, 12.0))
        dj.queue(tone("b", 500.0, 12.0))
        val h = hear(dj, 19.0)
        assertEquals(8.0, h.mixFrom / 48_000.0, 0.02)
        assertEquals(12.0, h.mixTo / 48_000.0, 0.03)
        assertEquals("b", dj.now!!.id)
    }

    @Test fun `silent until started, after pause and after the last song`() {
        val dj = AutoDj(Mixer(rate))
        assertEquals(0f, hear(dj, 0.5).sound.maxOf { abs(it) }, 0f)
        dj.queue(tone("a", 300.0, 3.0))
        dj.mixNow()
        dj.resume()
        assertEquals("a queued song alone starts nothing", 0f, hear(dj, 0.5).sound.maxOf { abs(it) }, 0f)
        var ended = 0
        dj.onEnd = { ended++ }
        dj.start(tone("a", 300.0, 3.0))
        assertTrue(hear(dj, 1.0).sound.maxOf { abs(it) } > 0.1f)
        dj.pause()
        val at = dj.position
        hear(dj, 0.1)
        assertEquals(0f, hear(dj, 1.0).sound.maxOf { abs(it) }, 0f)
        assertEquals("a pause keeps the place", at, dj.position, 0.03)
        dj.resume()
        hear(dj, 3.0)
        assertEquals(1, ended)
        assertFalse(dj.playing)
        assertEquals(0f, hear(dj, 0.5).sound.maxOf { abs(it) }, 0f)
    }

    @Test fun `pausing in the middle of a mix keeps both in step`() {
        val mixer = Mixer(rate)
        val dj = AutoDj(mixer)
        dj.style = MixStyle.LONG // so that it is not over while listening
        dj.start(clicks("a", 122.0, 80, 0.5, true))
        dj.queue(clicks("b", 126.0, 80, 0.25, false))
        while (dj.progress < 0.3) hear(dj, 0.05)
        dj.pause()
        hear(dj, 2.0)
        dj.resume()
        val part = hear(dj, 8.0)
        val a = hits(part.sound, 0, 0, 7 * rate, mixer.delay, rate / 6)
        val b = hits(part.sound, 1, 0, 7 * rate, mixer.delay, rate / 6)
        assertTrue(a.size > 8 && b.size > 8)
        for (t in b) assertTrue("off by ${a.minOf { abs(it - t) } / 48} ms", a.minOf { abs(it - t) } < 8 * 48)
    }

    @Test fun `a next song that is still being decoded waits`() {
        val whole = clicks("b", 126.0, 200, 0.25, false)
        var ready = 0L
        val slow = object : Pcm {
            override val frames get() = whole.pcm.frames
            override val ready get() = ready
            override fun read(at: Long, dst: FloatArray, dstFrame: Int, n: Int) { check(at + n <= ready); whole.pcm.read(at, dst, dstFrame, n) }
        }
        val dj = AutoDj(Mixer(rate)).apply { style = MixStyle.QUICK }
        dj.start(clicks("a", 122.0, 200, 0.5, true))
        dj.queue(LoadedSong("b", slow, whole.analysis))
        dj.mixNow()
        hear(dj, 6.0)
        assertFalse(dj.mixing)
        assertEquals("a", dj.now!!.id)
        ready = whole.pcm.frames
        hear(dj, 26.0)
        assertEquals("b", dj.now!!.id)
    }
}

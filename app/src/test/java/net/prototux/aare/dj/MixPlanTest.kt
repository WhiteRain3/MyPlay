package net.prototux.aare.dj

import kotlin.math.abs
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MixPlanTest {
    private fun song(bpm: Double, seconds: Double = 240.0, first: Double = 0.4, sure: Float = 1f, cues: List<SongAnalysis.Cue> = emptyList(), grid: BeatGrid = BeatGrid.steady(first, bpm)) =
        SongAnalysis(seconds, first, seconds - 0.5, grid, sure, 0, 5, -14f, cues, ByteArray(0))

    private fun plan(a: SongAnalysis?, b: SongAnalysis?, style: MixStyle = MixStyle.SMOOTH, from: Double = 30.0, speed: Double = 1.0, soon: Boolean = false) =
        MixPlanner.plan(a, a?.duration ?: 200.0, b, b?.duration ?: 200.0, from, speed, style, soon)

    private fun onPhrase(s: SongAnalysis, t: Double) = s.grid!!.let { g ->
        val b = g.beatAt(t)
        abs(b - Math.rint(b)) < 1e-6 && g.startsPhrase(Math.rint(b).toInt())
    }

    @Test fun `on a phrase of both, over before the song is`() {
        for (style in MixStyle.entries) for (bpm in listOf(118.0, 122.0, 126.0, 61.0, 250.0)) {
            val a = song(122.0)
            val b = song(bpm)
            val p = plan(a, b, style)
            assertTrue("$style $bpm", p.matched)
            assertEquals(style, p.style)
            assertEquals(style.beats, p.beats)
            assertTrue(onPhrase(a, p.start))
            assertTrue(onPhrase(b, p.entry))
            assertTrue(p.start + p.seconds <= a.end + 0.06)
            assertTrue("late in the song", p.start + p.seconds > a.end - 40)
            assertEquals(style.beats * 60 / 122.0, p.seconds, 1e-6)
        }
    }

    @Test fun `never past 8 percent`() {
        for (i in 0..200) {
            val bpm = 90 + i * 0.5
            val p = plan(song(126.0), song(bpm))
            val need = 126.0 / bpm
            if (p.matched) assertTrue("$bpm", abs(p.speed - 1) <= 0.08)
            assertEquals("$bpm", doubleArrayOf(need, need / 2, need * 2).any { abs(it - 1) < 0.08 - 1e-9 }, p.matched)
        }
        // A song that speeds up past the limit halfway through the mix.
        val beats = DoubleArray(200).also { x -> x[0] = 0.4; for (i in 1 until 200) x[i] = x[i - 1] + if (i < 20) 0.47 else 0.40 }
        assertFalse(plan(song(126.0), song(0.0, 90.0, grid = BeatGrid(beats, 1, 0, 0))).beats >= 32)
        // The playing song's own change of speed counts too.
        assertTrue(plan(song(126.0), song(120.0), speed = 1.0).matched)
        assertFalse(plan(song(126.0), song(120.0), speed = 1.05).matched)
    }

    @Test fun `too far apart it is a quick cut, bar on bar, both at their own speed`() {
        val a = song(126.0)
        val b = song(100.0)
        val p = plan(a, b, MixStyle.LONG)
        assertFalse(p.matched)
        assertEquals(1.0, p.speed, 0.0)
        assertEquals(60 / 126.0, p.seconds, 1e-6)
        assertTrue(onPhrase(a, p.start + p.seconds))
        assertTrue(onPhrase(b, p.entry + p.seconds))
    }

    @Test fun `no sure beat, a plain fade of 4 seconds`() {
        for ((a, b) in listOf(song(126.0, sure = 0.2f) to song(126.0), song(126.0) to song(126.0, sure = 0f), null to null, song(120.0) to null)) {
            val p = plan(a, b)
            assertFalse(p.matched)
            assertEquals(4.0, p.seconds, 0.01)
            assertEquals((a?.end ?: 200.0), p.start + 4.0, 0.01)
        }
    }

    @Test fun `no room steps down to a shorter style`() {
        val a = song(120.0, seconds = 100.0)
        assertEquals(MixStyle.LONG, plan(a, song(120.0), MixStyle.LONG, from = 60.0).style)
        assertEquals(MixStyle.SMOOTH, plan(a, song(120.0), MixStyle.LONG, from = 75.0).style)
        assertEquals(MixStyle.QUICK, plan(a, song(120.0), MixStyle.LONG, from = 90.0).style)
        assertTrue(plan(a, song(120.0), MixStyle.LONG, from = 90.0).matched)
        val last = plan(a, song(120.0), MixStyle.LONG, from = 98.8)
        assertFalse(last.matched)
        assertTrue(last.start >= 98.8 && last.start + last.seconds < 100.1)
        // A next song too short for a long blend.
        assertTrue(plan(song(120.0), song(120.0, seconds = 20.0), MixStyle.LONG).style != MixStyle.LONG)
    }

    @Test fun `mix now takes the next bar`() {
        val a = song(120.0)
        val p = plan(a, song(124.0), from = 61.3, soon = true)
        val g = a.grid!!
        assertTrue(g.startsBar(Math.rint(g.beatAt(p.start)).toInt()))
        assertTrue(p.start - 61.3 in 0.0..2.0)
        val cut = plan(a, song(100.0), from = 61.3, soon = true)
        assertTrue(cut.start - 61.3 in 0.0..4.0)
    }

    @Test fun `the full part arrives as the mix ends, and a quiet ending is used`() {
        val g = BeatGrid.steady(0.4, 120.0)
        val b = song(120.0, cues = listOf(SongAnalysis.Cue(SongAnalysis.Cue.Kind.FULL, g.timeAt(96))))
        assertEquals(g.timeAt(64), plan(song(120.0), b).entry, 1e-6)
        assertEquals(g.timeAt(32), plan(song(120.0), b, MixStyle.LONG).entry, 1e-6)
        val a = song(120.0, cues = listOf(SongAnalysis.Cue(SongAnalysis.Cue.Kind.OUTRO, g.timeAt(320))))
        assertEquals(g.timeAt(320), plan(a, song(120.0)).start, 1e-6)
    }

    @Test fun `the same power all the way, and one bass at a time`() {
        val mixer = Mixer(48_000)
        for (style in MixStyle.entries) for (matched in listOf(true, false)) {
            val p = MixPlan(0.0, 0.0, style, matched, style.beats, 1.0, 1.0, 10.0)
            var both = 0
            var was = FloatArray(6)
            for (i in 0..1000) {
                MixCurve.apply(i / 1000.0, p, mixer.a, mixer.b)
                val now = floatArrayOf(mixer.a.low, mixer.a.mid, mixer.a.high, mixer.b.low, mixer.b.mid, mixer.b.high)
                for (k in 0..2) assertEquals(0.0, 10 * Math.log10(now[k].toDouble().pow(2) + now[k + 3].toDouble().pow(2)), 0.5)
                if (now[0] > 0.05f && now[3] > 0.05f) both++
                if (i > 0) for (k in 0..5) {
                    assertTrue("$style jumps", abs(now[k] - was[k]) < 0.04)
                    assertTrue("$style turns back", if (k < 3) now[k] <= was[k] + 1e-6 else now[k] >= was[k] - 1e-6)
                } else assertTrue(now[0] == 1f && now[1] == 1f && now[2] == 1f && now[3] == 0f && now[4] == 0f && now[5] == 0f)
                was = now
            }
            assertTrue(was[0] < 1e-6 && was[1] < 1e-6 && was[2] < 1e-6 && was[3] == 1f && was[4] == 1f && was[5] == 1f)
            // Both basses only while they change hands: a bar, or a beat of a quick cut.
            val bar = when { !matched -> 0.2; style == MixStyle.QUICK -> 0.25; else -> 4.0 / style.beats }
            assertTrue("$style: $both", both <= bar * 1000 + 1)
        }
    }

    @Test fun `smart order`() {
        fun s(id: String, artist: String?, bpm: Double, key: Int, energy: Int) = SongOrder.Song(id, artist, bpm, key, energy)
        val now = s("now", "X", 124.0, 0, 6)
        val left = listOf(
            s("fast", "A", 150.0, 0, 6), s("same artist", "x", 124.0, 0, 6), s("near", "B", 127.0, 7, 6),
            s("wrong key", "C", 124.0, 6, 6), s("calm", null, 123.0, 0, 1), s("half", "D", 62.0, 1, 9),
        )
        assertEquals("fast", SongOrder.next(now, left, SongOrder.Lead.LISTED)!!.id)
        assertEquals("near", SongOrder.next(now, left, SongOrder.Lead.SMART)!!.id)
        assertEquals("wrong key", SongOrder.next(now, left.filter { it.id != "half" }, SongOrder.Lead.SPEED)!!.id)
        assertEquals("fast", SongOrder.next(now, left.filter { it.id in setOf("fast", "same artist") }, SongOrder.Lead.SMART)!!.id)
        assertEquals("same artist", SongOrder.next(now, left.filter { it.id == "same artist" }, SongOrder.Lead.SMART)!!.id)
        assertNull(SongOrder.next(now, emptyList(), SongOrder.Lead.SMART))
        assertEquals(0.5, Keys.distance(0, 21), 0.0) // C major and A minor
        assertEquals(1.0, Keys.distance(0, 7), 0.0) // C and G
        assertEquals(6.0, Keys.distance(0, 6), 0.0)
    }
}

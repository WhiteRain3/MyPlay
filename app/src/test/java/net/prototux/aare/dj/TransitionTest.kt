package net.prototux.aare.dj

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The DJ's moves: which one is taken, and what comes out of the decks. */
class TransitionTest {
    private val rate = 48_000

    /** A song on paper: [parts] in bars. Sung where [sung] says, by bar. */
    private fun paper(bpm: Double, key: Int = 21, energy: Int = 6, parts: List<Pair<Part.Kind, Int>> = usual, sung: (Int) -> Boolean = { false }): SongAnalysis {
        val n = parts.sumOf { it.second }
        val kinds = parts.flatMap { p -> List(p.second) { p.first } }
        fun full(k: Int) = kinds[k] == Part.Kind.VERSE || kinds[k] == Part.Kind.PEAK
        val data = ByteArray(n * Bars.WIDTH) { i ->
            val k = i / Bars.WIDTH
            when (i % Bars.WIDTH) {
                0 -> if (full(k)) 195 else 150 // -15 dB, -30 dB
                1 -> if (full(k)) 186 else 174
                2 -> if (full(k)) 165 else 150
                3 -> if (full(k)) 120 else 40
                4 -> 200
                5 -> if (sung(k)) 250 else 3
                else -> 128
            }.toByte()
        }
        var at = 0
        val list = parts.map { (kind, bars) -> Part(kind, at, 4 * bars, if (kind == Part.Kind.PEAK) 10 else if (kind == Part.Kind.VERSE) 8 else 4).also { at += 4 * bars } }
        val g = BeatGrid.steady(0.1, bpm)
        val end = g.timeAt(4 * n)
        return SongAnalysis(end + 0.2, 0.1, end, g, 1f, key, energy, -13.5f, emptyList(), ByteArray(0), Bars(0, data), list)
    }

    private val usual = listOf(Part.Kind.INTRO to 8, Part.Kind.VERSE to 16, Part.Kind.PEAK to 16, Part.Kind.BREAK to 8, Part.Kind.PEAK to 16, Part.Kind.OUTRO to 8)

    private fun plan(a: SongAnalysis, b: SongAnalysis, style: MixStyle = MixStyle.SMOOTH, from: Double = 20.0, soon: Soon = Soon.NO) = TransitionPlanner(a, b, style).plan(from, soon = soon)!!

    @Test fun `songs that go together are blended, others are not`() {
        val a = paper(124.0)
        for (bpm in listOf(120.0, 124.0, 128.0)) {
            val t = plan(a, paper(bpm))
            assertTrue("$bpm: ${t.move} ${t.why}", t.locked)
            assertEquals(bpm / 124, t.speedTo, 1e-6)
        }
        assertEquals(Move.ECHO_OUT, plan(a, paper(100.0)).move)
        assertEquals(Move.ECHO_OUT, plan(a, paper(150.0, key = 6)).move)
        // Half as fast goes with it all the same.
        assertTrue(plan(a, paper(62.5)).locked)
        assertEquals(0.5, plan(a, paper(62.5)).perBeat, 0.0)
        for (style in MixStyle.entries) for (bpm in listOf(112.0, 136.0, 90.0)) assertFalse("never a big stretch", plan(a, paper(bpm), style).locked)
    }

    @Test fun `a downbeat of both, where a part begins, late enough in the song`() {
        for (style in MixStyle.entries) {
            val a = paper(124.0); val b = paper(126.0)
            val t = plan(a, b, style)
            assertTrue(a.grid!!.startsBar(t.beatA) && b.grid!!.startsBar(t.beatB))
            assertTrue("$style at ${t.beatA}", a.parts.any { it.beat == t.beatA })
            assertTrue(t.beatA > 0.6 * 4 * a.bars.count)
            assertTrue("$style into ${t.beatB}", b.parts.any { it.beat == t.beatB })
        }
        assertTrue(plan(paper(124.0), paper(124.0), MixStyle.LONG).beats > plan(paper(124.0), paper(124.0), MixStyle.QUICK).beats)
    }

    @Test fun `two never sing at once`() {
        val a = paper(124.0) { it < 64 }
        val b = paper(124.0) { it >= 8 }
        for (style in MixStyle.entries) {
            val t = plan(a, b, style)
            for (k in -t.before / 4 until t.after / 4) {
                val h = Hands().at(t.move, 4.0 * k + 2, t.before, t.after)
                val both = a.bars.voice(a.bars.at(t.beatA) + k) * b.bars.voice(b.bars.at(t.beatB) + k) * minOf(h.midA, h.midB)
                assertTrue("$style ${t.move} bar $k: $both", both < 0.5)
            }
        }
    }

    @Test fun `one bass at a time, and each move ends with only the new song`() {
        for (m in Move.entries) for ((before, after) in listOf(16 to 8, 32 to 32, 1 to 0, 4 to 8)) {
            if ((m == Move.CUT) != (after == 0) || m == Move.FADE) continue
            val h = Hands()
            var x = -before.toDouble()
            while (x <= after) {
                h.at(m, x, before, after)
                assertTrue("$m at $x", h.lowA * h.lowA + h.lowB * h.lowB <= 1.001f)
                if (x < -1.01) assertEquals(0f, h.lowB, 0f)
                if (x > 0.01) assertEquals(0f, h.lowA, 0f)
                x += 0.05
            }
            h.at(m, after.toDouble(), before, after)
            assertEquals("$m", 0f, maxOf(h.lowA, h.midA, h.highA), 1e-3f)
            assertEquals("$m", 1f, minOf(h.lowB, h.midB, h.highB), 1e-3f)
            assertEquals(0f, h.filterB, 1e-3f)
        }
    }

    @Test fun `asked for, it comes soon`() {
        for (bpm in listOf(124.0, 100.0)) for (from in listOf(5.0, 31.3, 80.0, 130.0)) {
            val a = paper(124.0)
            val t = plan(a, paper(bpm), from = from, soon = Soon.GOOD_SPOT)
            assertTrue("$bpm from $from: starts ${t.start}", t.start >= from && t.start < from + 24)
            assertTrue(t.before <= 16)
            assertTrue(a.grid!!.startsBar(t.beatA))
        }
    }

    @Test fun `asked for, a place a phrase begins at is worth some seconds, and the drop more`() {
        // 124 bpm: 8 bars are 15.5 s. The peak after the break is at bar 48, 92.9 s.
        val a = paper(124.0)
        val t = plan(a, paper(124.0), from = 34.0, soon = Soon.GOOD_SPOT)
        assertEquals("the peak at bar 24", 96, t.beatA)
        val d = plan(a, paper(124.0), from = 80.0, soon = Soon.GOOD_SPOT)
        assertEquals(Move.DROP to 192, d.move to d.beatA)
        assertEquals("onto the other one's own", 32, d.beatB)
        assertEquals(0, d.after)
    }

    @Test fun `drops are found where all comes in after a quiet stretch`() {
        val d = paper(124.0).drops
        assertEquals(listOf(32, 192), d.map { it.beat })
        assertEquals(listOf(true, false), d.map { it.opening })
        assertTrue(d.all { it.quiet == 32 && it.strength > 0.3 })
        assertEquals("the same song counted twice as fast", listOf(64, 384), paper(124.0).atTempo(2.0).drops.map { it.beat })
        assertTrue(paper(124.0, parts = listOf(Part.Kind.VERSE to 32, Part.Kind.OUTRO to 8)).drops.isEmpty())
        // Not without a pair that goes together in speed.
        for (style in MixStyle.entries) assertNotEquals(Move.DROP, plan(paper(124.0), paper(100.0), style, from = 80.0, soon = Soon.GOOD_SPOT).move)
    }

    @Test fun `one hears the tone change`() {
        val h = Hands()
        for (m in listOf(Move.BASS_SWAP, Move.LONG)) {
            h.at(m, -4.0, 16, 16)
            assertTrue("$m: the new song has the highs, the old one the bass", h.highB > 0.9f && h.highA < 0.3f && h.lowA == 1f && h.lowB == 0f)
            h.at(m, -1.0, 16, 16)
            assertTrue("$m: a hole before the new bass", h.lowA < 0.1f && h.lowB == 0f)
            h.at(m, 0.0, 16, 16)
            assertTrue("$m", h.lowA == 0f && h.lowB == 1f)
        }
        h.at(Move.FILTER, 0.0, 16, 16)
        assertTrue(h.filterA > 0.6f)
        h.at(Move.DROP, -0.5, 16, 0)
        assertTrue("the old song is gone on the last beat", h.midA < 0.01f && h.lowA == 0f && h.lowB == 0f && h.midB > 0.99f)
        h.at(Move.DROP, 0.0, 16, 0)
        assertTrue(h.lowB == 1f && h.filterB == 0f)
    }

    @Test fun `what turns on one beat is done only where both songs are sure of it`() {
        val a = paper(124.0)
        fun moves(x: SongAnalysis, y: SongAnalysis) = Move.entries.filter { it != Move.FADE && TransitionPlanner(x, y, MixStyle.LONG).plan(0.0, only = it) != null }.toSet()
        val safe = setOf(Move.FILTER, Move.ECHO_OUT)
        assertEquals(Move.entries.toSet() - Move.FADE, moves(a, a))
        for (bad in listOf(a.copy(barSure = 0.4f), a.copy(loose = ByteArray(a.bars.count) { 11 }), a.copy(loose = ByteArray(a.bars.count) { SongAnalysis.UNHEARD.toByte() }))) {
            assertEquals(safe, moves(bad, a))
            assertEquals(safe, moves(a, bad))
        }
        // Only an older finder looked at it; where its drops are is not known well enough.
        assertEquals(safe, moves(a, a.copy(heard = false, drops = a.drops.map { Drop(it.beat, it.quiet, it.strength, it.opening, sure = false) })))
        // One bass comes in on the beat and the other 15 ms after it: together that is heard.
        assertFalse(Move.DROP in moves(a, a.copy(drops = a.drops.map { Drop(it.beat, it.quiet, it.strength, it.opening, late = 15.0) })))
        assertTrue(plan(a, a.copy(barSure = 0.4f)).doubt > plan(a, a).doubt)
    }

    @Test fun `the same move does not come again and again`() {
        val a = paper(124.0)
        val doubtful = a.copy(barSure = 0.5f)
        for (style in MixStyle.entries) {
            val moves = ArrayList<Move>()
            repeat(12) {
                val last = moves.lastOrNull()
                moves += TransitionPlanner(a, doubtful, style).plan(0.0, last = last, row = maxOf(1, moves.takeLastWhile { m -> m == last }.size))!!.move
            }
            assertTrue("$style: $moves", moves.windowed(4).none { it.distinct().size == 1 })
            assertTrue("$style: $moves", moves.windowed(3).none { l -> l.all { it == Move.ECHO_OUT } })
        }
    }

    @Test fun `mixes are short unless long ones are asked for`() {
        for (bpm in listOf(120.0, 124.0, 127.0)) for (key in listOf(21, 4, 9)) {
            val t = plan(paper(124.0), paper(bpm, key = key))
            assertTrue("${t.move} ${t.beats}", t.beats <= 32)
        }
    }

    @Test fun `too little of a song, and no answer rather than a crash`() {
        assertNull(TransitionPlanner(paper(124.0), paper(124.0, parts = listOf(Part.Kind.VERSE to 4)), MixStyle.SMOOTH).plan(0.0))
        assertNull(TransitionPlanner(paper(124.0), paper(124.0), MixStyle.SMOOTH).plan(1e6))
        assertNotNull(TransitionPlanner(paper(124.0), paper(124.0, parts = listOf(Part.Kind.PEAK to 24)), MixStyle.SMOOTH).plan(0.0))
    }

    // ---- the engine ----

    private fun song(id: String, bpm: Double, seed: Long): LoadedSong {
        val m = MadeUpSongs.band(MadeUpSongs.steady(bpm, 32 * 7 + 1), rate, parts = intArrayOf(1, 2, 2, 0, 2, 2, 1), seed = seed)
        // The bars of so plain a song are anybody's guess; here they are told.
        return LoadedSong(id, MemoryPcm(m.sound), MadeUpSongs.analyse(m).let { a -> a.copy(barSure = 1f, drops = a.drops.map { Drop(it.beat, it.quiet, it.strength, it.opening) }) })
    }

    private val a by lazy { song("a", 124.0, 1) }
    private val b by lazy { song("b", 127.0, 2) }
    private val far by lazy { song("far", 150.0, 3) }

    private class Run(val moves: List<Move?>, val peak: Float, val now: List<String>, val handover: Double, val quietest: Double)

    private fun run(dj: AutoDj, seconds: Double, at: (Double) -> Unit = {}): Run {
        val moves = ArrayList<Move?>(); val now = ArrayList<String>()
        var peak = 0f; var handover = Double.NaN; var quiet = 99.0
        val x = FloatArray(960)
        dj.onNow = { now += it.id; handover = dj.deck.position }
        val soft = ArrayList<Double>()
        var t = 0.0
        while (t < seconds) {
            at(t)
            val was = dj.mixing
            dj.render(x, 480)
            if (dj.mixing && !was) moves += dj.move
            for (v in x) peak = maxOf(peak, abs(v))
            soft += x.sumOf { (it * it).toDouble() } / 960
            // A bar's worth while it mixes.
            if (dj.mixing && soft.size >= 200) quiet = minOf(quiet, 10 * Math.log10(soft.takeLast(200).average() + 1e-9))
            t += 0.01
        }
        return Run(moves, peak, now, handover, quiet)
    }

    private fun seconds(s: LoadedSong) = s.pcm.frames.toDouble() / rate

    @Test fun `each move from song to song`() {
        for (move in Move.entries) for (next in if (move == Move.ECHO_OUT || move == Move.CUT) listOf(b, far) else listOf(b)) {
            if (move == Move.FADE) continue
            val mixer = Mixer(rate)
            val dj = AutoDj(mixer)
            dj.onAsk = { dj.answer(it, TransitionPlanner(a.analysis!!, next.analysis!!, if (move == Move.LONG) MixStyle.LONG else MixStyle.SMOOTH).plan(dj.position + 1, only = move)) }
            dj.start(a, 40.0)
            dj.queue(next)
            val t = dj.plan!!.by!!
            assertEquals(move, t.move)
            val r = run(dj, seconds(a) - 40)
            assertEquals("$move", listOf<Move?>(t.move), r.moves)
            assertEquals(listOf(next.id), r.now)
            assertTrue("$move: ${r.peak}", r.peak <= 0.981f)
            // The new song takes the lead on the downbeat that was chosen.
            val beat = next.analysis!!.grid!!.beatAt(r.handover)
            assertEquals("$move", t.beatB.toDouble(), beat, 0.06)
            assertTrue("$move sagged to ${r.quietest}", r.quietest > -30)
            assertFalse(dj.mixing || mixer.locked)
            assertEquals(0f, mixer.send, 0f)
            assertEquals(1f, dj.deck.low, 0f)
            assertTrue(dj.speed in 0.98..1.02)
        }
    }

    @Test fun `the song plays on while a move is being found, and one found too late is asked for again`() {
        val dj = AutoDj(Mixer(rate))
        val asks = ArrayList<AutoDj.Ask>()
        dj.onAsk = { asks += it }
        dj.start(a, 40.0)
        dj.queue(b)
        assertEquals(1, asks.size)
        assertTrue(dj.untilMix.isNaN())
        dj.mixNow()
        assertFalse("not wanted any more", dj.wants(asks[0]))
        run(dj, 5.0)
        assertFalse("waits for it", dj.mixing)
        // Its moment has gone.
        dj.answer(asks[1], asks[1].find()!!.let { x -> Transition(x.move, x.before, x.after, x.beatA, x.beatB, x.perBeat, x.speedFrom, x.speedTo, 0, 0, 1f, 44.0, x.entry, x.seconds, 0.0, "") })
        assertEquals(3, asks.size)
        dj.answer(asks[0], asks[0].find())
        assertTrue(dj.untilMix.isNaN())
        run(dj, 0.5)
        dj.answer(asks[2], asks[2].find())
        assertTrue("${dj.untilMix}", dj.untilMix in 0.0..24.0)
        assertEquals(listOf("b"), run(dj, 45.0).now)
    }

    @Test fun `a slow phone has until the plain mix is due`() {
        val dj = AutoDj(Mixer(rate))
        val asks = ArrayList<AutoDj.Ask>()
        dj.onAsk = { asks += it }
        dj.start(a, 5.0)
        dj.queue(b)
        run(dj, 25.0)
        assertFalse(dj.mixing)
        assertEquals("still the same one", 1, asks.size)
        dj.answer(asks[0], asks[0].find())
        val r = run(dj, seconds(a) - 30)
        assertTrue("${r.moves}", r.moves.size == 1 && r.moves[0] != null && r.moves[0] != Move.FADE)
        assertEquals(0, dj.fellBack)
    }

    @Test fun `answers that always come too late count together, and it is noted`() {
        val dj = AutoDj(Mixer(rate))
        val asks = ArrayList<AutoDj.Ask>()
        dj.onAsk = { asks += it }
        dj.start(a, 5.0)
        dj.queue(b)
        dj.mixNow()
        var began = Double.NaN
        run(dj, 40.0) { t ->
            if (dj.mixing && began.isNaN()) began = t
            // Every 3 seconds, the answer to a question from long ago.
            if (!dj.mixing && Math.round(t * 100) % 300 == 299L) dj.answer(asks.last(), TransitionPlanner(a.analysis!!, b.analysis!!, MixStyle.SMOOTH).plan(0.0, soon = Soon.GOOD_SPOT)!!.let { x ->
                Transition(x.move, x.before, x.after, x.beatA, x.beatB, x.perBeat, x.speedFrom, x.speedTo, 0, 0, 1f, 1.0, x.entry, x.seconds, 0.0, "") })
        }
        assertTrue("${asks.size}", asks.size >= 4)
        assertTrue("$began", began in 7.5..32.0)
        assertEquals(1, dj.fellBack)
        assertEquals(1, dj.tooLate)
    }

    @Test fun `with no answer at all it still mixes`() {
        for (no in listOf(true, false)) {
            val dj = AutoDj(Mixer(rate))
            dj.onAsk = { if (no) dj.answer(it, null) }
            dj.start(a, 60.0)
            dj.queue(b)
            if (!no) dj.mixNow()
            val r = run(dj, seconds(a) - 60)
            assertEquals("$no", listOf("b"), r.now)
            assertTrue(dj.playing)
        }
    }

    /** [b]'s beats without its sound: what is heard then is the old song's. */
    private val mute by lazy { LoadedSong("mute", MemoryPcm(FloatArray((b.pcm.frames * 2).toInt())), b.analysis) }
    private val farMute by lazy { LoadedSong("mute", MemoryPcm(FloatArray((far.pcm.frames * 2).toInt())), far.analysis) }

    @Test fun `asked twice, the old song is gone at once, in every move and wherever it stands`() {
        for (move in Move.entries) for (part in listOf(-1.0, 0.1, 0.45, 0.7)) {
            if (move == Move.CUT && part > 0 || move == Move.DROP && part > 0.5) continue // it is over in a beat
            val next = if (move == Move.ECHO_OUT) farMute else mute
            val mixer = Mixer(rate)
            val dj = AutoDj(mixer)
            dj.onAsk = { dj.answer(it, if (move == Move.FADE) null else TransitionPlanner(a.analysis!!, next.analysis!!, if (move == Move.LONG) MixStyle.LONG else MixStyle.SMOOTH).plan(dj.position + 1, only = move)) }
            dj.start(if (move == Move.FADE) LoadedSong("a", a.pcm, null) else a, 40.0)
            dj.queue(next)
            val said = ArrayList<String>()
            var mixed = 0
            dj.onNow = { said += it.id; if (part < 0.5) assertNull("no mix was made", if (dj.mixing) dj.move else null) }
            dj.onMixed = { mixed++ }
            val x = FloatArray(960)
            var n = 0
            while (n++ < (if (part < 0) 200 else 25_000) && dj.progress < part || part < 0 && n < 200) dj.render(x, 480)
            assertEquals("$move $part", part >= 0, dj.mixing)
            dj.cut()
            assertEquals("$move $part", listOf("mute"), said)
            assertEquals(1, mixed)
            assertFalse(dj.mixing || mixer.locked)
            // 10 ms to fade, 2 ms in the limiter; three blocks are 30.
            repeat(2) { dj.render(x, 480) }
            repeat(300) { k -> dj.render(x, 480); assertTrue("$move $part, ${20 + 10 * k} ms later: ${x.maxOf { abs(it) }}", x.all { abs(it) < 1e-4f }) }
            assertTrue(dj.playing && dj.next == null)
            // And on to another one, as ever.
            dj.onAsk = { dj.answer(it, null) }
            dj.queue(a)
            dj.mixNow()
            assertTrue(dj.untilOver in 0.0..30.0)
        }
    }

    @Test fun `a mix cut short leaves the new song where it was, at its full sound`() {
        val dj = AutoDj(Mixer(rate))
        dj.style = MixStyle.LONG
        dj.start(a, 40.0)
        dj.queue(b)
        dj.mixNow()
        val x = FloatArray(960)
        var n = 0
        while (!(dj.mixing && dj.progress > 0.25) && n++ < 5000) dj.render(x, 480)
        assertEquals("a", dj.now!!.id)
        dj.mixNow()
        assertEquals("b", dj.now!!.id)
        val at = dj.position
        repeat(100) { dj.render(x, 480) }
        assertEquals(at + dj.speed, dj.position, 0.02)
        assertEquals(1f, minOf(dj.deck.low, dj.deck.mid, dj.deck.high), 0f)
        // Pushed again there is nothing to change to.
        dj.mixNow(); dj.cut()
        assertEquals("b", dj.now!!.id)
    }

    @Test fun `it says why a mix is only a simple one`() {
        val dj = AutoDj(Mixer(rate))
        dj.start(LoadedSong("a", a.pcm, null), 20.0)
        dj.queue(b)
        assertEquals(Simple.NOT_CHECKED, dj.simple)
        dj.learn("a", a.analysis!!)
        assertNull(dj.simple)
        assertNotNull(dj.move)
        dj.queue(LoadedSong("c", b.pcm, SongAnalysis(b.pcm.frames / rate.toDouble(), 0.0, 100.0, null, 0f, -1, 5, -12f, emptyList(), ByteArray(0))))
        dj.mixNow()
        assertEquals(Simple.NO_BEAT, dj.simple)
        run(dj, 1.0)
        if (dj.mixing) assertEquals(Simple.NO_BEAT, dj.simple)
    }

    @Test fun `pause, stop and the two decks in the middle of a move`() {
        for (next in listOf(b, far)) {
            val mixer = Mixer(rate)
            val dj = AutoDj(mixer)
            fun begin() {
                dj.start(a, 60.0); dj.queue(next); dj.mixNow()
                val x = FloatArray(960)
                var n = 0
                while (dj.progress < 0.3 && n++ < 5000) dj.render(x, 480)
                assertTrue(dj.mixing)
            }
            begin()
            dj.pause()
            run(dj, 3.0)
            assertTrue(dj.mixing)
            dj.resume()
            assertEquals(listOf(next.id), run(dj, 40.0).now)
            begin()
            dj.stop()
            assertEquals(0f, mixer.send, 0f)
            run(dj, 12.0)
            assertTrue(run(dj, 1.0).peak < 1e-3f)
            begin()
            val decks = TwoDecks(mixer)
            decks.open(dj)
            val x = FloatArray(960)
            repeat(300) { decks.render(x, 480) }
            assertEquals(0f, mixer.send, 0f)
            decks.handOver(dj)
            run(dj, 10.0)
            assertTrue(dj.playing)
        }
    }

    @Test fun `going back to an earlier place finds a move again`() {
        val dj = AutoDj(Mixer(rate))
        dj.start(a, 60.0)
        dj.queue(b)
        run(dj, 1.0)
        dj.seek(10.0)
        run(dj, 1.0)
        assertEquals(11.0, dj.position, 0.2)
        assertFalse("the place it left was past the mix", dj.mixing)
        assertNotNull(dj.move)
        assertTrue("${dj.untilMix}", dj.untilMix > 20)
    }
}

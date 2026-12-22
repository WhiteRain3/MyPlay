package net.prototux.aare.dj

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round as rint

enum class Side { A, B; val other: Side get() = if (this == A) B else A }
enum class Band { LOW, MID, HIGH }

/**
 * Two decks worked by hand, on the [mixer] that Auto DJ uses too: [open] takes over from it and [handOver] gives
 * it back, both without a gap in the sound. Everything here belongs to the audio thread.
 *
 * With [sync] on, a deck that starts takes the speed of the one playing and is locked to it, bar on bar. Starts,
 * cue jumps and loops keep to the beat wherever there is one.
 */
class TwoDecks(private val mixer: Mixer) {
    private val rate = mixer.rate

    /** What is waiting for a beat of the other deck: to start, or (already playing) to be locked. */
    private class Wait(val leadBeat: Double, val beat: Double, val start: Boolean, val lock: Boolean, val perBeat: Double)

    private inner class Hand(val side: Side, val deck: Deck) {
        val eq = floatArrayOf(1f, 1f, 1f)
        var filter = 0f
        var wait: Wait? = null
        /** The speed set by hand (or by the lock). */
        var goal = 1.0
        /** Where a cue jump still waiting for its beat goes. */
        var aim = Double.NaN
        /** Was playing when everything was held. */
        var held = false
        var startedAt = 0L
        val going: Boolean get() = deck.playing || wait != null

        fun neutral() { eq.fill(1f); filter = 0f; wait = null; goal = 1.0; aim = Double.NaN; held = false }
    }

    private val a = Hand(Side.A, mixer.a)
    private val b = Hand(Side.B, mixer.b)
    private fun hand(s: Side) = if (s == Side.A) a else b
    private fun other(h: Hand) = if (h === a) b else a

    /** 0: only deck A is heard, 1: only B. */
    var fader = 0.0
        private set
    /** The way the crossfader was last turned. */
    private var fadingTo: Side? = null
    var sync = true
        private set
    /** The deck the other one is locked to. */
    private var leader: Hand? = null
    /** Seconds in which the sound still moves gently to what is set, after taking over. */
    private var gentle = 0.0
    private var clock = 0L

    val playing: Boolean get() = a.going || b.going
    val locked: Boolean get() = leader != null
    /** The deck that is heard more. */
    val louder: Side
        get() = when {
            a.deck.song == null -> if (b.deck.song == null) Side.A else Side.B
            b.deck.song == null -> Side.A
            a.going != b.going -> if (a.going) Side.A else Side.B
            else -> if (fader > 0.5) Side.B else Side.A
        }

    /** False when the two songs cannot be matched. */
    val canSync: Boolean get() = a.deck.song == null || b.deck.song == null || match(a, b) != null

    fun deck(s: Side): Deck = hand(s).deck
    fun waiting(s: Side) = hand(s).wait?.start == true
    fun eq(s: Side, band: Band) = hand(s).eq[band.ordinal]
    fun filter(s: Side) = hand(s).filter
    /** 0..1: what the crossfader lets through. */
    fun volume(s: Side): Double = if (s == Side.A) Fade.down(fader) else Fade.up(fader)

    // ---- what one can ask of it ----

    /** Puts [song] on a deck, stopped at its first cue, with its controls back at normal. Takes over one use of its sound. */
    fun load(side: Side, song: LoadedSong?) {
        val h = hand(side)
        song?.let { mixer.own(it.pcm) }
        unlock()
        h.neutral()
        h.deck.load(song, song?.let { cues(it).first() } ?: 0.0)
        apply(h, 1f)
        h.deck.presetBands()
        mixer.tidy()
        val o = other(h)
        if (sync && o.deck.playing) match(o, h)?.let { h.goal = it.second; h.deck.speed(it.second) }
    }

    /** The beats of a song have been found while it was on a deck already. */
    fun learn(id: String, song: SongAnalysis) {
        for (h in listOf(a, b)) if (h.deck.song?.id == id) {
            if (leader != null) unlock()
            h.deck.learn(song)
            if (!h.going && h.deck.position < 0.01) h.deck.seek(cues(h.deck.song!!).first())
        }
    }

    fun playPause(side: Side) { if (hand(side).going) pause(side) else play(side) }

    fun play(side: Side) {
        val h = hand(side)
        val o = other(h)
        val d = h.deck
        if (d.song == null || h.going) return
        if (d.ended) d.seek(cues(d.song!!).first())
        unlock()
        h.startedAt = ++clock
        val g = d.grid
        val og = o.deck.grid
        if (!o.deck.playing || g == null || og == null) { d.play(); return }
        val raw = og.beatAt(o.deck.position)
        val next = nextBeat(raw, og, o.deck.speed)
        val at = o.deck.beat + (next - raw)
        val near = g.beatAt(d.position)
        val m = if (sync) match(o, h) else null
        if (m != null) {
            h.goal = m.second
            d.speed(m.second)
            h.wait = Wait(at, partner(o.deck, next, d, near, m.first), start = true, lock = true, perBeat = m.first)
        } else {
            var beat = rint(near)
            if (g.timeAt(beat) < 0) beat++
            h.wait = Wait(at, beat, start = true, lock = false, perBeat = 1.0)
        }
    }

    fun pause(side: Side) {
        val h = hand(side)
        h.wait = null
        h.held = false
        unlock()
        h.deck.pause()
    }

    /** Everything stops in step (a call); [goOn] picks it up where it was. */
    fun hold() {
        for (h in listOf(a, b)) {
            h.held = h.going
            if (h.wait != null) { if (!h.wait!!.start) unlock(); h.wait = null }
            h.deck.pause()
        }
    }

    fun goOn() { for (h in listOf(a, b)) if (h.held) { h.held = false; h.deck.play() } }

    /** To the cue [index] of [cues], on the next beat while playing. */
    fun cue(side: Side, index: Int) {
        val h = hand(side)
        cues(h.deck.song ?: return).getOrNull(index)?.let { go(h, it) }
    }

    /** The next ([step] 1) or previous (-1) cue. Before the first one is the first. */
    fun cueBy(side: Side, step: Int) {
        val h = hand(side)
        val all = cues(h.deck.song ?: return)
        val at = if (h.deck.jumping && !h.aim.isNaN()) h.aim else h.deck.position
        // Going back while it plays: in a cue's first moments the one before it is meant.
        val slack = if (h.deck.playing && !h.deck.jumping) JUST_PASSED else 0.05
        val to = if (step > 0) all.firstOrNull { it > at + 0.05 } ?: return else all.lastOrNull { it < at - slack } ?: all.first()
        go(h, to)
    }

    private fun go(h: Hand, time: Double) {
        val d = h.deck
        val g = d.grid
        if (!d.playing) {
            // Waiting to start: from the new place then.
            val was = h.wait != null
            h.wait = null
            d.seek(time)
            if (was) play(h.side)
            return
        }
        h.aim = time
        if (g == null) { d.seek(time); return }
        var beat = rint(g.beatAt(time))
        if (locked) {
            // Stays bar on bar with the other deck: it comes in up to two beats before or after the cue.
            val off = g.nextBeat(d.position + 0.02 + 1e-4) - beat
            beat += off - BeatGrid.BAR_BEATS * rint(off / BeatGrid.BAR_BEATS)
            if (g.timeAt(beat) < 0) beat += BeatGrid.BAR_BEATS
        }
        d.seek(g.timeAt(beat))
    }

    /** Loops [beats] beats from the one playing; the same again lets the loop go. False when there is no beat to go by. */
    fun loop(side: Side, beats: Int): Boolean {
        val d = deck(side)
        if (d.loopBeats == beats) { d.endLoop(); return true }
        return d.song != null && d.loop(beats)
    }

    /**
     * Turns the lock on or off; [side] is the one that follows when both are playing. False when the two cannot be
     * matched: a song without a sure beat, or more than 8% apart.
     */
    fun sync(side: Side): Boolean {
        val h = hand(side)
        val o = other(h)
        if (h.deck.song != null && o.deck.song != null && match(o, h) == null) return false
        if (sync && (locked || h.wait != null || o.wait != null || !(h.deck.playing && o.deck.playing))) { sync = false; unlock(); return true }
        if (h.deck.song == null || o.deck.song == null) { sync = true; return true }
        val m = match(o, h) ?: return false
        sync = true
        if (!o.deck.playing) return true
        h.goal = m.second
        h.deck.speed(m.second)
        if (h.deck.playing) join(o, h, m.first)
        return true
    }

    /** Moves [follow], already playing, onto the beat of [lead], then locks it. */
    private fun join(lead: Hand, follow: Hand, perBeat: Double) {
        val l = lead.deck
        val f = follow.deck
        f.endLoop()
        val raw = l.grid!!.beatAt(l.position)
        val next = nextBeat(raw, l.grid!!, l.speed)
        val at = l.beat + (next - raw)
        val frames = (l.lineOf(at) - l.line) / l.speed
        val there = f.position + frames * f.speed / rate
        val beat = partner(l, next, f, f.grid!!.beatAt(there), perBeat)
        f.jump(frames * f.speed, f.grid!!.timeAt(beat))
        follow.wait = Wait(at, beat, start = false, lock = true, perBeat = perBeat)
    }

    /**
     * One click ([steps]) faster or slower. Two locked decks change together when the leading one is turned; turning
     * the other one lets go of the lock.
     */
    fun tempo(side: Side, steps: Int) {
        val h = hand(side)
        val o = other(h)
        val d = h.deck
        if (d.song == null) return
        val to = (rint((h.goal + steps * TEMPO_STEP) * 1000) / 1000).coerceIn(1 - Deck.MAX_CHANGE, 1 + Deck.MAX_CHANGE)
        if (leader === h) {
            val m = match(h, o, to) ?: return // the other one is at its limit
            if (m.first != perBeatNow) return
            o.goal = m.second
        } else if (o.deck.playing || o.wait != null) { sync = false; unlock() }
        h.goal = to
        d.speed(to, if (d.playing) TEMPO_PER_SECOND else 0.0)
    }

    private var perBeatNow = 1.0

    /** Turns the crossfader: towards B with [steps] above 0. */
    fun fade(steps: Int) {
        if (steps == 0) return
        fader = (rint(fader / FADE_STEP + steps) * FADE_STEP).coerceIn(0.0, 1.0)
        fadingTo = if (steps > 0) Side.B else Side.A
    }

    fun turnFilter(side: Side, steps: Int) = hand(side).let { it.filter = (rint(it.filter * 10.0 + steps) / 10).coerceIn(-1.0, 1.0).toFloat() }
    fun turnEq(side: Side, band: Band, steps: Int) = hand(side).eq.let { it[band.ordinal] = (rint(it[band.ordinal] * 10.0 + steps) / 10).coerceIn(0.0, 1.0).toFloat() }
    fun resetFilter(side: Side) { hand(side).filter = 0f }
    fun resetEq(side: Side, band: Band) { hand(side).eq[band.ordinal] = 1f }

    // ---- taking over and giving back ----

    /** Takes the decks as [dj] left them, playing on. The song it had ready goes on the other deck. */
    fun open(dj: AutoDj) {
        val was = dj.letGo()
        a.neutral(); b.neutral()
        sync = true
        leader = null
        val lead = if (was.lead === a.deck) a else b
        val o = other(lead)
        lead.goal = lead.deck.speed
        lead.startedAt = ++clock
        lead.held = !was.playing
        fadingTo = null
        if (was.mixing) {
            o.goal = o.deck.speed
            o.startedAt = ++clock
            o.held = !was.playing
            fader = if (o === b) was.progress else 1 - was.progress
            fadingTo = o.side
            if (mixer.locked) { leader = lead; perBeatNow = was.perBeat }
        } else {
            fader = if (lead === a) 0.0 else 1.0
            load(o.side, was.next)
        }
        lead.deck.speed(lead.goal)
        if (was.playing) { lead.held = false; o.held = false }
        gentle = GENTLE_SECONDS
    }

    /** What becomes of the two decks when Auto DJ takes them. */
    class Given(val now: String?, val next: String?, val last: String?, val mixing: Boolean, val playing: Boolean)

    /**
     * Gives the decks to [dj] as they are. Nothing that is silent starts to sound, and nothing that sounds stops: a
     * fade is finished, a deck playing alone is brought up, and loops, filter, EQ and speed go back to normal.
     */
    fun handOver(dj: AutoDj): Given {
        a.wait = null; b.wait = null
        a.deck.endLoop(); b.deck.endLoop()
        val both = a.deck.playing && b.deck.playing
        val old = when {
            both -> hand(comingIn()).let(::other)
            a.deck.playing -> a
            b.deck.playing -> b
            else -> hand(louder)
        }
        val new = other(old)
        val given = if (both) {
            val beat = old.deck.grid?.let { it.period(it.beatAt(old.deck.position)) / old.deck.speed } ?: 0.5
            val left = min(old.deck.duration - old.deck.position, new.deck.duration - new.deck.position) - 0.5
            val heard = volume(new.side) > volume(old.side)
            dj.take(old.deck, new.deck, max(0.5, min(FINISH_BEATS * beat, left)), heard, null, 0.0)
            Given(if (heard) new.deck.song?.id else old.deck.song?.id, if (heard) null else new.deck.song?.id, if (heard) old.deck.song?.id else null, true, true)
        } else {
            val g = old.deck.grid
            val beat = g?.let { it.period(it.beatAt(old.deck.position)) / old.deck.speed } ?: 0.5
            val next = new.deck.song
            dj.take(old.deck, null, 0.0, false, next, beat * if (volume(old.side) < 0.1) RESCUE_BEATS else EASE_BEATS)
            Given(old.deck.song?.id, next?.id, null, false, old.deck.playing)
        }
        leader = null
        a.neutral(); b.neutral()
        return given
    }

    /** With both playing: the one the crossfader is on its way to, else the one started last. */
    private fun comingIn(): Side = fadingTo?.takeIf { fader > 0.0 && fader < 1.0 } ?: if (b.startedAt > a.startedAt) Side.B else Side.A

    fun stop() {
        unlock()
        a.neutral(); b.neutral()
        a.deck.load(null); b.deck.load(null)
        mixer.tidy()
        fader = 0.0
        fadingTo = null
    }

    // ---- the audio thread's work ----

    fun render(out: FloatArray, n: Int, each: ((Deck, FloatArray, Int) -> Unit)? = null) {
        var done = 0
        while (done < n) {
            var k = min(Mixer.BLOCK, n - done)
            k = due(a, k)
            k = due(b, k)
            val step = k.toFloat() / rate / if (gentle > 0) GENTLE_SECONDS.toFloat() else QUICK_SECONDS
            apply(a, step); apply(b, step)
            mixer.render(out, k, done, each)
            gentle = max(0.0, gentle - k.toDouble() / rate)
            if (leader != null && !(a.deck.playing && b.deck.playing) && !(a.held || b.held)) unlock() // one ran out
            done += k
        }
    }

    /** Does what [h] is waiting for if its moment has come, else returns how many of [k] frames to play up to it. */
    private fun due(h: Hand, k: Int): Int {
        val w = h.wait ?: return k
        val o = other(h)
        if (!o.deck.playing) { h.wait = null; if (w.start) h.deck.play(); return k } // nobody left to wait for
        val left = (o.deck.lineOf(w.leadBeat) - o.deck.line) / o.deck.speed
        if (left > 0.5) return if (left < k) ceil(left).toInt().coerceIn(1, k) else k
        val d = h.deck
        if (w.start) {
            d.seek(d.grid!!.timeAt(w.beat))
            d.play()
            if (w.lock) lock(o, w.leadBeat, w.beat, w.perBeat)
        } else {
            if (d.jumping) return k // the jump must be well behind before the lock can go by it
            lock(o, w.leadBeat, w.beat + rint(d.beat - w.beat - (o.deck.beat - w.leadBeat) * w.perBeat), w.perBeat)
        }
        h.wait = null
        return k
    }

    private fun lock(lead: Hand, leads: Double, theirs: Double, perBeat: Double) {
        mixer.lock(lead.deck, leads, theirs, perBeat)
        leader = lead
        perBeatNow = perBeat
    }

    private fun unlock() {
        leader?.let { l -> other(l).let { it.goal = it.deck.speed; it.deck.speed(it.goal) } }
        leader = null
        mixer.unlock()
        for (h in listOf(a, b)) if (h.wait?.start == false) h.wait = null
    }

    /** Moves a deck's sound towards what is set, by at most [step]. */
    private fun apply(h: Hand, step: Float) {
        val v = volume(h.side).toFloat()
        fun to(now: Float, want: Float, by: Float) = now + (want - now).coerceIn(-by, by)
        val d = h.deck
        d.low = to(d.low, v * gain(h.eq[0]), step)
        d.mid = to(d.mid, v * gain(h.eq[1]), step)
        d.high = to(d.high, v * gain(h.eq[2]), step)
        d.filter = to(d.filter, h.filter, step / 5)
    }

    private fun gain(x: Float) = x * x

    /** Beats of [follow] to one of [lead], and the speed it needs; null when they cannot be matched. */
    private fun match(lead: Hand, follow: Hand, leadSpeed: Double = lead.goal): Pair<Double, Double>? {
        val l = lead.deck.grid ?: return null
        val f = follow.deck.grid ?: return null
        val bpm = 60 / l.period(l.beatAt(lead.deck.position)) * leadSpeed
        val own = 60 / f.period(f.beatAt(follow.deck.position))
        val per = BeatGrid.beatsPerBeat(own, bpm)
        val v = bpm * per / own
        return if (abs(v - 1) > Deck.MAX_CHANGE) null else per to v
    }

    companion object {
        /** One click of the knob. */
        const val TEMPO_STEP = 0.002
        const val FADE_STEP = 0.05
        private const val TEMPO_PER_SECOND = 0.04
        private const val QUICK_SECONDS = 0.02f
        private const val GENTLE_SECONDS = 1.0
        private const val JUST_PASSED = 1.5
        /** What driving off does: a fade is finished in at most this many beats. */
        const val FINISH_BEATS = 16
        const val EASE_BEATS = 8
        const val RESCUE_BEATS = 4

        /** Up to four places in a song, in order; at least its start. */
        fun cues(s: LoadedSong): List<Double> = cues(s.analysis)
        fun cues(a: SongAnalysis?): List<Double> = a?.cues?.map { it.time }?.distinct()?.sorted()?.take(4)?.ifEmpty { null } ?: listOf(a?.start ?: 0.0)

        /** The first beat after [raw] that is far enough off to prepare for. */
        internal fun nextBeat(raw: Double, g: BeatGrid, speed: Double): Double = ceil(raw + 0.04 * speed / g.period(raw))

        /** The beat of [follow] nearest to [near] that stands in its bar where [lead]'s beat [leads] stands. */
        internal fun partner(lead: Deck, leads: Double, follow: Deck, near: Double, perBeat: Double): Double {
            val g = follow.grid!!
            val bar = BeatGrid.BAR_BEATS
            val off = near - g.bar - (leads - lead.grid!!.bar) * perBeat
            var beat = near - (off - bar * rint(off / bar))
            // Rounded to half beats, so that rounding errors do not add up.
            beat = rint(beat * 2) / 2
            if (g.timeAt(beat) < 0) beat += bar
            if (g.timeAt(beat) > follow.duration) beat -= bar
            return beat
        }
    }
}

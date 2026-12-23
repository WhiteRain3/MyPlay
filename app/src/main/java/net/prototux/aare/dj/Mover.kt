package net.prototux.aare.dj

import kotlin.math.ceil
import kotlin.math.min

/** Carries out one [Transition] on the two decks, block by block. Belongs to the audio thread. */
internal class Mover(private val mixer: Mixer, private val old: Deck, private val new: Deck, private val t: Transition) {
    private val hands = Hands()
    /** The old deck's beat at the handover, counted on through loops. */
    private val turn: Double
    /** Seconds a beat of the old song lasts at its own speed, around the handover. */
    private val period = old.grid!!.period(t.beatA.toDouble())
    private var looped = false
    private var started = t.locked

    /** Beats from the handover, negative before it. */
    var x = -t.before.toDouble()
        private set
    /** Where it ends at once, when the owner can't wait; [NEVER] else. */
    private var cut = NEVER
    val done: Boolean get() = x >= min(cut, t.after.toDouble())
    val hurried: Boolean get() = cut != NEVER
    /** The new song has the lead. */
    val over: Boolean get() = x >= min(cut, 0.0)
    /** Seconds heard until then. */
    val untilOver: Double get() = (min(cut, 0.0) - x).coerceAtLeast(0.0) * period / old.speed

    /** Hands over on the next bar, whatever was meant to come before that. */
    fun hurry() {
        if (!t.locked || cut != NEVER) return
        val bar = BeatGrid.BAR_BEATS * ceil((x + 0.25) / BeatGrid.BAR_BEATS)
        if (bar < 0) cut = bar
    }
    /** 0..1 through it all. */
    val part: Double get() = ((x + t.before) / t.beats).coerceIn(0.0, 1.0)
    /** 0..1, and half at the handover. */
    val progress: Double get() = if (x < 0) (0.5 + 0.5 * x / t.before).coerceIn(0.0, 0.5) else if (t.after == 0) 1.0 else (0.5 + 0.5 * x / t.after).coerceAtMost(1.0)
    /** What the old song plays at when it starts, whatever was foreseen. */
    private val from = old.speed

    /** The old deck must stand at [Transition.start]. [b] is loaded onto the new one. */
    init {
        val g = old.grid!!
        turn = Math.rint(g.beatAt(t.start)) + (old.beat - g.beatAt(old.position)) + t.before
    }

    fun begin(b: LoadedSong) {
        old.speed(old.speed)
        new.load(b, t.entry)
        if (t.locked) {
            new.speed(1.0)
            mixer.lock(old, turn, Math.rint(new.grid!!.beatAt(t.entry)) + t.before * t.perBeat, t.perBeat)
            if (t.loopB > 0) new.loop(t.loopB)
        } else if (t.move == Move.ECHO_OUT) mixer.echoOf(old, period / old.speed * if (period > 0.5) 0.5 else 1.0)
        set()
        new.presetBands()
        if (t.locked) new.play()
    }

    /** After a pause: what was playing plays on. */
    fun resume() { if (started) new.play() }

    /** How many of the next [k] frames may be played before something must change. */
    fun upTo(k: Int): Int {
        if (started) return k
        val left = (-x * period / old.speed - TransitionPlanner.PRE) * mixer.rate
        if (left >= 1) return min(k, left.toInt().coerceAtLeast(1))
        new.play()
        started = true
        return k
    }

    /** Sets both decks for the block that ends [k] frames from now. */
    fun steer(k: Int) {
        x = if (old.playing && !old.ended) old.beat - turn else x + k / (mixer.rate * period) * old.speed
        if (t.locked) {
            old.speed(from + (t.speedTo - from) * Hands.span(x, -t.before.toDouble(), t.after.toDouble()))
            if (t.loopA > 0 && !looped && x >= 0.01) { old.loop(t.loopA); looped = true }
            if (t.loopB > 0 && new.loopBeats > 0 && x * t.perBeat > -t.loopB + 0.25) new.endLoop()
        }
        set()
    }

    private fun set() {
        if (x >= cut) {
            old.low = 0f; old.mid = 0f; old.high = 0f
            new.low = 1f; new.mid = 1f; new.high = 1f; new.filter = 0f
            return
        }
        val h = hands.at(t.move, x, t.before, t.after)
        old.low = h.lowA; old.mid = h.midA; old.high = h.highA; old.filter = h.filterA
        val up = 1 + (t.lift - 1) * (1 - Hands.span(x, -1.0, 4.0)).toFloat()
        new.low = h.lowB; new.mid = h.midB * up; new.high = h.highB * up; new.filter = h.filterB
        mixer.send = h.send
    }

    private companion object { const val NEVER = 1e9 }
}

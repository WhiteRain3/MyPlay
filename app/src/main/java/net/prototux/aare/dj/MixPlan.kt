package net.prototux.aare.dj

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How one song goes over into the next. [beats] is how long the plain mix lasts, without one of the DJ's moves. */
enum class MixStyle(val beats: Int) {
    QUICK(4), SMOOTH(16), LONG(32);

    /** The style to try when there is no room for this one. */
    val shorter: MixStyle? get() = entries.getOrNull(ordinal - 1)
}

/**
 * A mix worked out before it happens. Times are seconds of each song at its own speed.
 */
data class MixPlan(
    /** Where in the playing song it starts. */
    val start: Double,
    /** Where the next song comes in; may lie a little before its first sound. */
    val entry: Double,
    val style: MixStyle,
    /** True when the two are locked together, beat on beat. */
    val matched: Boolean,
    /** Beats of the playing song it lasts, when [matched]. */
    val beats: Int,
    /** Beats of the next song to one of the playing song: 1, 2 or a half. */
    val perBeat: Double,
    /** The next song's speed at the start, when [matched]. */
    val speed: Double,
    /** Seconds heard that it lasts. */
    val seconds: Double,
    /** The DJ's move this carries out; null for a plain fade by [style]. */
    val by: Transition? = null,
)

/** Decides where and how two songs meet. Pure. */
object MixPlanner {
    /** Without a sure beat: a plain fade. */
    const val PLAIN_SECONDS = 4.0
    /** The next song never comes in sooner than this after a mix is asked for, so the deck can be set up. */
    const val NOTICE = 0.1
    /** A mix asked for once changes over no sooner than this, in seconds. */
    private const val NOTICED = 5.0

    /**
     * @param from the earliest place in [a] the mix may start
     * @param speedA how fast [a] plays there
     * @param soon asked for: a short mix onto the next phrase, or asked for twice, a cut on the next bar. Else in the song's last phrases
     */
    fun plan(a: SongAnalysis?, durationA: Double, b: SongAnalysis?, durationB: Double, from: Double, speedA: Double, style: MixStyle, soon: Soon): MixPlan {
        val ga = a?.grid
        val gb = b?.grid
        if (a == null || b == null || ga == null || gb == null || !a.sure || !b.sure) {
            return plain(a?.end ?: durationA, b?.start ?: 0.0, from, speedA, soon)
        }
        if (soon == Soon.NOW) return cut(a, ga, b, gb, from, speedA, soon) ?: plain(a.end, b.start, from, speedA, soon)
        var s: MixStyle? = if (soon == Soon.GOOD_SPOT) MixStyle.QUICK else style
        while (s != null) {
            matched(a, ga, b, gb, from, speedA, s, soon)?.let { return it }
            s = s.shorter
        }
        return cut(a, ga, b, gb, from, speedA, soon) ?: plain(a.end, b.start, from, speedA, soon)
    }

    private fun matched(a: SongAnalysis, ga: BeatGrid, b: SongAnalysis, gb: BeatGrid, from: Double, speedA: Double, style: MixStyle, soon: Soon): MixPlan? {
        val start = startBeat(a, ga, from, style.beats, soon) ?: return null
        val perBeat = BeatGrid.beatsPerBeat(60 / gb.period(gb.beatAt(b.start)), 60 / ga.period(start.toDouble()) * speedA)
        val theirs = (style.beats * perBeat).roundToInt()
        val entry = entryBeat(b, gb, theirs)
        if (gb.timeAt(entry + theirs) > b.end - 1) return null
        // The next song must stay inside its limit at every beat of the mix.
        var speed = 0.0
        for (k in 0..style.beats) {
            val v = gb.period(entry + k * perBeat) * perBeat / (ga.period(start.toDouble() + k) / speedA)
            if (abs(v - 1) > Deck.MAX_CHANGE - 1e-6) return null
            if (k == 0) speed = v
        }
        return MixPlan(
            ga.timeAt(start), gb.timeAt(entry), style, true, style.beats, perBeat, speed,
            (ga.timeAt(start + style.beats) - ga.timeAt(start)) / speedA,
        )
    }

    /** The beat of [a] to start on, so that [beats] beats still fit before its end; null when they do not. */
    private fun startBeat(a: SongAnalysis, g: BeatGrid, from: Double, beats: Int, soon: Soon): Int? {
        val latest = g.beatAt(a.end + 0.05) - beats
        if (soon == Soon.NOW) return g.nextBar(from).takeIf { it <= latest }
        if (soon == Soon.GOOD_SPOT) {
            // So that it ends where the next phrase begins, but not before one has seen it coming.
            var line = g.nextPhrase(from)
            while (g.timeAt(line) - from < NOTICED) line += BeatGrid.PHRASE_BEATS
            if (g.timeAt(line) - from > TransitionPlanner.LATEST) line -= BeatGrid.PHRASE_BEATS
            return (line - beats).takeIf { it <= latest && g.timeAt(it) >= from } ?: g.nextBar(from).takeIf { it <= latest }
        }
        val first = g.nextPhrase(from)
        if (first > latest) return g.nextBar(from).takeIf { it <= latest }
        // With a quiet ending, as it begins; otherwise the last phrase that leaves room.
        a.cue(SongAnalysis.Cue.Kind.OUTRO)?.let { o -> g.nextPhrase(o - 0.05).takeIf { it in first..latest.toInt() }?.let { return it } }
        val last = Math.floorDiv(latest.toInt() - g.phrase, BeatGrid.PHRASE_BEATS) * BeatGrid.PHRASE_BEATS + g.phrase
        return max(first, last)
    }

    /**
     * Where the next song comes in: on a phrase, and so that its first full part arrives as the mix
     * ends when its opening is long enough for that.
     */
    private fun entryBeat(b: SongAnalysis, g: BeatGrid, beats: Int): Int {
        val bar = g.nextBar(b.start - 0.05)
        val next = g.nextPhrase(b.start - 0.05)
        // A song that starts a bar or two into a phrase comes in that much later, not cut short.
        val first = if (bar - (next - BeatGrid.PHRASE_BEATS) <= 8) next - BeatGrid.PHRASE_BEATS else next
        val full = b.cue(SongAnalysis.Cue.Kind.FULL) ?: return first
        val want = g.beatAt(full + 0.05).toInt() - beats
        return max(first, Math.floorDiv(want - g.phrase, BeatGrid.PHRASE_BEATS) * BeatGrid.PHRASE_BEATS + g.phrase)
    }

    /** Too far apart in speed (or no room): over in one beat, both songs at their own speed, bar on bar. */
    private fun cut(a: SongAnalysis, ga: BeatGrid, b: SongAnalysis, gb: BeatGrid, from: Double, speedA: Double, soon: Soon): MixPlan? {
        val latest = ga.beatAt(a.end + 0.05)
        var at = startBeat(a, ga, from, 0, soon) ?: return null
        if (ga.timeAt(at - 1) < from) at += BeatGrid.BAR_BEATS
        if (at > latest) return null
        val seconds = (ga.timeAt(at) - ga.timeAt(at - 1)) / speedA
        return MixPlan(ga.timeAt(at - 1), gb.timeAt(entryBeat(b, gb, 0)) - seconds, MixStyle.QUICK, false, 0, 1.0, 1.0, seconds)
    }

    private fun plain(endA: Double, startB: Double, from: Double, speedA: Double, soon: Soon): MixPlan {
        val start = if (soon != Soon.NO) from else max(from, endA - PLAIN_SECONDS * speedA)
        val seconds = ((endA - start) / speedA).coerceIn(0.05, PLAIN_SECONDS)
        return MixPlan(start, startB, MixStyle.QUICK, false, 0, 1.0, 1.0, seconds)
    }
}

/**
 * The gains during a mix. Each of low, mid and high goes over with the same power throughout; the
 * bass changes hands quickly, so there is only ever one bass line.
 */
internal object MixCurve {
    /** How far each part has gone over (0: all the old song, 1: all the new) at [x] of the mix. */
    fun low(x: Double, plan: MixPlan): Double {
        if (!plan.matched) return span(x, 0.4, 0.6)
        if (plan.style == MixStyle.QUICK) return span(x, 0.75, 1.0)
        val half = BeatGrid.BAR_BEATS / 2.0 / plan.beats
        return span(x, 0.5 - half, 0.5 + half)
    }

    fun mid(x: Double, plan: MixPlan): Double = if (plan.style == MixStyle.LONG) span(x, 0.2, 0.95) else span(x, 0.0, 1.0)
    fun high(x: Double, plan: MixPlan): Double = if (plan.style == MixStyle.LONG) span(x, 0.0, 0.75) else span(x, 0.0, 1.0)

    private fun span(x: Double, a: Double, b: Double) = ((x - a) / (b - a)).coerceIn(0.0, 1.0)

    fun apply(x: Double, plan: MixPlan, old: Deck, new: Deck) {
        val l = low(x, plan)
        val m = mid(x, plan)
        val h = high(x, plan)
        old.low = Fade.down(l).toFloat(); old.mid = Fade.down(m).toFloat(); old.high = Fade.down(h).toFloat()
        new.low = Fade.up(l).toFloat(); new.mid = Fade.up(m).toFloat(); new.high = Fade.up(h).toFloat()
    }
}

/** Chooses which song comes next. Pure. */
object SongOrder {
    /** What is known of a song for choosing: [bpm] 0, [key] -1 or [energy] 0 where it is not known. */
    data class Song(val id: String, val artist: String?, val bpm: Double, val key: Int, val energy: Int, val drive: Double = energy.toDouble(),
        /** The owner wants to hear it more often. */
        val more: Boolean = false)

    enum class Lead { LISTED, SMART, SPEED, KEY, ENERGY }

    /** How well b goes with a, for the lists of the decks: 0 for a perfect follower; about 1 for each thing that would be noticed. */
    internal fun cost(a: Song, b: Song, lead: Lead): Double {
        val speed = if (a.bpm <= 0 || b.bpm <= 0) 1.5 else {
            val v = abs(b.bpm / (a.bpm * BeatGrid.beatsPerBeat(b.bpm, a.bpm)) - 1) / Deck.MAX_CHANGE
            if (v <= 1) v else 1.5 + min(1.5, v - 1) // past the limit they cannot be beat-matched at all
        }
        val key = min(3.0, Keys.distance(a.key, b.key)) / 2
        // Up a little is better than down.
        val energy = if (a.energy == 0 || b.energy == 0) 0.7 else abs(b.energy - a.energy - 0.3) / 3
        return speed * (if (lead == Lead.SPEED) 5 else 1) + key * (if (lead == Lead.KEY) 5 else 1) + energy * (if (lead == Lead.ENERGY) 5 else 1)
    }
}

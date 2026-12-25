package net.prototux.aare.dj

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min

/** The ways of getting from one song into the next. */
enum class Move {
    /** The next song comes in without its bass; on a downbeat the two basses change places. */
    BASS_SWAP,
    /** The old song thins out from below while the new one opens up from above. */
    FILTER,
    /** Many bars of both, each part of the sound handed over in its own time. */
    LONG,
    /** The old song stops into its own echo and the new one starts clean. */
    ECHO_OUT,
    /** From one beat to the next. */
    CUT,
    /** No beat to go by: a plain fade. */
    FADE,
    /** Both songs build up together, and when the old one should drop, the new one does. */
    DROP,
}

/** How soon a mix is wanted. */
enum class Soon {
    /** At the best place in the song. */
    NO,
    /** Asked for: at the next good place, about ten seconds from now. */
    GOOD_SPOT,
    /** Asked for twice: a cut on the next bar. */
    NOW,
}

/**
 * One way over from song a to song b. Everything turns on the [handover]: the downbeat at which b takes
 * the lead. Beats are counted in a's beats from there: the move runs from -[before] to [after].
 */
class Transition(
    val move: Move,
    val before: Int,
    val after: Int,
    /** The beat of each song that falls on the handover. */
    val beatA: Int,
    val beatB: Int,
    /** Beats of b to one of a. */
    val perBeat: Double,
    /** a's speed at the start and at the end; b keeps in step, or plays at its own speed when not [locked]. */
    val speedFrom: Double,
    val speedTo: Double,
    /** Beats of a repeated from the handover on, and of b repeated up to it; 0 for none. */
    val loopA: Int,
    val loopB: Int,
    /** How much b's quiet opening is turned up until the handover. */
    val lift: Float,
    /** Seconds of a at which it starts, and of b at which b starts. */
    val start: Double,
    val entry: Double,
    /** Seconds heard that it lasts. */
    val seconds: Double,
    val cost: Double,
    /** What went into [cost], for the tests and the design note. */
    val why: String,
    /** The handover is where a phrase of the old song begins. */
    val phrase: Boolean = true,
    val spot: Spot = Spot.PHRASE,
    /** How much of it has two voices at once, 0..1. */
    val voices: Double = 0.0,
    /** 0..1: how likely it doesn't fall on the beat it was meant for. */
    val doubt: Double = 0.0,
) {
    val locked: Boolean get() = move == Move.DROP || move == Move.BASS_SWAP || move == Move.FILTER || move == Move.LONG
    val beats: Int get() = before + after
}

/** How the two decks' tone controls stand at one moment of a move. */
internal class Hands {
    var lowA = 1f; var midA = 1f; var highA = 1f; var filterA = 0f; var send = 0f
    var lowB = 0f; var midB = 0f; var highB = 0f; var filterB = 0f

    /** Sets everything for [x] beats from the handover (negative: before). */
    fun at(move: Move, x: Double, before: Int, after: Int): Hands {
        val u = if (before == 0) (if (x >= 0) 1.0 else 0.0) else (x / before + 1).coerceIn(0.0, 1.0)
        val v = if (after == 0) (if (x >= 0) 1.0 else 0.0) else (x / after).coerceIn(0.0, 1.0)
        filterA = 0f; filterB = 0f; send = 0f
        // One bass at a time, always. The old one is taken away a moment before: the hole is what makes the new one hit.
        val hole = if (locks(move) && before >= 16) 2 * HOLE else HOLE
        lowA = 1 - span(x, -hole, -hole + 0.1).toFloat()
        lowB = span(x, -0.06, 0.0).toFloat()
        val lead = span(x, -0.06, 0.0)
        when (move) {
            Move.BASS_SWAP, Move.LONG -> {
                // First the tune of the new song, thin; halfway the highs change places; on the handover the bass.
                val long = move == Move.LONG
                val turn = -before / 2.0
                val highs = span(x, turn - if (long) 4.0 else 1.0, turn)
                filterB = (0.42 * (1 - span(u, 0.0, 0.5))).toFloat()
                midB = mix(0.85 * Fade.up(span(u, 0.0, if (long) 0.5 else 0.3)), 1.0, lead)
                highB = Fade.up(highs).toFloat()
                highA = mix(1.0, 0.2, highs) * Fade.down(span(v, 0.0, 0.7)).toFloat()
                midA = mix(mix(1.0, 0.8, highs).toDouble(), 0.6, lead) * Fade.down(span(v, if (long) 0.2 else 0.0, 1.0)).toFloat()
                // What is left of the old song thins out until it is gone.
                filterA = (0.35 * lead + 0.3 * v).toFloat()
            }
            Move.FILTER -> {
                filterB = (-0.75 * (1 - span(u, 0.1, 1.0))).toFloat()
                midB = mix(0.85 * Fade.up(span(u, 0.0, 0.4)), 1.0, lead)
                highB = midB
                val sweep = span(x, -min(before, 16).toDouble(), 0.0)
                filterA = (0.62 * sweep + 0.13 * v).toFloat()
                midA = Fade.down(span(v, 0.0, 1.0)).toFloat()
                highA = midA
            }
            Move.DROP -> {
                // The old build thins upwards while the new one grows under it; the last beat is the new song's alone.
                filterA = (0.6 * span(x, -min(before, 16).toDouble(), -1.0)).toFloat()
                midA = (1 - 0.3 * u - 0.7 * span(x, -1.0, -0.9)).toFloat().coerceAtLeast(0f)
                highA = midA
                lowA = (1 - span(x, -4.0, -3.9)).toFloat()
                midB = mix(0.8 * Fade.up(span(u, 0.0, 0.7)), 1.0, span(x, -1.0, -0.9))
                highB = midB
            }
            Move.ECHO_OUT -> {
                val gone = if (x < -ECHO_BEATS) 0.0 else span(x, -ECHO_BEATS, -ECHO_BEATS + 0.06)
                lowA = (1 - max(gone, span(x, -2 * ECHO_BEATS, -2 * ECHO_BEATS + 1) * 0.5)).toFloat()
                midA = (1 - gone).toFloat(); highA = midA
                send = (if (x < -ECHO_BEATS) span(x, -2 * ECHO_BEATS, -1.25 * ECHO_BEATS) else 1 - gone).toFloat()
                val on = if (x >= -0.05) 1f else 0f
                lowB = on; midB = on; highB = on
            }
            Move.CUT, Move.FADE -> {
                // The bass rests for the last beat, so the downbeat lands harder.
                val gone = if (x >= -0.02) 0f else 1f
                lowA = gone * (1 - span(x, -1.0, -0.9)).toFloat(); midA = gone; highA = gone
                val on = 1 - gone
                lowB = on; midB = on; highB = on
            }
        }
        return this
    }

    private fun mix(a: Double, b: Double, x: Double) = (a + (b - a) * x).toFloat()

    companion object {
        /** Beats without any bass before the new one comes in. */
        const val HOLE = 1.0
        /** Beats of echo alone before the new song starts. */
        const val ECHO_BEATS = 2.0
        private fun locks(m: Move) = m == Move.BASS_SWAP || m == Move.LONG
        fun span(x: Double, a: Double, b: Double) = ((x - a) / (b - a)).coerceIn(0.0, 1.0)
    }
}

/**
 * Chooses how and where to go from one song into the next: it tries every move of every length at
 * every place that a DJ would think of, counts what a listener would mind in each, and takes the
 * least. The owner's mix points count above all that, where they can be kept. Pure.
 *
 * [lean]: how much more or less a way to mix costs by the owner's thumbs.
 */
class TransitionPlanner(private val a: SongAnalysis, private val b: SongAnalysis, private val style: MixStyle, private val lean: Lean = Lean.NONE) {
    private val ga = a.grid!!
    private val gb = b.grid!!
    private val ba = a.bars
    private val bb = b.bars
    private val endA = ga.beatAt(a.end + 0.05)
    private val endB = gb.beatAt(b.end)
    private val firstB = bb.first
    private val hands = Hands()
    private var again = AGAIN
    /** How far apart the two are in speed and key, as the thumbs know it. */
    private val gap = Traits.gap(ga.bpm, gb.bpm)
    private val keys = Traits.keys(a.key, b.key)

    /** A place to hand over at, and what it costs by itself. */
    private class Place(val beat: Int, val cost: Double, val why: String, val phrase: Boolean = true, val quiet: Int = 0, val outro: Boolean = false, val sure: Boolean = true, val late: Double = 0.0)

    /**
     * Whether [move] may hand over there. What turns on a single beat is only done where both songs were heard to have
     * it: a drop where the bass really comes back, a downbeat that is all but certain, and the hits of each song close
     * to its grid around that place. On the wrong beat, nothing a DJ does sounds worse.
     */
    private fun lands(move: Move, o: Place, i: Place): Boolean = when (move) {
        Move.DROP -> o.sure && i.sure && abs(o.late - i.late) <= TOGETHER && min(a.barSure, b.barSure) >= LIKELY && min(a.confidence, b.confidence) >= LIKELY && a.tight(o.beat) && b.tight(i.beat)
        Move.BASS_SWAP, Move.LONG, Move.CUT -> a.barsSure && b.barsSure && a.tight(o.beat) && b.tight(i.beat)
        else -> true
    }

    /** What is left of doubt about the bars, by how much a move depends on them: in an echo the songs are hardly heard together. */
    private fun doubt(move: Move) = (1 - a.barSure.toDouble() * b.barSure) * (if (move == Move.DROP) 0.3 else if (move == Move.ECHO_OUT) 0.2 else 1.0)

    /** Both songs have a long ending and a long opening for a blend to lie on. */
    private val longEnds = a.parts.lastOrNull().let { it?.kind == Part.Kind.OUTRO && it.beats >= 32 } && b.parts.firstOrNull().let { it?.kind == Part.Kind.INTRO && it.beats >= 32 }

    /**
     * @param from seconds of a before which nothing may start
     * @param speedA how fast a plays now
     * @param soon whether to take the best chance soon instead of the best in the song
     * @param last the move made last, so the same one does not come every time
     * @param row how often it was made in a row
     */
    fun plan(from: Double, speedA: Double = 1.0, soon: Soon = Soon.NO, last: Move? = null, only: Move? = null, row: Int = 1): Transition? {
        again = AGAIN * row.coerceIn(1, 4) + if (last == Move.ECHO_OUT && row >= 2) ENOUGH else 0.0
        if (ba.count < LEAST || bb.count < LEAST) return null
        val perBeat = BeatGrid.beatsPerBeat(gb.bpm, ga.bpm)
        // What a's speed must become for b to play at its own.
        val to = gb.bpm / (ga.bpm * perBeat)
        // The owner's own places; when one can't be kept (it has gone by, say), as if there were none.
        val out = if (soon != Soon.NO) null else a.mixOut?.let { Place(bar(ga, it), 0.0, "by hand") }?.takeIf { it.beat <= endA + 1 }
        val into = b.mixIn?.let { Place(bar(gb, it), 0.0, "by hand") }?.takeIf { it.beat in 0..(endB - BeatGrid.BAR_BEATS * LEAST).toInt() }
        for ((o, i) in listOf(out to into, null to into, null to null).distinct())
            find(from, speedA, soon, last, only, perBeat, to, if (o != null) listOf(o) else outs(from, soon), if (i != null) listOf(i) else ins(), if (o == null && i == null) drops(from, soon) else emptyList())?.let { return it }
        return null
    }

    private fun bar(g: BeatGrid, seconds: Double) = g.nextBar(g.timeAt(g.beatAt(seconds) - BeatGrid.BAR_BEATS / 2.0))

    /** Where a cut on the next bar can't be trusted to land, the old song goes out in an echo as soon. */
    private fun find(from: Double, speedA: Double, soon: Soon, last: Move?, only: Move?, perBeat: Double, to: Double, outs: List<Place>, ins: List<Place>, drops: List<Pair<Place, Place>>): Transition? =
        best(from, speedA, soon, last, only, perBeat, to, outs, ins, drops) ?: if (soon == Soon.NOW && only == null) best(from, speedA, soon, last, Move.ECHO_OUT, perBeat, to, outs, ins, drops) else null

    private fun best(from: Double, speedA: Double, soon: Soon, last: Move?, only: Move?, perBeat: Double, to: Double, outs: List<Place>, ins: List<Place>, drops: List<Pair<Place, Place>>): Transition? {
        var best: Transition? = null
        for (move in Move.entries) {
            if (move == Move.FADE || only != null && move != only || soon == Soon.NOW && move != (only ?: Move.CUT)) continue
            val locks = move != Move.ECHO_OUT && move != Move.CUT
            if (locks && (abs(to - 1) > Deck.MAX_CHANGE || abs(speedA / to - 1) > Deck.MAX_CHANGE)) continue
            val least = LEAST_COST.getValue(move) + lean.least(move) + (if (move == last) again else 0.0)
            if (move == Move.DROP) {
                for ((before, after) in lengths(move, soon)) for ((o, i) in drops) if (ga.timeAt(o.beat - before) >= from && before <= o.quiet)
                    weigh(move, before, after, o, i, perBeat, speedA, to, soon, last, from)?.let { if (it.cost < (best?.cost ?: 1e9)) best = it }
                continue
            }
            for ((before, after) in lengths(move, soon)) for (o in outs) {
                val start = o.beat - before
                if (ga.timeAt(start) < from) continue
                for (i in ins) {
                    // Most can't win any more, whatever the rest comes to.
                    if (o.cost + i.cost + least >= (best?.cost ?: 1e9)) continue
                    weigh(move, before, after, o, i, perBeat, speedA, to, soon, last, from)?.let { if (it.cost < (best?.cost ?: 1e9)) best = it }
                }
            }
        }
        return best
    }

    private fun lengths(move: Move, soon: Soon): List<Pair<Int, Int>> {
        val asked = soon != Soon.NO
        return when (move) {
            Move.BASS_SWAP -> if (!asked) (if (style == MixStyle.LONG) listOf(16 to 16, 32 to 16, 16 to 32, 32 to 32) else listOf(8 to 8, 16 to 8, 16 to 16, 32 to 16)) else when (style) {
                MixStyle.QUICK -> listOf(8 to 4)
                MixStyle.SMOOTH -> listOf(8 to 4, 8 to 8, 16 to 4, 16 to 8)
                MixStyle.LONG -> listOf(16 to 8, 16 to 16, 32 to 16)
            }
            // Two songs together for long, their bars against each other, is worse than any short way out.
            Move.FILTER -> if (!(a.barsSure && b.barsSure)) listOf(8 to 4) else if (!asked) (if (style == MixStyle.LONG) listOf(16 to 8, 16 to 16, 32 to 16) else listOf(8 to 8, 16 to 8, 16 to 16)) else if (style == MixStyle.LONG) listOf(16 to 8, 32 to 8) else listOf(8 to 4, 16 to 4)
            Move.LONG -> if (asked) emptyList() else if (style == MixStyle.LONG) listOf(32 to 32, 64 to 32, 32 to 64, 64 to 64) else if (style == MixStyle.SMOOTH && longEnds) listOf(32 to 16, 32 to 32) else emptyList()
            Move.DROP -> listOf(8 to 0, 16 to 0, 32 to 0)
            Move.ECHO_OUT -> listOf((2 * Hands.ECHO_BEATS).toInt() to 8)
            else -> listOf(1 to 0)
        }
    }

    /** The drops of a that are still to come, each with those of b. */
    private fun drops(from: Double, soon: Soon): List<Pair<Place, Place>> {
        if (soon == Soon.NOW) return emptyList()
        val length = endA - ba.first
        val outs = a.drops.mapNotNull { d ->
            val wait = ga.timeAt(d.beat) - from
            if (wait < 0 || soon == Soon.GOOD_SPOT && wait > LATEST) return@mapNotNull null
            val at = (d.beat - ba.first) / length
            // The first drops belong to the song itself, unless somebody asks.
            if (soon == Soon.NO && (d.opening || at < EARLIEST_DROP)) return@mapNotNull null
            val c = if (soon == Soon.NO) 5 * max(0.0, 0.5 - at) else 0.02 * wait
            Place(d.beat, c - 0.5 * d.strength, "drop", quiet = d.quiet, sure = d.sure, late = d.late)
        }
        val ins = b.drops.mapNotNull { d ->
            val at = (d.beat - firstB) / (endB - firstB)
            if (at > 0.6) null else Place(d.beat, 0.8 * at - 0.5 * d.strength, "drop", quiet = d.quiet, sure = d.sure, late = d.late)
        }
        return outs.flatMap { o -> ins.map { o to it } }
    }

    /** Where a may be left: where a part begins or every fourth bar into it. */
    private fun outs(from: Double, soon: Soon): List<Place> {
        if (soon == Soon.NOW) return soonest(from)
        val asked = soon == Soon.GOOD_SPOT
        val out = ArrayList<Place>()
        val outro = a.parts.firstOrNull { it.kind == Part.Kind.OUTRO }?.beat
        val length = endA - ba.first
        for ((n, p) in a.parts.withIndex()) {
            for (beat in p.beat..p.end step 16) {
                if (beat == p.end && n < a.parts.size - 1) continue
                val t = ga.timeAt(beat)
                if (t < from || beat > endA + 1) continue
                val into = beat - p.beat
                var c = 0.0
                val why = StringBuilder()
                if (into == 0 || beat == p.end) why.append(p.kind) else { c += if (into % 32 == 0) 0.4 else 0.9; why.append("${into / 4} bars into ${p.kind}") }
                if (asked) {
                    // About ten seconds: time to hear it coming, and not so long that one wonders.
                    val wait = t - from
                    c += 0.12 * max(0.0, wait - 11) + 0.2 * max(0.0, 7 - wait)
                    if (n > 0 && into == 0 && a.parts[n - 1].kind == Part.Kind.BUILD) c += 1.5
                } else {
                    // The song should have been heard: leaving before two thirds costs more and more.
                    val heard = (beat - ba.first) / length
                    c += 9 * max(0.0, 0.68 - heard)
                    // The best places are the end of the last full part, and a breakdown late in the song.
                    if (outro != null && beat > outro) c += 0.12 * (beat - outro) / 4
                    if (into == 0 && p.kind == Part.Kind.OUTRO) c -= 1.0
                    else if (into == 0 && p.kind == Part.Kind.BREAK) c -= 0.5
                    else if (p.kind == Part.Kind.BUILD || n > 0 && into == 0 && a.parts[n - 1].kind == Part.Kind.BUILD) c += 1.5
                }
                // Not in the middle of what is being sung.
                val k = ba.at(beat)
                c += 1.4 * ba.voice(k - 1) * ba.voice(k)
                // A line has just been sung to its end.
                if (asked && ba.voice(k - 1) >= 0.5 && ba.voice(k) < 0.5) c -= 0.3
                out += Place(beat, c, why.toString(), into % 32 == 0, outro = p.kind == Part.Kind.OUTRO)
            }
        }
        return if (asked) out.filter { ga.timeAt(it.beat) - from < LATEST }.ifEmpty { soonest(from) } else out
    }

    private fun soonest(from: Double) = (0..4).map { ga.nextBar(from) + 4 * it }.filter { it <= endA }.map { Place(it, 0.5 + 0.3 * (ga.timeAt(it) - from), "next bar", false) }

    /** Where b may take the lead: where a part begins, or every eighth bar into the long ones. */
    private fun ins(): List<Place> {
        val out = ArrayList<Place>()
        val top = b.parts.maxOf { it.energy }
        // Everything before the first full part may be left out for nothing; what comes after should be heard.
        val full = b.parts.firstOrNull { it.kind == Part.Kind.PEAK || it.kind == Part.Kind.VERSE } ?: b.parts.first()
        for (p in b.parts) for (into in 0 until p.beats step 16) {
            val beat = p.beat + into
            if (beat - firstB > 0.45 * (endB - firstB)) break
            var c = if (into == 0) 0.0 else if (into % 32 == 0) 0.6 else 1.0
            val before = (p.energy - (b.parts.lastOrNull { it.end <= p.beat }?.energy ?: 1))
            // A lift at the handover is what it is all for.
            if (into == 0 && before >= 2) c -= min(0.8, 0.2 * before)
            c += 0.22 * max(0, top - 1 - p.energy)
            if (beat > full.beat) c += 0.5 + 0.06 * (beat - full.beat) / 4
            // A long quiet opening still to come after the handover.
            if (beat < full.beat) c += 0.07 * (full.beat - beat) / 4
            // The bass should be there when it is given the lead.
            c += 0.12 * max(0.0, lowB - (0..3).sumOf { bb.low(bb.at(beat) + it) } / 4 - 2).coerceAtMost(15.0)
            c += 0.8 * bb.voice(bb.at(beat) - 1) * bb.voice(bb.at(beat))
            out += Place(beat, c, if (into == 0) "${p.kind}" else "${into / 4} bars into ${p.kind}")
        }
        return out
    }

    private fun weigh(move: Move, before: Int, after: Int, o: Place, i: Place, perBeat: Double, speedA: Double, to: Double, soon: Soon, last: Move?, from: Double): Transition? {
        if (!lands(move, o, i)) return null
        val locks = move != Move.ECHO_OUT && move != Move.CUT
        var cost = o.cost + i.cost
        var loopA = 0
        var loopB = 0
        val need = ceil(before * perBeat).toInt()
        if (locks) {
            // Room for the end of a, and for the opening of b; where there is none, four bars go round.
            if (o.beat + after > endA) { if (o.beat + LOOP > endA || after % LOOP != 0) return null; loopA = LOOP; cost += 0.6 }
            val open = i.beat - firstB
            // Only the new song's own quiet may lie under the old one's.
            if (open < need || move == Move.DROP && i.quiet < need) { if (open < LOOP || need % LOOP != 0) return null; loopB = LOOP; cost += if (move == Move.DROP) 0.2 else 0.5 }
            if (i.beat + after * perBeat > endB) return null
        }
        var both = 0.0; var voices = 0.0; var clash = 0.0; var gap = 0.0; var bars = 0
        val far = Keys.distance(a.key, b.key).coerceAtMost(3.0)
        val loudA = level(a); val loudB = level(b)
        if (locks) for (k in -before / 4 until after / 4) {
            hands.at(move, 4.0 * k + 2, before, after)
            val ka = ba.at(o.beat) + (if (k >= 0 && loopA > 0) k % (LOOP / 4) else k)
            val kb = bb.at((i.beat + 4 * k * perBeat).toInt()).let { if (k < 0 && loopB > 0) bb.at(i.beat) - 1 - Math.floorMod(-k - 1, LOOP / 4) else it }
            val ma = hands.midA.toDouble(); val mb = hands.midB.toDouble()
            val shared = min(ma, mb)
            voices += shared * ba.voice(ka) * bb.voice(kb)
            clash += shared * ba.tune(ka) * bb.tune(kb)
            // How far the whole falls below the two songs' own level.
            val la = Bars.power(ba.mid(ka) - loudA) * ma * ma + Bars.power(ba.high(ka) - loudA) * hands.highA * hands.highA + Bars.power(ba.low(ka) - loudA) * hands.lowA * hands.lowA
            val lb = Bars.power(bb.mid(kb) - loudB) * mb * mb + Bars.power(bb.high(kb) - loudB) * hands.highB * hands.highB + Bars.power(bb.low(kb) - loudB) * hands.lowB * hands.lowB
            if (move != Move.DROP) gap += max(0.0, -10 * kotlin.math.log10(la + lb + 1e-4) - 3.5) / 6
            both += shared
            bars++
        }
        val pull = if (locks) max(abs(to - 1), abs(speedA / to - 1)) else 0.0
        // How far the sound falls from the last two bars before to the first four after.
        val fall = heard(a, o.beat, -2..-1) - heard(b, i.beat, 0..3)
        val cFall = 0.22 * max(0.0, fall - 1).coerceAtMost(12.0)
        val lift = if (!locks) 0.0 else {
            val n = before / 4
            val upA = (-n..-1).sumOf { upper(a, ba.at(o.beat) + it) } / n
            val kb = bb.at(i.beat)
            val upB = (-n..-1).sumOf { upper(b, kb + if (loopB > 0) -1 - Math.floorMod(-it - 1, LOOP / 4) else (it * perBeat).toInt()) } / n
            (upA - 2 - upB).coerceIn(0.0, 9.0)
        }
        val cVoices = 1.6 * voices
        val cKey = clash * far * (if (move == Move.FILTER) 0.16 else 0.24)
        val cPull = if (locks) (pull / 0.03) * (pull / 0.03) * 0.28 else 0.0
        val cGap = 0.6 * gap
        val ea = a.parts.lastOrNull { it.beat < o.beat }?.energy ?: a.energy
        val eb = b.parts.lastOrNull { it.beat <= i.beat }?.energy ?: b.energy
        val apart = abs(a.energy - b.energy)
        val jump = abs(log2(gb.bpm / (ga.bpm * perBeat)))
        val cMove = when (move) {
            Move.BASS_SWAP -> 0.3
            Move.FILTER -> if (apart >= 1) 0.35 else 0.5
            Move.LONG -> (if (far <= 1) 0.1 else 1.5) + 0.35 * apart + (if (pull > 0.03) 1.0 else 0.0)
            // What everybody waits for, but not every time.
            Move.DROP -> (if (soon == Soon.NO) DROP else DROP - 0.6) + (if (last == Move.DROP) 1.0 else 0.0)
            Move.ECHO_OUT -> 2.2 + min(0.6, jump)
            // A cut needs a strong bar on either side, and is hard on the ear between far keys or speeds.
            else -> 1.9 + 0.35 * max(0, 9 - ea) + 0.35 * max(0, 9 - eb) + 0.25 * far + min(1.0, 5 * jump) - (if (a.energy >= 6 && b.energy >= 6) 0.5 else 0.0)
        }
        val length = before + after
        val astray = move == Move.FILTER && !(a.barsSure && b.barsSure)
        val cStyle = when (style) {
            MixStyle.QUICK -> if (locks) 0.7 * log2(length / 8.0) else if (move == Move.CUT) -0.6 else 0.2
            MixStyle.SMOOTH -> if (locks) log2(length / if (soon == Soon.NO) 24.0 else 16.0).let { if (it > 0) 0.6 * it else -0.3 * it } else 0.0
            MixStyle.LONG -> if (move == Move.DROP) 0.3 * log2(32.0 / length) else if (locks) (if (astray) 0.7 else 0.7 * max(0.0, log2(96.0 / length))) else if (move == Move.ECHO_OUT) 1.1 else 0.6
        }
        // Nothing to stop short, once the song has already died away.
        if (!locks) cost += 0.25 * (heard(a, o.beat, -2..-1).let { level(a) - a.loudness - it } - 3).coerceIn(0.0, 8.0) + (if (endA - o.beat < 16) 1.0 else 0.0)
        val spot = if (move == Move.DROP) Spot.DROP else if (o.outro) Spot.OUTRO else if (o.phrase) Spot.PHRASE else Spot.BAR
        val share = if (bars == 0) 0.0 else voices / bars
        val doubt = doubt(move)
        if (astray) cost += ASTRAY
        cost += cVoices + cKey + cPull + cGap + cFall + cMove + cStyle + lean.doubt(doubt) + (if (move == last) again else 0.0) + lean.cost(move, length, spot) + lean.bad(move, gap, keys) + lean.voices(share)
        val start = ga.timeAt(o.beat - before)
        val beat = 60 / ga.bpm
        val entry = when {
            !locks -> gb.timeAt(i.beat) - PRE
            loopB > 0 -> gb.timeAt(i.beat - LOOP)
            else -> gb.timeAt(i.beat - before * perBeat)
        }
        if (entry < 0 && !locks && entry < -PRE) return null
        return Transition(
            move, before, after, o.beat, i.beat, perBeat, speedA, if (locks) to else speedA, loopA, loopB, dbToGain(lift).toFloat(), start, entry,
            (before + after) * beat / ((speedA + (if (locks) to else speedA)) / 2), cost,
            "out: %s; in: %s; places %.1f+%.1f voices %.1f key %.1f (%.1f apart) speed %.1f level %.1f+%.1f move %.1f style %.1f".format(o.why, i.why, o.cost, i.cost, cVoices, cKey, far, cPull, cGap, cFall, cMove, cStyle),
            o.phrase, spot, share, doubt,
        )
    }

    /** The level of some bars counted from [beat], once the song is turned to the common loudness. */
    private fun heard(s: SongAnalysis, beat: Int, bars: IntRange): Double {
        val k = s.bars.at(beat)
        return 10 * kotlin.math.log10(bars.sumOf { Bars.power(s.bars.level(k + it)) } / bars.count()) - s.loudness
    }

    /** The level of what is above the bass, likewise. */
    private fun upper(s: SongAnalysis, bar: Int) = 10 * kotlin.math.log10(Bars.power(s.bars.mid(bar)) + Bars.power(s.bars.high(bar))) - s.loudness

    private val lowB = (0 until bb.count).map { bb.low(it) }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size * 4 / 5] }

    /** The usual level of a song's full bars. */
    private fun level(s: SongAnalysis): Double = levels.getOrPut(s) { (0 until s.bars.count).map { s.bars.level(it) }.sorted().let { it[it.size * 7 / 10] } }
    private val levels = HashMap<SongAnalysis, Double>()

    companion object {
        /** A drop is heard where it is; the bars need only not speak against it. */
        private const val LIKELY = 0.5f
        /** The most ms the two basses of a drop swap may come in apart. */
        private const val TOGETHER = 12.0
        /** What two songs together cost when their bars may well not fall together. */
        private const val ASTRAY = 1.2
        /** What the same move costs more each time in a row, up to four times. */
        private const val AGAIN = 0.4
        /** A third echo out in a row only comes where nothing else can be done. */
        private const val ENOUGH = 6.0
        /** Beats that go round when an opening or an ending is too short. */
        const val LOOP = 16
        /** A song dropped in starts this many seconds early, so the deck is open when the drum hits. */
        const val PRE = 0.012
        /** A mix asked for has its handover within so many seconds. */
        const val LATEST = 30.0
        /** A song is not left at a drop sooner than this part of it, unless asked for. */
        private const val EARLIEST_DROP = 0.4
        /** What a drop swap costs before anything speaks for or against it. */
        private const val DROP = 0.7
        /** What a move costs at the very least, besides its places: see cMove and cStyle. */
        private val LEAST_COST = mapOf(Move.BASS_SWAP to 0.3, Move.FILTER to 0.35, Move.LONG to 0.1, Move.ECHO_OUT to 2.2 - 0.6, Move.CUT to 1.9 - 0.5 - 0.6, Move.DROP to DROP - 0.6)
        /** Songs of fewer bars are only faded. */
        const val LEAST = 8
    }
}

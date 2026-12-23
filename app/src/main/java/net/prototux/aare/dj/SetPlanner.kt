package net.prototux.aare.dj

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min

/**
 * The order of a whole evening: looks several songs ahead, so that each change can be a real mix, the
 * speed drifts instead of jumping, and the energy warms up, climbs, peaks and rests. Pure.
 *
 * [blends] tells what can really be done with two songs (see [worth]), for the few that are about to be chosen: speed
 * and key alone don't say. Null when it can't tell. It may take its time: each pair is asked for once.
 */
class SetPlanner(
    private val lead: SongOrder.Lead = SongOrder.Lead.SMART,
    private val shape: Shape = Shape.EVENING,
    /** What the owner's thumbs say of a change from one song to another: above 0 against it. */
    private val liking: (SongOrder.Song, SongOrder.Song) -> Double = { _, _ -> 0.0 },
    private val blends: ((SongOrder.Song, SongOrder.Song) -> Double?)? = null,
) {
    /** How wild the nth song of a set should be ([curve], 0..1), how much that [counts], and how many [peaks] may follow each other. */
    class Shape(val counts: Double = 1.6, val peaks: Int = PEAKS, val curve: (Int) -> Double) {
        companion object { val EVENING = Shape(curve = SetPlanner::curve) }
    }

    private val asked = HashMap<Pair<String, String>, Double?>()

    /** The best of [left] to come after [played] (in order, the one playing last); null when none is left. */
    fun next(played: List<SongOrder.Song>, left: List<SongOrder.Song>): SongOrder.Song? = plan(played, left, 1).firstOrNull()

    /** The [count] best to come after [played], the best first. */
    fun few(played: List<SongOrder.Song>, left: List<SongOrder.Song>, count: Int): List<SongOrder.Song> =
        if (left.isEmpty()) emptyList() else if (lead == SongOrder.Lead.LISTED) left.take(count) else Pool(played, left, emptyMap()).few(emptyList()).take(count).map { left[it] }

    /** The next [count] songs. [fixed]: ids that must come at these places, counted from 0. */
    fun plan(played: List<SongOrder.Song>, left: List<SongOrder.Song>, count: Int, fixed: Map<Int, String> = emptyMap()): List<SongOrder.Song> {
        if (lead == SongOrder.Lead.LISTED) return left.take(count)
        val pool = Pool(played, left, fixed.mapValues { (_, id) -> left.indexOfFirst { it.id == id } }.filterValues { it >= 0 })
        val out = ArrayList<Int>()
        while (out.size < min(count, left.size)) out += pool.best(out)
        return out.map { left[it] }
    }

    private fun really(a: SongOrder.Song, b: SongOrder.Song): Double? = blends?.let { asked.getOrPut(a.id to b.id) { it(a, b) } }

    private class Way(val songs: IntArray, val cost: Double)

    /** What is asked again and again about the songs, worked out once. */
    private inner class Pool(played: List<SongOrder.Song>, private val left: List<SongOrder.Song>, private val fixed: Map<Int, Int>) {
        private val taken = fixed.values.toSet()
        private val past = played.takeLast(ARTISTS)
        private val before = played.size
        private val all = left + past
        /** Speeds on a circle, where twice as fast is the same place. */
        private val speed = DoubleArray(all.size) { i -> all[i].bpm.let { if (it <= 0) Double.NaN else ln(it) / LN2 } }
        private val artist = all.map { it.artist?.trim()?.lowercase()?.ifEmpty { null } }
        /** 0 the calmest of these songs, 1 the wildest: a quiet library has its peaks too. */
        private val energy: DoubleArray
        /** An artist rests this many songs, or fewer when there are few artists. */
        private val rest: Int
        /** How few others a song goes with: such a one is best played when its chance comes. */
        private val lonely = DoubleArray(left.size)

        init {
            val known = all.map { it.drive }.filter { it > 0 }.sorted()
            energy = DoubleArray(all.size) { i ->
                val e = all[i].drive
                if (e == 0.0 || known.first() == known.last()) 0.5
                else (known.count { it < e } + known.count { it == e } / 2.0) / known.size
            }
            rest = min(ARTISTS, artist.toSet().size - 1)
            // In a big library no song is ever the last of its kind that night.
            if (left.size <= SMALL) for (i in left.indices) {
                val friends = left.indices.count { it != i && pull(i, it) < 0.04 && Keys.distance(all[i].key, all[it].key) <= 1 }
                lonely[i] = 1 - min(friends, 6) / 6.0
            }
        }

        private fun pull(a: Int, b: Int): Double {
            val d = abs(speed[a] - speed[b])
            if (d.isNaN()) return Double.NaN
            val r = d - Math.floor(d)
            return min(r, 1 - r) * LN2
        }

        fun best(chosen: List<Int>): Int {
            fixed[chosen.size]?.takeIf { it !in chosen }?.let { return it }
            return few(chosen).first()
        }

        /** The likeliest ones to come next, the best first. */
        fun few(chosen: List<Int>): List<Int> {
            val way = chosen.toIntArray()
            val from = earlier(way, 1)
            return steps(Way(way, 0.0), FIRSTS).map { first ->
                val i = first.songs.last()
                // What was a guess for the rest of the way is asked for the very next change.
                val sure = if (from < 0 || stops(from, i) == 1.0) null else really(all[from], all[i])
                i to ahead(first) + if (sure == null) 0.0 else NO_BLEND * (sure - stops(from, i))
            }.sortedBy { it.second }.map { it.first }
        }

        /** The [count] cheapest ways to go one song on; of those that cost the same, the ones listed first. */
        private fun steps(w: Way, count: Int): List<Way> {
            val some = ArrayList<Way>(count + 1)
            val only = fixed[w.songs.size]?.takeIf { it !in w.songs }
            for (i in left.indices) if (i !in w.songs && (if (only != null) i == only else i !in taken || w.songs.size + taken.size >= left.size)) {
                val c = w.cost + cost(w.songs, i)
                if (some.size == count && c >= some.last().cost) continue
                if (some.size == count) some.removeAt(count - 1)
                some.add(some.indexOfFirst { it.cost > c }.let { if (it < 0) some.size else it }, Way(w.songs + i, c))
            }
            return some
        }

        /** What the best way on from [first] costs in all. */
        private fun ahead(first: Way): Double {
            var ways = listOf(first)
            repeat(min(AHEAD, left.size - first.songs.size)) { ways.flatMap { steps(it, BRANCHES) }.sortedBy { it.cost }.take(WIDTH).let { if (it.isNotEmpty()) ways = it } }
            return ways[0].cost
        }

        private fun stops(a: Int, b: Int) = stops(pull(a, b), Keys.distance(all[a].key, all[b].key))

        /** The song [back] places before the next one, as an index into [all]; -1 before the first. */
        private fun earlier(way: IntArray, back: Int): Int = when {
            back <= way.size -> way[way.size - back]
            back - way.size <= past.size -> left.size + past.size - (back - way.size)
            else -> -1
        }

        /** 0 for a perfect next song; about 1 for each thing one would notice. */
        private fun cost(way: IntArray, b: Int): Double {
            var c = 0.0
            for (k in 1..rest) {
                val e = earlier(way, k)
                if (e < 0) break
                if (artist[b] != null && artist[e] == artist[b]) c += 10 + 2.0 * (rest - k)
            }
            val at = before + way.size
            val e = energy[b]
            val up = abs(e - shape.curve(at))
            c += (if (lead == SongOrder.Lead.ENERGY) 5.0 else shape.counts) * up
            if (e >= PEAK && (1..shape.peaks).all { k -> earlier(way, k).let { it >= 0 && energy[it] >= PEAK } }) c += 3
            c -= 0.5 * lonely[b]
            if (all[b].more) c -= MORE
            val a = earlier(way, 1)
            if (a < 0) return c
            c += liking(all[a], all[b])
            val v = pull(a, b)
            val far = min(4.0, Keys.distance(all[a].key, all[b].key))
            if (lead == SongOrder.Lead.SPEED) c += if (v.isNaN()) 8.0 else 5 * min(3.0, v / Deck.MAX_CHANGE)
            if (lead == SongOrder.Lead.KEY) c += 2.5 * min(3.0, far)
            return c + NO_BLEND * stops(a, b) + (if (v.isNaN()) 0.4 else 6 * min(v, 0.15)) + 0.08 * far
        }
    }

    companion object {
        /** What a song the owner wants more often may cost more than another: half a clash. */
        private const val MORE = 1.2

        /** What the mix between two songs is worth: 1 when the old one has to be stopped short, 0 when they blend, less for a drop swap. */
        fun worth(m: Move, lean: Lean = Lean.NONE): Double = (if (m == Move.ECHO_OUT) 1.0 else if (m == Move.DROP) -0.25 else 0.0) + 0.35 * lean.move(m)

        /** What it costs that two songs can't be blended. */
        private const val NO_BLEND = 3.2

        /**
         * How likely [TransitionPlanner] is to stop the old song short rather than blend, for a speed gap and keys this
         * far apart: a curve through what it did with 1,892 pairs of real songs.
         */
        internal fun stops(gap: Double, keys: Double): Double =
            if (gap.isNaN() || gap > Deck.MAX_CHANGE) 1.0 else 1 / (1 + exp(2.5 - 35 * gap - 0.55 * min(4.0, keys)))

        private val LN2 = ln(2.0)
        private const val AHEAD = 5
        private const val WIDTH = 6
        private const val BRANCHES = 5
        private const val FIRSTS = 10
        private const val SMALL = 400
        /** The same artist not again within this many songs. */
        const val ARTISTS = 5
        /** This many peaks in a row at most. */
        const val PEAKS = 3
        /** The wildest quarter of the songs. */
        const val PEAK = 0.75

        private val WARM = doubleArrayOf(0.25, 0.35, 0.45)
        private val WAVE = doubleArrayOf(0.55, 0.65, 0.75, 0.9, 0.95, 0.85, 0.5, 0.35, 0.45)

        /** How wild the [n]th song should be, 0..1: a warm-up, and then waves. */
        fun curve(n: Int): Double = if (n < WARM.size) WARM[n] else WAVE[(n - WARM.size) % WAVE.size]
    }
}

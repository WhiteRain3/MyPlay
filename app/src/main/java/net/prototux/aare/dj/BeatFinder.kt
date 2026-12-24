package net.prototux.aare.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** How strongly something was hit at each moment, [fps] moments a second. */
internal class Hits(val env: FloatArray, val fps: Double,
    /** Seconds of the song at moment 0. */
    private val zero: Double) {
    fun time(moment: Double) = zero + moment / fps
    fun moment(time: Double) = (time - zero) * fps
}

/**
 * Finds the tempo and a net of sixteenths that lies on the hits of the whole song. Which of them are the beats, and
 * which beat is the first of a bar, is for [BarFinder] to say: here one can't tell.
 *
 * A song made at one speed repeats so exactly that its hits, taken together over minutes, make a needle-sharp line in
 * their spectrum. So wrong tempos (two thirds, say) stand out clearly, and the line's phase gives the place.
 */
internal class Lattice(private val hits: Hits, from: Double, to: Double) {
    private val fps = hits.fps
    private val a = hits.moment(from).toInt().coerceIn(0, hits.env.size)
    private val b = (hits.moment(to).toInt() + 8).coerceIn(a, hits.env.size)
    private val env = if (b - a < fps * 6) FloatArray(0) else sharpen(hits.env, a, b, fps)
    private val soft = blur(env, fps)

    /** Beats counted from anywhere; every quarter of one is a sixteenth. Null when nothing repeats. */
    var grid: BeatGrid? = null
        private set
    /** 0..1: how clearly there is a beat at all. */
    var clear = 0.0
        private set
    /** 0..1: how much stronger this tempo is than the next best that doesn't go with it. */
    var alone = 0.0
        private set
    /** How often a beat came half a beat early or late. */
    private var slips = 0
    /** The figures behind these, for the tests to print. */
    var figures = ""
        private set

    init { if (env.any { it > 0f }) find() }

    private fun find() {
        val (rough, repeats) = tempo() ?: return
        val spec = Lines(soft)
        // The tempo that repeats best may be two thirds of the real one, and so on; the line tells.
        val found = doubleArrayOf(1.0, 2.0 / 3, 1.5, 0.75, 4.0 / 3).filter { it == 1.0 || 60 * fps / rough * it in MIN_BPM..MAX_BPM }.map { m ->
            val p = spec.best(rough / m)
            Triple(p, spec.at(p), if (m == 1.0) 1.25 else 1.0)
        }
        val best = found.maxBy { it.second * it.third }
        alone = 1 - found.filter { it !== best }.maxOf { it.second } / max(1e-9, best.second)
        val period = nice(spec, spec.fine(best.first))
        val first = spec.first(period)
        val on = steady(period, first)
        val g = if (on >= 0.8) BeatGrid(doubleArrayOf(hits.time(a + first), hits.time(a + first + 64 * period)), 64, 0, 0) else {
            val chain = chain(best.first)
            if (chain.size < 8) return
            val times = DoubleArray(chain.size) { peak(chain[it]) }
            slips = (1 until times.size).count { val steps = (times[it] - times[it - 1]) / best.first; abs(steps - Math.rint(steps)) > 0.25 }
            BeatGrid(bend(times, best.first).let { t -> DoubleArray(t.size) { hits.time(a + t[it]) } }, 1, 0, 0)
        }
        grid = g
        clear = clear(g, repeats)
        // Another tempo fits better, or the beats went over to the hits between them now and then: don't count on them.
        if (alone < 0.1 || slips > 1) clear = min(clear, 0.4)
        figures += " on %.2f line %.2f alone %.2f".format(on, best.second, alone)
    }

    /** Music made on a computer runs at whole or half numbers a minute; when one of those fits as well, it is the one. */
    private fun nice(spec: Lines, period: Double): Double {
        val bpm = 60 * fps / period
        val near = listOf(Math.rint(bpm), Math.rint(bpm * 2) / 2).firstOrNull { abs(it - bpm) < 0.06 } ?: return period
        val p = 60 * fps / near
        return if (spec.exactly(p) >= 0.97 * spec.exactly(period)) p else period
    }

    /** The period in moments, and how well the song repeats at it (0..1). */
    private fun tempo(): Pair<Double, Double>? {
        val mean = soft.average()
        val x = FloatArray(soft.size) { (soft[it] - mean).toFloat() }
        val most = min(x.size - 1, (fps * 60 / MIN_BPM * 4).toInt() + 2)
        val ac = DoubleArray(most + 1)
        for (lag in 0..most) {
            var s = 0.0
            for (i in lag until x.size) s += x[i] * x[i - lag]
            ac[lag] = s / (x.size - lag)
        }
        if (ac[0] <= 1e-9) return null
        fun at(lag: Double): Double {
            val i = floor(lag).toInt()
            if (i + 1 > most) return 0.0
            return (ac[i] + (lag - i) * (ac[i + 1] - ac[i])) / ac[0]
        }
        var best = -9.0
        var bestT = 0.0
        var bpm = MIN_BPM
        while (bpm <= MAX_BPM) {
            val t = fps * 60 / bpm
            val comb = (at(t) + at(2 * t) + 0.7 * at(3 * t) + at(4 * t)) / 3.7
            val prior = exp(-0.5 * (log2(bpm / 120) / 0.9).pow(2))
            val s = (comb + 0.05) * prior
            if (s > best) { best = s; bestT = t }
            bpm *= 1.002
        }
        return bestT to max(at(bestT), max(at(2 * bestT), at(4 * bestT)))
    }

    /** The spectrum of the hits over the whole song, seen from its middle so that neighbours share their phase. */
    private inner class Lines(x: FloatArray) {
        private val n = x.size
        private val size = Integer.highestOneBit(max(1024, 4 * n - 1)) * 2
        private val re = FloatArray(size / 2 + 1)
        private val im = FloatArray(size / 2 + 1)
        private val all: Double
        private val from: FloatArray

        init {
            val mean = x.average().toFloat()
            val y = FloatArray(size) { if (it < n) x[it] - mean else 0f }
            from = y.copyOf(n)
            var s = 0.0
            for (i in 0 until n) s += y[i] * y[i]
            all = sqrt(s * n / 2) + 1e-9
            RealFft(size).run(y, 0, FloatArray(size) { 1f }, re, im)
        }

        /** The part that comes [times] a [period]: real and imaginary, 0..1 together. */
        fun part(period: Double, times: Int): Pair<Double, Double> {
            val k = times / period * size
            val i = floor(k).toInt().coerceIn(0, size / 2 - 1)
            var r = 0.0
            var m = 0.0
            for (j in i..i + 1) {
                val w = if (j == i) 1 - (k - i) else k - i
                val turn = 2 * PI * j * (n / 2.0) / size
                val c = cos(turn)
                val s = sin(turn)
                r += w * (re[j] * c - im[j] * s)
                m += w * (re[j] * s + im[j] * c)
            }
            return r / all to m / all
        }

        private fun strength(period: Double, times: Int) = part(period, times).let { hypot(it.first, it.second) }
        fun at(period: Double) = 0.7 * strength(period, 1) + strength(period, 2) + 0.5 * strength(period, 4)

        /** The period near [rough] at which the line is strongest. */
        fun best(rough: Double): Double {
            val steps = ceil(WIDE * n / rough * 16).toInt().coerceAtLeast(1)
            return (-steps..steps).map { rough * exp(WIDE * it / steps) }.maxBy { at(it) }
        }

        /** The same without a grain, until the last beat of the song is known as well as the first. */
        fun fine(rough: Double): Double {
            var step = rough / n / 16
            var p = rough
            repeat(4) { p = (-4..4).map { p * (1 + step * it) }.maxBy(::exactly); step /= 4 }
            return p
        }

        fun exactly(period: Double) = exact(period).let { l -> 0.7 * hypot(l[0].first, l[0].second) + hypot(l[1].first, l[1].second) + 0.5 * hypot(l[2].first, l[2].second) }

        /** [part] for 1, 2 and 4 times a period, added up moment by moment. */
        private fun exact(period: Double): List<Pair<Double, Double>> = intArrayOf(1, 2, 4).map { times ->
            val turn = 2 * PI * times / period
            val dc = cos(turn)
            val ds = sin(turn)
            var c = cos(turn * n / 2.0)
            var s = -sin(turn * n / 2.0)
            var r = 0.0
            var m = 0.0
            for (i in 0 until n) {
                r += from[i] * c; m -= from[i] * s
                val x = c * dc - s * ds
                s = s * dc + c * ds
                c = x
            }
            r / all to m / all
        }

        /** The moment (from the start) of one of the sixteenths. */
        fun first(period: Double): Double {
            val parts = intArrayOf(1, 2, 4).toList().zip(exact(period))
            // One beat put together from its strongest repeats: its highest point is a hit.
            val top = (0 until 960).maxBy { i -> parts.sumOf { (h, z) -> val u = 2 * PI * h * i / 960; z.first * cos(u) - z.second * sin(u) } }
            val at = n / 2.0 + top / 960.0 * period
            return at - floor(at / (period / 4)) * period / 4
        }
    }

    /** Of a turn off the eighths: off the nearest sixteenth, for they may just as well be the ones between. */
    private fun near(turn: Double, times: Int) = if (times == 2) turn - Math.rint(turn * 2) / 2 else turn

    /** How much of the song lies on one straight net, by pieces of 8 seconds. */
    private fun steady(period: Double, first: Double): Double {
        val n = soft.size
        val w = (8 * fps).toInt()
        val mean = soft.average()
        // By eighths or by sixteenths, whichever is the clearer.
        return intArrayOf(2, 4).map { times ->
            var on = 0
            var heard = 0
            var clear = 0.0
            var i = 0
            while (i < max(1, n - w / 2)) {
                var r = 0.0
                var m = 0.0
                var all = 0.0
                val end = min(n, i + w)
                for (j in i until end) {
                    val v = (soft[j] - mean) * (0.5 - 0.5 * cos(2 * PI * (j - i) / (end - i)))
                    val u = 2 * PI * (j - first) * times / period
                    r += v * cos(u); m -= v * sin(u); all += (soft[j] - mean).pow(2)
                }
                val z = hypot(r, m) / (sqrt(all * (end - i)) + 1e-9)
                if (z > 0.08) {
                    heard++
                    clear += z
                    if (abs(near(atan2(m, r) / (2 * PI), times) * period / times / fps) < 0.020) on++
                }
                i += w / 2
            }
            val pieces = max(1, ((n - w / 2) + w / 2 - 1) / (w / 2))
            Triple(clear, on.toDouble() / max(1, heard), heard.toDouble() / pieces)
        }.maxBy { it.first }.let { figures += " heard %.2f".format(it.third); if (it.third < 0.5) 0.0 else it.second }
    }

    /**
     * How far the hits lie from [g]'s sixteenths around each of [beats], by the 8 seconds around: ms, or null where too
     * little is hit to tell. [g] is this net, its beats perhaps numbered otherwise.
     */
    fun off(g: BeatGrid, beats: List<Int>): List<Double?> {
        val n = soft.size
        val mean = soft.average()
        val at = DoubleArray(n) { g.beatAt(hits.time((a + it).toDouble())) }
        val w = (8 * fps).toInt()
        return beats.map { beat ->
            val i = max(0, hits.moment(g.timeAt(beat)).toInt() - a - w / 2)
            val end = min(n, i + w)
            if (end - i < w / 2) return@map null
            intArrayOf(2, 4).map { times ->
                var r = 0.0
                var m = 0.0
                var all = 0.0
                for (j in i until end) {
                    val v = (soft[j] - mean) * (0.5 - 0.5 * cos(2 * PI * (j - i) / (end - i)))
                    val u = 2 * PI * times * at[j]
                    r += v * cos(u); m += v * sin(u); all += (soft[j] - mean).pow(2)
                }
                hypot(r, m) / (sqrt(all * (end - i)) + 1e-9) to near(atan2(m, r) / (2 * PI), times) / times * g.period(beat.toDouble()) * 1000
            }.maxBy { it.first }.takeIf { it.first > 0.08 }?.second
        }
    }

    /** The chain of moments, about a period apart, that catches the most hits. */
    private fun chain(period: Double): IntArray {
        val n = soft.size
        val near = (period / 2).toInt()
        val far = (period * 2).toInt()
        val cost = FloatArray(far + 1) { if (it < near || it == 0) 0f else (-TIGHT * ln(it / period).pow(2)).toFloat() }
        val score = FloatArray(n)
        val back = IntArray(n) { -1 }
        for (i in 0 until n) {
            var best = 0f
            var from = -1
            for (lag in near..min(far, i)) {
                val s = score[i - lag] + cost[lag]
                if (s > best) { best = s; from = i - lag }
            }
            score[i] = soft[i] + best
            back[i] = from
        }
        var end = n - 1
        for (i in max(0, n - far) until n) if (score[i] > score[end]) end = i
        val out = ArrayList<Int>()
        while (end >= 0) { out += end; end = back[end] }
        return IntArray(out.size) { out[out.size - 1 - it] }
    }

    /** The exact place of the hit nearest to [i], between moments. */
    private fun peak(i: Int): Double {
        var p = i
        for (j in max(0, i - 3)..min(env.size - 1, i + 3)) if (env[j] > env[p]) p = j
        if (env[p] <= 0f || p == 0 || p == env.size - 1) return i.toDouble()
        val l = env[p - 1].toDouble()
        val c = env[p].toDouble()
        val r = env[p + 1].toDouble()
        val d = l - 2 * c + r
        return if (d >= 0) p.toDouble() else p + (0.5 * (l - r) / d).coerceIn(-0.5, 0.5)
    }

    /**
     * One time a beat: a short straight line through the beats around each. Where the chain went over from the beats
     * to the hits between them it counts half a beat, so the beats before and after stay the same ones.
     */
    private fun bend(times: DoubleArray, period: Double): DoubleArray {
        val number = DoubleArray(times.size)
        for (i in 1 until times.size) number[i] = number[i - 1] + max(0.5, Math.rint((times[i] - times[i - 1]) / period * 2) / 2)
        val count = number.last().toInt() + 1
        val out = DoubleArray(count)
        var i = 0
        for (k in 0 until count) {
            while (i + 1 < times.size && number[i + 1] <= k) i++
            var n = 0
            var sx = 0.0
            var sy = 0.0
            var sxx = 0.0
            var sxy = 0.0
            for (j in max(0, i - 3) until min(times.size, i + 4)) { val x = number[j]; val y = times[j]; n++; sx += x; sy += y; sxx += x * x; sxy += x * y }
            val d = n * sxx - sx * sx
            val p = if (n < 4 || d <= 0) period else (n * sxy - sx * sy) / d
            out[k] = if (n < 4 || d <= 0) times[i] + (k - number[i]) * period else (sy - p * sx) / n + p * k
        }
        for (k in 1 until count) if (out[k] < out[k - 1] + period * 0.3) out[k] = out[k - 1] + period * 0.3
        return out
    }

    /** How much more happens on the net's strongest line of beats than elsewhere, how well the song repeats, how even it is. */
    private fun clear(g: BeatGrid, repeats: Double): Double = (0..3).maxOf { q -> clear(g, q / 4.0, repeats) }

    private fun clear(g: BeatGrid, shift: Double, repeats: Double): Double {
        val e = soft
        val r = max(1, (fps * 0.018).roundToInt())
        fun most(i: Int): Float { var m = 0f; for (j in max(0, i - r)..min(e.size - 1, i + r)) m = max(m, e[j]); return m }
        val first = g.nextBeat(hits.time(a.toDouble()))
        val last = g.beatAt(hits.time((b - 1).toDouble())).toInt() - 1
        if (last - first < 8) return 0.0
        var on = 0.0
        var found = 0
        for (k in first..last) { val m = most((hits.moment(g.timeAt(k + shift)) - a).roundToInt()); on += m; if (m > 0.6f) found++ }
        on /= last - first + 1
        // What the same number of guesses at random places would catch.
        var rnd = 0.0
        for (k in 0 until 400) rnd += most(((k + 0.5) / 400 * e.size + (k * 7919 % 101) - 50).toInt())
        rnd /= 400
        val share = found.toDouble() / (last - first + 1)
        val contrast = ((on / max(0.05, rnd) - 1.25) / 1.0).coerceIn(0.0, 1.0)
        val again = ((repeats - 0.12) / 0.3).coerceIn(0.0, 1.0)
        val there = ((share - 0.35) / 0.4).coerceIn(0.0, 1.0)
        val c = (contrast * again * there).pow(1.0 / 3)
        if (shift == 0.0 || c > clear) figures = (if ("heard" in figures) figures.substring(figures.indexOf(" heard")).take(11) else "") + " on %.2f elsewhere %.2f repeats %.2f found %.2f".format(on, rnd, repeats, share)
        return c
    }

    companion object {
        const val MIN_BPM = 60.0
        const val MAX_BPM = 200.0
        private const val TIGHT = 120.0
        /** How far the exact tempo may lie from the rough one. */
        private const val WIDE = 0.015

        /** The hits with the slow rise and fall around them taken off, and evened out in strength. */
        private fun sharpen(hits: FloatArray, a: Int, b: Int, fps: Double): FloatArray {
            val n = b - a
            val r = (fps * 0.4).toInt()
            val out = FloatArray(n)
            var sum = 0.0
            var count = 0
            for (i in -r until n) {
                if (i + r < n) { sum += hits[a + i + r]; count++ }
                if (i - r - 1 >= 0) { sum -= hits[a + i - r - 1]; count-- }
                if (i >= 0) out[i] = max(0f, (hits[a + i] - sum / count).toFloat())
            }
            // A loud chorus should not drown the verse: divide by the level of the 8 seconds around.
            val r2 = (fps * 4).toInt()
            val even = FloatArray(n)
            var sq = 0.0
            count = 0
            var all = 0.0
            for (v in out) all += v * v
            val floor = all / n * 0.05
            for (i in -r2 until n) {
                if (i + r2 < n) { sq += out[i + r2] * out[i + r2]; count++ }
                if (i - r2 - 1 >= 0) { sq -= out[i - r2 - 1] * out[i - r2 - 1]; count-- }
                if (i >= 0) { val d = sqrt(max(sq / count, floor)); even[i] = if (d > 1e-6) (out[i] / d).toFloat() else 0f }
            }
            return even
        }

        /** Blurred by 7 ms or so, so hits a few milliseconds off still count as repeats. */
        private fun blur(x: FloatArray, fps: Double): FloatArray {
            val w = FloatArray(4) { exp(-0.5 * (it / (1.3 * fps / 172)).pow(2)).toFloat() }
            return FloatArray(x.size) { i -> var s = 0f; for (d in -3..3) if (i + d in x.indices) s += x[i + d] * w[abs(d)]; s }
        }
    }
}

/**
 * Says which of the net's sixteenths starts a bar. What speaks for a place: the bass drum, but not only there; the
 * snare a beat later; a new chord or bass note; and that parts of the song begin and end there. How much each counts
 * was fitted to songs whose bars are known (docs/design/dj/tight), and so was how sure that makes one.
 */
internal class BarFinder(private val net: BeatGrid, from: Double, to: Double) {
    private val first = ceil(net.beatAt(from) * 4).toInt()
    private val count = max(0, floor(net.beatAt(to) * 4).toInt() - first)
    /** Seconds of every sixteenth of the song. */
    private val times = DoubleArray(count) { net.timeAt((first + it) / 4.0) }
    private val beat = 60 / net.bpm
    private val rows = ArrayList<DoubleArray>()

    /** How hard it was hit there, against the song's average. */
    fun hits(x: FloatArray, fps: Double, zero: Double) {
        var mean = 0.0
        for (v in x) mean += v
        mean = mean / max(1, x.size) * 3 + 1e-9
        val r = 0.0117 * fps
        rows += DoubleArray(count) { k ->
            val at = (times[k] - zero) * fps
            var m = 0.0
            if (r >= 2) { for (j in max(0, at.roundToInt() - 2)..min(x.size - 1, at.roundToInt() + 2)) m = max(m, x[j].toDouble()) }
            else for (j in max(0, floor(at).toInt() - 1)..min(x.size - 1, floor(at).toInt() + 2)) m = max(m, x[j] * (1 - abs(j - at) / 2))
            min(m / mean, 4.0)
        }
    }

    /** Means of [width] figures a moment over any stretch. */
    class Sums(val width: Int, private val size: Int, value: (Int, Int) -> Double) {
        private val s = DoubleArray((size + 1) * width).also { for (i in 0 until size) for (v in 0 until width) it[(i + 1) * width + v] = it[i * width + v] + value(i, v) }
        fun mean(a: Double, b: Double, v: Int): Double {
            if (size == 0) return 0.0
            val i = a.roundToInt().coerceIn(0, size - 1)
            val j = b.roundToInt().coerceIn(i + 1, size)
            return (s[j * width + v] - s[i * width + v]) / (j - i)
        }
    }

    /** How different the notes are [beats] beats before and after. */
    fun change(notes: Sums, fps: Double, zero: Double, beats: Int) {
        val w = beats * beat * fps
        val gap = 0.25 * beat * fps
        val x = DoubleArray(count) { k ->
            val at = (times[k] - zero) * fps
            var p = 0.0
            var a = 1e-12
            var b = 1e-12
            for (v in 0 until notes.width) { val l = notes.mean(at - w, at - gap, v); val r = notes.mean(at + gap, at + w, v); p += l * r; a += l * l; b += r * r }
            1 - p / sqrt(a * b)
        }
        val mean = x.average() + 1e-6
        rows += DoubleArray(count) { min(x[it] / mean, 4.0) }
    }

    /** Where the level (dB) [v] takes a step, over [beats] beats either side: only the sharpest place around counts. */
    fun step(levels: Sums, v: Int, fps: Double, zero: Double, beats: Int, before: Double = 0.25, after: Double = 0.25) {
        val w = beats * beat * fps
        val s = DoubleArray(count) { k ->
            val at = (times[k] - zero) * fps
            min(abs(levels.mean(at + after * beat * fps, at + w, v) - levels.mean(at - w, at - before * beat * fps, v)), 15.0)
        }
        val r = if (beats >= 8) 16 else 8
        rows += DoubleArray(count) { k ->
            var top = s[k] > 2.5
            if (top) for (j in max(0, k - r)..min(count - 1, k + r)) if (s[j] > s[k]) { top = false; break }
            if (top) s[k] / 3 else 0.0
        }
    }

    /** Where the song plainly turns louder or quieter for good, in all its sound ([wave] pairs, first) or its bass. Each such place counts. */
    fun sections(wave: ByteArray) {
        val fps = SongAnalysis.WAVE_RATE.toDouble()
        val n = wave.size / 2
        for (v in 0..1) {
            val x = DoubleArray(n) { (wave[2 * it + v].toInt() and 255) / 255.0 }
            val top = if (n == 0) 1.0 else x.sorted()[(n * 19 / 20).coerceAtMost(n - 1)] + 1e-6
            val s = DoubleArray(n + 1)
            for (i in 0 until n) s[i + 1] = s[i] + sqrt(x[i] / top + 1e-4)
            val step = DoubleArray(count) { k ->
                val i = ((times[k] + 0.003) * fps).roundToInt()
                fun by(beats: Int): Double { val w = (beats * beat * fps).toInt(); return if (w < 1 || i < w || i + w > n) 0.0 else abs(s[i + w] - 2 * s[i] + s[i - w]) / w }
                min(by(8), by(4))
            }
            sums += rows.size
            rows += DoubleArray(count) { k ->
                var peak = step[k] > 0.1
                if (peak) for (j in max(0, k - 16)..min(count - 1, k + 16)) if (step[j] > step[k]) { peak = false; break }
                if (peak) min(step[k] / 0.2, 2.0) / 3 else 0.0
            }
        }
    }

    /** The rows whose places count one by one, not on average. */
    private val sums = ArrayList<Int>()

    /** The bar's sixteen places, each row evened out to mean 0. Of the stretch [from]..[to] (0..1) of the song, for fitting. */
    fun folded(from: Double = 0.0, to: Double = 1.0): Array<DoubleArray> = Array(rows.size) { r ->
        val out = DoubleArray(16)
        val n = IntArray(16)
        for (k in (count * from).toInt() until (count * to).toInt()) { val s = Math.floorMod(first + k, 16); out[s] += rows[r][k]; n[s]++ }
        if (r !in sums) for (s in 0 until 16) out[s] /= max(1, n[s]).toDouble()
        val m = out.average()
        for (s in 0 until 16) out[s] -= m
        out
    }

    class Found(
        /** The net moved so that its beats are beats, and with its bars. */
        val grid: BeatGrid,
        /** 0..1: how likely the beats are the beats, and the first of the bar is the first. */
        val beatSure: Double, val barSure: Double)

    /**
     * [weights]: for each row, one figure for each of [PLACES]. [cues]: rows that tell the same thing (drums, notes,
     * sections); unless most of them name the place by themselves, it is not to be relied on, however clear one of them
     * is. [old]: seconds of a bar's first beat as once found, and what that is worth.
     */
    fun find(weights: Array<DoubleArray>, cues: List<IntRange> = emptyList(), old: Pair<Double, Double>? = null): Found {
        val f = folded()
        fun scores(rows: IntRange) = DoubleArray(16) { s ->
            var x = 0.0
            for (r in rows) for ((p, places) in PLACES.withIndex()) {
                var m = 0.0
                for (q in places) m += f[r][(s + q) % 16]
                x += weights[r][p] * m
            }
            x
        }
        val score = scores(weights.indices)
        if (old != null) { val at = net.beatAt(old.first) * 4; if (abs(at - Math.rint(at)) * beat / 4 < 0.03) score[Math.floorMod(Math.rint(at).toInt(), 16)] += old.second }
        val top = score.max()
        val p = DoubleArray(16) { exp(score[it] - top) }
        val all = p.sum()
        val s = p.indices.maxBy { p[it] }
        val grid = BeatGrid(if (s % 4 == 0) net.anchors else DoubleArray(net.anchors.size) { net.timeAt(it.toDouble() * net.step + (s % 4) / 4.0) }, net.step, s / 4, s / 4)
        val agree = cues.count { c -> scores(c).let { x -> x.indices.maxBy { x[it] } } == s }
        return Found(grid, (0 until 4).sumOf { p[(s + 4 * it) % 16] } / all, p[s] / all * if (2 * agree < cues.size) 0.6 else 1.0)
    }

    companion object {
        /** The places in a bar, in sixteenths, that count alike: one, three, two and four, the eighths and sixteenths between, the last ones. */
        val PLACES = arrayOf(intArrayOf(0), intArrayOf(8), intArrayOf(4, 12), intArrayOf(2, 6, 10, 14), intArrayOf(1, 3, 5, 7, 9, 11, 13, 15), intArrayOf(14), intArrayOf(12))
    }
}

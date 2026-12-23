package net.prototux.aare.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Listens to a whole song once and finds its beats, bars, phrases, key, energy, loudness and shape.
 *
 * [feed] it the song in order, then call [finish]. Only small figures are kept (about 1 MB for a
 * five-minute song), never the sound. The steps are the published ones, written afresh:
 * the rise of the sound in 30 pitch bands marks the hits (spectral flux); how well the hits repeat
 * gives the tempo (autocorrelation); the best chain of hits gives the beats (dynamic programming,
 * after Ellis 2007); a straight line through them gives the grid.
 */
class SongAnalyzer(inRate: Int, private val channels: Int) {
    /** The middle of the sound, and what differs between the two sides. */
    private val down = Resampler(inRate, RATE, 2)
    private var mix = FloatArray(8192)
    private var samples = 0L

    // The last FINE.. COARSE samples, twice over so a window is always in one piece.
    private val ring = FloatArray(2 * COARSE)
    private var w = 0

    private val fft = Fft(FINE)
    private val fineWin = hann(FINE)
    private val re = FloatArray(FINE)
    private val im = FloatArray(FINE)
    private val bandOf = IntArray(FINE / 2) { bin -> bandOf(bin) }
    private val level = FloatArray(BANDS)
    private val last = FloatArray(BANDS)
    private val last2 = FloatArray(BANDS)
    private val flux = Floats()
    /** How much louder it got, in plain amplitude: tells a drum from a bass note, which [flux] does not. */
    private val punch = Floats()
    private val lowPunch = Floats()
    private var lastLow = 0f
    private var lastAll = 0f

    private val slowFft = Fft(COARSE)
    private val slowWin = hann(COARSE)
    private val sre = FloatArray(COARSE)
    private val sim = FloatArray(COARSE)
    /** Per slow frame: 12 notes, then low, mid and high power. */
    private val slow = Floats()

    private val voice = VoiceFinder()

    private val shelf = Biquad.loudnessShelf(RATE.toDouble())
    private val cut = Biquad.loudnessCut(RATE.toDouble())
    private val loud = Floats()
    private var loudSum = 0.0
    private var loudN = 0

    private val bass = Biquad.lowPass(RATE.toDouble(), 150.0)
    private val wave = Floats()
    private var wavePeak = 0f
    private var waveBass = 0f
    private var waveN = 0

    /** [n] frames of interleaved sound. */
    fun feed(x: FloatArray, n: Int, off: Int = 0) {
        if (mix.size < 2 * n) mix = FloatArray(2 * n)
        for (i in 0 until n) {
            var s = 0f
            for (ch in 0 until channels) s += x[(off + i) * channels + ch]
            mix[2 * i] = s / channels
            mix[2 * i + 1] = if (channels == 2) (x[(off + i) * 2] - x[(off + i) * 2 + 1]) / 2 else 0f
        }
        down.run(mix, 0, n) { sample(it[0], it[1]) }
    }

    private fun sample(v: Float, side: Float) {
        ring[w] = v
        ring[w + COARSE] = v
        w = if (w + 1 == COARSE) 0 else w + 1
        samples++
        if (samples % HOP == 0L) fine()
        if (samples % SLOW_HOP == 0L) coarse()
        if (samples % VoiceFinder.HOP == 0L) voice.hear(ring, w + COARSE - VoiceFinder.SIZE)

        val k = cut.run(shelf.run(v.toDouble(), 0), 0)
        val d = cut.run(shelf.run(side.toDouble(), 1), 1)
        loudSum += k * k + d * d
        if (++loudN == LOUD_BLOCK) { loud.add((loudSum / LOUD_BLOCK).toFloat()); loudSum = 0.0; loudN = 0 }

        wavePeak = max(wavePeak, abs(v))
        waveBass = max(waveBass, abs(bass.run(v.toDouble(), 0)).toFloat())
        if (++waveN == RATE / SongAnalysis.WAVE_RATE) {
            wave.add(wavePeak); wave.add(waveBass)
            wavePeak = 0f; waveBass = 0f; waveN = 0
        }
    }

    private fun fine() {
        val from = w + COARSE - FINE
        for (i in 0 until FINE) { re[i] = ring[from + i] * fineWin[i]; im[i] = 0f }
        fft.run(re, im)
        level.fill(0f)
        for (b in 1 until FINE / 2) if (bandOf[b] >= 0) level[bandOf[b]] += sqrt(re[b] * re[b] + im[b] * im[b])
        var up = 0f
        var low = 0f
        var all = 0f
        for (b in 0 until BANDS) {
            all += level[b]
            if (b < LOW_BANDS) low += level[b]
        }
        punch.add((max(0f, low - lastLow) * 2 + max(0f, all - lastAll)) / FINE)
        lowPunch.add(max(0f, low - lastLow))
        lastLow = low
        lastAll = all
        for (b in 0 until BANDS) {
            val v = ln(1 + level[b] * (4f / FINE) * 1000)
            // Against the louder of the last two, so a wobbling note is not taken for a hit.
            val rise = max(0f, v - max(last[b], last2[b]))
            last2[b] = last[b]
            last[b] = v
            up += rise
        }
        flux.add(up / BANDS)
    }

    private fun coarse() {
        for (i in 0 until COARSE) { sre[i] = ring[w + i] * slowWin[i]; sim[i] = 0f }
        slowFft.run(sre, sim)
        val at = slow.size
        repeat(SLOW_VALUES) { slow.add(0f) }
        for (b in 2 until COARSE / 2) {
            val hz = b * RATE.toDouble() / COARSE
            val p = (sre[b] * sre[b] + sim[b] * sim[b]) * (16f / COARSE / COARSE)
            val band = if (hz < ThreeBands.LOW_HZ) 12 else if (hz < ThreeBands.HIGH_HZ) 13 else 14
            slow.a[at + band] += p
            if (hz in 130.0..2100.0) {
                val peak = p >= (sre[b - 1] * sre[b - 1] + sim[b - 1] * sim[b - 1]) * (16f / COARSE / COARSE) &&
                    p >= (sre[b + 1] * sre[b + 1] + sim[b + 1] * sim[b + 1]) * (16f / COARSE / COARSE)
                if (peak) slow.a[at + Math.floorMod((12 * log2(hz / 440)).roundToInt() + 9, 12)] += sqrt(p)
            }
        }
    }

    fun finish(): SongAnalysis {
        down.finish { sample(it[0], it[1]) }
        val seconds = samples.toDouble() / RATE
        // Let the last hits out of the window.
        repeat(COARSE) { sample(0f, 0f) }
        val span = soundSpan(seconds)
        val beats = BeatTracker(flux.array(), punch.array(), RATE.toDouble() / HOP, -LATE / RATE).run(span.first, span.second)
        val loudness = loudness()
        val shape = Shape(slow, beats?.grid, span.first, span.second)
        val grid = beats?.grid?.let { shape.barsAndPhrases(it, lowPunch.array()) }
        val find = grid?.let { PartFinder(slow, flux, voice.moving, it, span.first, span.second) }
        val sure = if (beats == null) 0f else beats.confidence * shape.inFours
        val drive = drive(loudness, beats)
        return SongAnalysis(
            duration = seconds, start = span.first, end = span.second,
            grid = grid, confidence = sure,
            key = shape.key(), energy = drive.roundToInt(), drive = drive.toFloat(), loudness = loudness.toFloat(),
            cues = grid?.let { shape.cues(it) } ?: emptyList(),
            wave = waveBytes(seconds),
            bars = find?.bars ?: Bars.NONE, parts = find?.parts() ?: emptyList(),
        )
    }

    private fun soundSpan(seconds: Double): Pair<Double, Double> {
        var top = 0f
        for (i in 0 until loud.size) top = max(top, loud.a[i])
        val floor = max(top * 1e-4f, 1e-7f) // 40 dB under the loudest, or -70
        var a = 0
        while (a < loud.size && loud.a[a] < floor) a++
        var b = loud.size - 1
        while (b > a && loud.a[b] < floor) b--
        if (a >= loud.size) return 0.0 to seconds
        val s = LOUD_BLOCK.toDouble() / RATE
        return a * s to min(seconds, (b + 1) * s)
    }

    /** Of both channels. The mean loudness of the blocks that are not much quieter than the rest (as BS.1770 gates it). */
    private fun loudness(): Double {
        fun mean(over: Double): Double {
            var s = 0.0
            var n = 0
            for (i in 0 until loud.size) if (loud.a[i] > over) { s += loud.a[i]; n++ }
            return if (n == 0) 0.0 else s / n
        }
        val m = mean(mean(1e-7) * 0.1)
        return if (m <= 0) -70.0 else -0.691 + 10 * log10(2 * m)
    }

    private fun drive(loudness: Double, beats: BeatTracker.Beats?): Double {
        var hits = 0.0
        for (i in 0 until flux.size) hits += flux.a[i]
        hits = hits / max(1, flux.size)
        val busy = ((hits - 0.02) / 0.13).coerceIn(0.0, 1.0)
        val loudly = ((loudness + 23) / 18).coerceIn(0.0, 1.0)
        val fast = if (beats == null || beats.confidence < SongAnalysis.SURE) 0.3 else ((beats.grid.bpm - 70) / 80).coerceIn(0.0, 1.0)
        return (1 + 9 * (0.45 * busy + 0.35 * loudly + 0.2 * fast)).coerceIn(1.0, 10.0)
    }

    private fun waveBytes(seconds: Double): ByteArray {
        val n = min(wave.size, 2 * (seconds * SongAnalysis.WAVE_RATE).toInt())
        return ByteArray(n) { (wave.a[it] * 255).roundToInt().coerceIn(0, 255).toByte() }
    }

    companion object {
        internal const val RATE = 22_050
        internal const val HOP = 128
        private const val FINE = 512
        internal const val COARSE = 4096
        internal const val SLOW_HOP = 1024
        internal const val SLOW_VALUES = 15
        private const val BANDS = 30
        private const val LOW_BANDS = 4
        private const val LOUD_BLOCK = RATE / 10
        /** Samples between a hit and the end of the window in which it shows most. Measured in the tests. */
        private const val LATE = 175.0

        private fun bandOf(bin: Int): Int {
            val hz = bin * RATE.toDouble() / FINE
            if (hz < 40) return -1
            return (BANDS * ln(hz / 40) / ln(10_000.0 / 40)).toInt().let { if (it >= BANDS) -1 else it }
        }
    }
}

/** A list of floats that grows. */
internal class Floats(cap: Int = 1024) {
    var a = FloatArray(cap)
    var size = 0
        private set

    fun add(v: Float) {
        if (size == a.size) a = a.copyOf(size * 2)
        a[size++] = v
    }

    fun array() = a.copyOf(size)
}

/** Finds the tempo and the beats from how strongly something was hit at each moment. */
internal class BeatTracker(
    private val hits: FloatArray,
    private val punch: FloatArray,
    /** Moments a second. */
    private val fps: Double,
    /** Added to a moment's time: the hit happened a little before it showed. */
    private val offset: Double,
) {
    class Beats(val grid: BeatGrid, val confidence: Float)

    private fun time(frame: Double) = (frame + 1) / fps + offset
    private fun frame(time: Double) = (time - offset) * fps - 1

    fun run(from: Double, to: Double): Beats? {
        val a = frame(from).toInt().coerceIn(0, hits.size)
        val b = (frame(to).toInt() + 8).coerceIn(a, hits.size)
        if (b - a < fps * 6) return null
        val env = sharpen(a, b)
        if (env.all { it == 0f }) return null
        val (period, repeats) = tempo(env) ?: return null
        val chain = chain(env, period)
        if (chain.size < 8) return null
        val times = DoubleArray(chain.size) { peak(env, chain[it]) }
        val raw = straighten(env, times, period)
        val grid = raw.first
        val anchors = DoubleArray(grid.size) { time(grid[it] + a) }
        val step = if (grid.size == 2) raw.second else 1
        val g = onTheBeat(BeatGrid(anchors, step, 0, 0), from, to)
        return Beats(g, confidence(env, g, a, repeats))
    }

    /**
     * Hits halfway between the beats can be as many as those on them (a bass that answers the drum).
     * The drum is the louder, so the grid moves over by half a beat if that is where the punch is.
     */
    private fun onTheBeat(g: BeatGrid, from: Double, to: Double): BeatGrid {
        fun mean(shift: Double): Double {
            var s = 0.0
            var n = 0
            for (k in g.nextBeat(from)..g.beatAt(to).toInt()) {
                val i = frame(g.timeAt(k + shift)).roundToInt()
                var m = 0f
                for (j in max(0, i - 3)..min(punch.size - 1, i + 3)) m = max(m, punch[j])
                s += m; n++
            }
            return s / max(1, n)
        }
        if (mean(0.5) < 1.2 * mean(0.0)) return g
        val count = g.anchors.size
        return BeatGrid(DoubleArray(count) { g.timeAt(it * g.step + 0.5) }, g.step, 0, 0)
    }

    /** The hits with the slow rise and fall around them taken off, and evened out in strength. */
    private fun sharpen(a: Int, b: Int): FloatArray {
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

    /** The period in moments, and how well the song repeats at it (0..1). */
    private fun tempo(env: FloatArray): Pair<Double, Double>? {
        // Blurred a little, so hits a few milliseconds off still count as repeats.
        val e = blur(env)
        val mean = e.average()
        val x = FloatArray(e.size) { (e[it] - mean).toFloat() }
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

    /** The chain of moments, about a period apart, that catches the most hits. */
    private fun chain(env: FloatArray, period: Double): IntArray {
        val e = blur(env)
        val n = e.size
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
            score[i] = e[i] + best
            back[i] = from
        }
        var end = n - 1
        for (i in max(0, n - far) until n) if (score[i] > score[end]) end = i
        val out = ArrayList<Int>()
        while (end >= 0) { out += end; end = back[end] }
        return IntArray(out.size) { out[out.size - 1 - it] }
    }

    /** The exact place of the hit nearest to [i], between moments. */
    private fun peak(env: FloatArray, i: Int): Double {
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
     * A straight line through the beats if they lie on one: two times, and how many beats lie between
     * them. Otherwise one time a beat, smoothed.
     */
    private fun straighten(env: FloatArray, times: DoubleArray, period: Double): Pair<DoubleArray, Int> {
        // Number the beats (the chain may skip or squeeze one), then fit, dropping strays.
        val number = DoubleArray(times.size)
        for (i in 1 until times.size) number[i] = number[i - 1] + max(1.0, ((times[i] - times[i - 1]) / period).roundToInt().toDouble())
        val strong = BooleanArray(times.size) { env[times[it].roundToInt().coerceIn(0, env.size - 1)] > 0.5f }
        if (strong.count { it } < 8) strong.fill(true)
        var line = fit(number, times, strong, null) ?: (times[0] to period)
        var limit = fps * 0.2
        repeat(6) {
            line = fit(number, times, strong, Triple(line.first, line.second, limit)) ?: line
            limit = max(fps * 0.025, limit * 0.6)
        }
        line = comb(env, line, number.last())
        val on = times.indices.count { strong[it] && abs(times[it] - line.first - number[it] * line.second) < fps * 0.020 }
        if (on >= 0.7 * strong.count { it }) {
            val n = max(1, number.last().roundToInt())
            return doubleArrayOf(line.first, line.first + line.second * n) to n
        }
        return bend(times, number, period) to 1
    }

    /** Least squares through the chosen beats, near [near] (first, period, how far off is allowed) if given. */
    private fun fit(x: DoubleArray, y: DoubleArray, use: BooleanArray, near: Triple<Double, Double, Double>?): Pair<Double, Double>? {
        var n = 0
        var sx = 0.0
        var sy = 0.0
        var sxx = 0.0
        var sxy = 0.0
        for (i in x.indices) {
            if (!use[i] || near != null && abs(y[i] - near.first - near.second * x[i]) > near.third) continue
            n++; sx += x[i]; sy += y[i]; sxx += x[i] * x[i]; sxy += x[i] * y[i]
        }
        val d = n * sxx - sx * sx
        if (n < 4 || d <= 0) return null
        val b = (n * sxy - sx * sy) / d
        return (sy - b * sx) / n to b
    }

    /** Slides the line a little to where it catches the most, over the whole song at once. */
    private fun comb(env: FloatArray, line: Pair<Double, Double>, beats: Double): Pair<Double, Double> {
        val e = blur(env)
        val n = beats.toInt()
        fun score(first: Double, period: Double): Double {
            var s = 0.0
            for (k in 0..n) {
                val t = first + k * period
                val i = floor(t).toInt()
                if (i < 0 || i + 1 >= e.size) continue
                s += e[i] + (t - i) * (e[i + 1] - e[i])
            }
            return s
        }
        var best = line
        var top = score(line.first, line.second)
        // Turn about the middle of the song, so the two searches do not pull on each other.
        for (fine in doubleArrayOf(0.25, 0.05)) {
            val mid = best
            for (turn in -20..20) for (slide in -8..8) {
                val p = mid.second + turn * fine / max(8, n)
                val f = mid.first + slide * fine - (p - mid.second) * n / 2
                val s = score(f, p)
                if (s > top) { top = s; best = f to p }
            }
        }
        return best
    }

    /** One time a beat: a short straight line through the beats around each. */
    private fun bend(times: DoubleArray, number: DoubleArray, period: Double): DoubleArray {
        val count = number.last().toInt() + 1
        val out = DoubleArray(count)
        val all = BooleanArray(times.size) { true }
        var i = 0
        for (k in 0 until count) {
            while (i + 1 < times.size && number[i + 1] <= k) i++
            val a = max(0, i - 3)
            val b = min(times.size, i + 4)
            val x = number.copyOfRange(a, b)
            val y = times.copyOfRange(a, b)
            val l = fit(x, y, all, null) ?: (times[i] - number[i] * period to period)
            out[k] = l.first + l.second * k
        }
        for (k in 1 until count) if (out[k] < out[k - 1] + period * 0.3) out[k] = out[k - 1] + period * 0.3
        return out
    }

    /** How much more happens on the beat than elsewhere, how well the song repeats, how even the beats are. */
    private fun confidence(env: FloatArray, g: BeatGrid, a: Int, repeats: Double): Float {
        val e = blur(env)
        val first = g.nextBeat(time(a.toDouble()))
        val last = g.beatAt(time((a + env.size - 1).toDouble())).toInt()
        if (last - first < 8) return 0f
        var on = 0.0
        var found = 0
        for (k in first..last) {
            val i = (frame(g.timeAt(k)) - a).roundToInt()
            var m = 0f
            for (j in max(0, i - 3)..min(e.size - 1, i + 3)) m = max(m, e[j])
            on += m
            if (m > 0.6f) found++
        }
        on /= last - first + 1
        // What the same number of guesses at random places would catch.
        var rnd = 0.0
        for (k in 0 until 400) {
            val i = ((k + 0.5) / 400 * e.size + (k * 7919 % 101) - 50).toInt()
            var m = 0f
            for (j in max(0, i - 3)..min(e.size - 1, i + 3)) m = max(m, e[j])
            rnd += m
        }
        rnd /= 400
        lastFigures = "on %.2f elsewhere %.2f repeats %.2f found %.2f".format(on, rnd, repeats, found.toDouble() / (last - first + 1))
        val contrast = ((on / max(0.05, rnd) - 1.25) / 1.0).coerceIn(0.0, 1.0)
        val again = ((repeats - 0.12) / 0.3).coerceIn(0.0, 1.0)
        val there = ((found.toDouble() / (last - first + 1) - 0.35) / 0.4).coerceIn(0.0, 1.0)
        return (contrast * again * there).pow(1.0 / 3).toFloat()
    }

    /** The figures behind the last confidence, for the tests to print. */
    var lastFigures = ""
        private set

    private fun blur(x: FloatArray) = FloatArray(x.size) { i ->
        var s = 0f
        for (d in -3..3) if (i + d in x.indices) s += x[i + d] * BLUR[abs(d)]
        s
    }

    companion object {
        const val MIN_BPM = 60.0
        const val MAX_BPM = 200.0
        private const val TIGHT = 120.0
        private val BLUR = FloatArray(4) { exp(-0.5 * (it / 1.3).pow(2)).toFloat() }
    }
}

/** Bars, phrases, key and the parts of a song, from its notes and its low, mid and high power. */
internal class Shape(private val slow: Floats, beats: BeatGrid?, private val start: Double, private val end: Double) {
    private val frames = slow.size / SongAnalyzer.SLOW_VALUES
    private val fps = SongAnalyzer.RATE.toDouble() / SongAnalyzer.SLOW_HOP
    private val width = SongAnalyzer.SLOW_VALUES

    /** 1 when nothing speaks against four beats to a bar, less for a waltz. */
    var inFours = 1f
        private set

    private val firstBeat = beats?.nextBeat(max(0.0, start - 0.05)) ?: 0
    private val count = beats?.let { max(0, floor(it.beatAt(end)).toInt() - firstBeat) } ?: 0
    /** Per beat: 12 notes, then low, mid and high power. */
    private val perBeat = Array(count) { k -> between(beats!!.timeAt(firstBeat + k), beats.timeAt(firstBeat + k + 1)) }

    /** The middles of the slow windows lie half a window before their ends. */
    private fun frameAt(time: Double) = ((time + SongAnalyzer.COARSE / 2.0 / SongAnalyzer.RATE) * fps - 1).roundToInt()

    private fun between(a: Double, b: Double): FloatArray {
        val out = FloatArray(width)
        val i0 = frameAt(a).coerceIn(0, frames - 1)
        val i1 = max(i0 + 1, frameAt(b)).coerceAtMost(frames)
        for (i in i0 until i1) for (v in 0 until width) out[v] += slow.a[i * width + v]
        for (v in 0 until width) out[v] /= i1 - i0
        return out
    }

    private fun unlike(a: FloatArray, b: FloatArray): Double {
        var p = 0.0
        var x = 1e-9
        var y = 1e-9
        for (v in 0 until 12) { p += a[v] * b[v]; x += a[v] * a[v]; y += b[v] * b[v] }
        return 1 - p / sqrt(x * y)
    }

    fun barsAndPhrases(g: BeatGrid, punch: FloatArray): BeatGrid {
        if (count < 8) return g
        // A bar starts where the chord changes and the bass comes down hardest.
        val change = DoubleArray(count) { if (it == 0) 0.0 else unlike(sum(it - 1, it), sum(it, it + 1)) }
        val hitFps = SongAnalyzer.RATE.toDouble() / SongAnalyzer.HOP
        val bass = DoubleArray(count) { k ->
            val i = (g.timeAt(firstBeat + k) * hitFps).roundToInt()
            var m = 0f
            for (j in max(0, i - 2)..min(punch.size - 1, i + 5)) m = max(m, punch[j])
            m.toDouble()
        }
        fun even(x: DoubleArray): DoubleArray { val m = x.average(); val d = sqrt(x.sumOf { (it - m) * (it - m) } / x.size) + 1e-6; return DoubleArray(x.size) { ((x[it] - m) / d).coerceIn(-2.0, 3.0) } }
        val c = even(change)
        val b = even(bass)
        val mark = DoubleArray(count) { 1.0 * c[it] + 0.8 * b[it] }
        fun best(every: Int, x: DoubleArray): Pair<Int, Double> = (0 until every).map { o ->
            var s = 0.0; var n = 0
            for (k in o until x.size step every) { s += x[k]; n++ }
            o to s / max(1, n)
        }.maxBy { it.second }
        val four = best(4, mark)
        val three = best(3, mark)
        // Threes only beat fours when the bars really are three long.
        if (three.second > 0.35 && three.second > four.second * 1.6) inFours = 0.4f

        // A phrase starts where the 4 bars after differ most from the 4 bars before.
        val bars = (count - four.first) / 4
        var phrase = 0
        if (bars >= 16) {
            val bar = Array(bars) { sum(four.first + 4 * it, four.first + 4 * it + 4) }
            val news = DoubleArray(bars) { if (it < 4 || it > bars - 4) 0.0 else novelty(bar, it, 4) }
            val top = max(news.max(), 1.0) // under 1 it is only the player's unevenness
            // With little to go by, phrases are counted from the first bar.
            phrase = best(8, DoubleArray(bars) { (news[it] / top).pow(1.5) + if (it % 8 == 0) 0.15 else 0.0 }).first
        }
        val barBeat = firstBeat + four.first
        return BeatGrid(g.anchors, g.step, Math.floorMod(barBeat, 4), Math.floorMod(barBeat + 4 * phrase, 32))
    }

    private fun sum(a: Int, b: Int): FloatArray {
        val out = FloatArray(width)
        for (k in max(0, a) until min(count, b)) for (v in 0 until width) out[v] += perBeat[k][v]
        return out
    }

    private fun db(v: Float) = 10 * log10(v + 1e-7)

    private fun novelty(bar: Array<FloatArray>, at: Int, r: Int): Double {
        val a = FloatArray(width)
        val b = FloatArray(width)
        for (k in 1..r) for (v in 0 until width) { a[v] += bar[at - k][v] / r; b[v] += bar[at + k - 1][v] / r }
        return unlike(a, b) * 6 + (12..14).sumOf { min(12.0, abs(db(a[it]) - db(b[it]))) } / 9
    }

    fun key(): Int {
        val notes = DoubleArray(12)
        for (i in 0 until frames) {
            var top = 1e-6f
            for (v in 0 until 12) top = max(top, slow.a[i * width + v])
            if (top > 1e-4f) for (v in 0 until 12) notes[v] += slow.a[i * width + v] / top
        }
        if (notes.sum() < 1e-6) return -1
        fun match(profile: DoubleArray, root: Int): Double {
            val mp = profile.average()
            val mn = notes.average()
            var p = 0.0
            var x = 1e-9
            var y = 1e-9
            for (v in 0 until 12) {
                val a = notes[(v + root) % 12] - mn
                val b = profile[v] - mp
                p += a * b; x += a * a; y += b * b
            }
            return p / sqrt(x * y)
        }
        val best = (0 until 24).maxBy { match(if (it < 12) MAJOR else MINOR, it % 12) }
        return if (match(if (best < 12) MAJOR else MINOR, best % 12) < 0.3) -1 else best
    }

    fun cues(g: BeatGrid): List<SongAnalysis.Cue> {
        if (count < 8) return emptyList()
        val first = g.timeAt(g.nextBar(start - 0.05))
        val out = arrayListOf(SongAnalysis.Cue(SongAnalysis.Cue.Kind.FIRST_BEAT, first))
        // The level of each phrase half (4 bars), against the song's full parts.
        // A song cut to start right on a beat can have that beat a hair before its first sample.
        val from = g.nextPhrase(g.timeAt(g.nextBar(start - 0.05))).let { p -> generateSequence(p) { it - 16 }.takeWhile { it >= firstBeat }.lastOrNull() ?: (p + 16) }
        val halves = (firstBeat + count - from) / 16
        if (halves < 4) return out
        val level = DoubleArray(halves) { val s = sum(from - firstBeat + 16 * it, from - firstBeat + 16 * it + 16); db((s[12] + s[13] + s[14]) / 16) }
        val low = DoubleArray(halves) { val s = sum(from - firstBeat + 16 * it, from - firstBeat + 16 * it + 16); db(s[12] / 16) }
        val fullLevel = level.sorted()[halves * 3 / 4]
        val fullLow = low.sorted()[halves * 3 / 4]
        fun full(i: Int) = level[i] > fullLevel - 4 && low[i] > fullLow - 6
        fun time(i: Int) = g.timeAt(from + 16 * i)
        val a = (0 until halves).firstOrNull { full(it) } ?: return out
        val z = (0 until halves).last { full(it) }
        if (a > 0) out += SongAnalysis.Cue(SongAnalysis.Cue.Kind.FULL, time(a))
        (a + 1 until z).filter { !full(it) }.minByOrNull { level[it] }?.let { deep ->
            var s = deep
            while (s - 1 > a && !full(s - 1)) s--
            out += SongAnalysis.Cue(SongAnalysis.Cue.Kind.BREAK, time(s))
        }
        if (z + 1 < halves) out += SongAnalysis.Cue(SongAnalysis.Cue.Kind.OUTRO, time(z + 1))
        return out
    }

    companion object {
        // How well each note fits a key, as listeners rated them (Krumhansl and Kessler, 1982).
        private val MAJOR = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
        private val MINOR = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)
    }
}

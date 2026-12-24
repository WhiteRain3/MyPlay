package net.prototux.aare.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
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
 * the rise of the sound in 30 pitch bands marks the hits (spectral flux). [Lattice] and [BarFinder] make beats and bars of them.
 */
class SongAnalyzer(inRate: Int, private val channels: Int) {
    /** The middle of the sound, and what differs between the two sides. */
    private val down = Resampler(inRate, RATE, 2)
    private var mix = FloatArray(8192)
    private var samples = 0L

    // The last FINE.. COARSE samples, twice over so a window is always in one piece.
    private val ring = FloatArray(2 * COARSE)
    private var w = 0

    private val fft = RealFft(FINE)
    private val fineWin = hann(FINE)
    private val re = FloatArray(FINE)
    private val im = FloatArray(FINE)
    private val bandOf = IntArray(FINE / 2) { bin -> bandOf(bin) }
    private val level = FloatArray(BANDS)
    private val last = FloatArray(BANDS)
    private val last2 = FloatArray(BANDS)
    private val flux = Floats()
    /** The same in three parts, bass, middle and treble: how much of a rise, and how much louder in plain amplitude, which tells a drum from a note. */
    private val rises = Array(3) { Floats() }
    private val punches = Array(3) { Floats() }
    private val part = FloatArray(3)
    private val lastPart = FloatArray(3)
    private val lastLog = FloatArray(3)
    private val lastLog2 = FloatArray(3)

    private val slowFft = RealFft(COARSE)
    private val slowWin = hann(COARSE)
    private val sre = FloatArray(COARSE)
    private val sim = FloatArray(COARSE)
    /** Per slow frame: 12 notes, then low, mid and high power, then the 12 notes of the bass. */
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
        fft.run(ring, from, fineWin, re, im)
        level.fill(0f)
        part.fill(0f)
        for (b in 1 until FINE / 2) if (bandOf[b] >= 0) {
            val m = sqrt(re[b] * re[b] + im[b] * im[b])
            level[bandOf[b]] += m
            part[if (b < MID_BIN) 0 else if (b < HIGH_BIN) 1 else 2] += m
        }
        var up = 0f
        for (v in 0..2) {
            val l = ln(1 + part[v] * (4f / FINE) * 100)
            rises[v].add(max(0f, l - max(lastLog[v], lastLog2[v])))
            lastLog2[v] = lastLog[v]
            lastLog[v] = l
            punches[v].add(max(0f, part[v] - lastPart[v]) / FINE)
            lastPart[v] = part[v]
        }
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
        slowFft.run(ring, w, slowWin, sre, sim)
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
            if (b in 7 until 50) {
                val l = sqrt(sre[b - 1] * sre[b - 1] + sim[b - 1] * sim[b - 1])
                val c = sqrt(sre[b] * sre[b] + sim[b] * sim[b])
                val r = sqrt(sre[b + 1] * sre[b + 1] + sim[b + 1] * sim[b + 1])
                if (c >= l && c >= r) {
                    val d = l - 2 * c + r
                    val off = if (d < 0) (0.5f * (l - r) / d).coerceIn(-0.5f, 0.5f) else 0f
                    slow.a[at + 15 + Math.floorMod((12 * log2((b + off) * RATE.toDouble() / COARSE / 440)).roundToInt() + 9, 12)] += c
                }
            }
        }
    }

    fun finish(): SongAnalysis {
        down.finish { sample(it[0], it[1]) }
        val seconds = samples.toDouble() / RATE
        // Let the last hits out of the window.
        repeat(COARSE) { sample(0f, 0f) }
        val span = soundSpan(seconds)
        val drawn = waveBytes(seconds)
        val net = Lattice(Hits(flux.array(), FPS, ZERO), span.first, span.second)
        val found = net.grid?.let { bars(it, seconds).find(HEARD, CUES) }
        val shape = Shape(slow, found?.grid, span.first, span.second)
        var grid = found?.grid?.let { shape.phrases(it) }
        var barSure = if (found == null) 0f else found.barSure.toFloat() * shape.inFours * (if (found.grid.steady) 1f else 0.8f)
        var find = grid?.let { PartFinder(slow, flux, voice.moving, it, span.first, span.second) }
        var drops = if (grid == null || find == null) emptyList() else DropFinder(grid, drawn, rises[0].array()).drops(find.bars, find.parts())
        // Songs drop on the first beat of a bar. That is worth more than a bar only guessed at.
        val by = drops.filter { it.sure }.map { Math.floorMod(it.beat - grid!!.bar, BeatGrid.BAR_BEATS) }.distinct().singleOrNull() ?: 0
        if (by != 0 && barSure < BAR_BY_DROP) {
            grid = shape.phrases(grid!!.barMoved(by))
            find = PartFinder(slow, flux, voice.moving, grid, span.first, span.second)
            drops = DropFinder(grid, drawn, rises[0].array()).drops(find.bars, find.parts())
            barSure = BAR_BY_DROP * shape.inFours
        }
        val loudness = loudness()
        val sure = if (found == null) 0f else min(net.clear, sureOf(found.beatSure)).toFloat() * shape.inFours
        val drive = drive(loudness, grid, sure)
        return SongAnalysis(
            duration = seconds, start = span.first, end = span.second,
            grid = grid, confidence = sure,
            key = shape.key(), energy = drive.roundToInt(), drive = drive.toFloat(), loudness = loudness.toFloat(),
            cues = grid?.let { shape.cues(it) } ?: emptyList(),
            wave = drawn,
            bars = find?.bars ?: Bars.NONE, parts = find?.parts() ?: emptyList(),
            barSure = barSure, drops = drops, heard = true,
            loose = if (grid == null || find == null) ByteArray(0) else net.off(grid, List(find.bars.count) { k -> find.bars.beat(k) })
                .map { (if (it == null) SongAnalysis.UNHEARD else abs(it).roundToInt().coerceAtMost(SongAnalysis.UNHEARD - 1)).toByte() }.toByteArray(),
        )
    }

    /** All that speaks for one place of the bar or another. */
    internal fun bars(net: BeatGrid, seconds: Double): BarFinder = BarFinder(net, 0.03, seconds - 0.03).apply {
        hits(flux.array(), FPS, ZERO)
        for (x in rises) hits(x.array(), FPS, ZERO)
        for (x in punches) hits(x.array(), FPS, ZERO)
        val n = slow.size / SLOW_VALUES
        fun notes(from: Int): BarFinder.Sums {
            val top = FloatArray(n) { i -> var m = 1e-9f; for (v in 0 until 12) m = max(m, slow.a[i * SLOW_VALUES + from + v]); m }
            return BarFinder.Sums(12, n) { i, v -> (slow.a[i * SLOW_VALUES + from + v] / top[i]).toDouble() }
        }
        for (x in listOf(notes(0), notes(15))) for (beats in intArrayOf(1, 2, 4)) change(x, SLOW_FPS, SLOW_ZERO, beats)
        val levels = BarFinder.Sums(3, n) { i, v -> 10 * log10(slow.a[i * SLOW_VALUES + 12 + v] + 1e-7) }
        for (v in 0..2) step(levels, v, SLOW_FPS, SLOW_ZERO, 8)
        step(levels, 2, SLOW_FPS, SLOW_ZERO, 2)
        step(levels, 0, SLOW_FPS, SLOW_ZERO, 2)
        sections(waveBytes(seconds))
    }

    internal fun fluxes() = flux.array()

    /** For fitting: the net and what was gathered, once [finish] is done. */
    internal fun gathered(a: SongAnalysis): Pair<BeatGrid, BarFinder>? =
        Lattice(Hits(flux.array(), FPS, ZERO), a.start, a.end).grid?.let { it to bars(it, a.duration) }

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

    private fun drive(loudness: Double, grid: BeatGrid?, sure: Float): Double {
        var hits = 0.0
        for (i in 0 until flux.size) hits += flux.a[i]
        hits = hits / max(1, flux.size)
        val busy = ((hits - 0.02) / 0.13).coerceIn(0.0, 1.0)
        val loudly = ((loudness + 23) / 18).coerceIn(0.0, 1.0)
        val fast = if (grid == null || sure < SongAnalysis.SURE) 0.3 else ((grid.bpm - 70) / 80).coerceIn(0.0, 1.0)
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
        internal const val SLOW_VALUES = 27
        private const val BANDS = 30
        /** The first bins over 150 and 2000 Hz. */
        private const val MID_BIN = 4
        private const val HIGH_BIN = 47
        private const val LOUD_BLOCK = RATE / 10
        /** Samples between a hit and the end of the window in which it shows most. Measured in the tests. */
        private const val LATE = 175.0
        internal const val FPS = RATE.toDouble() / HOP
        /** When the first moment was, in seconds of the song; and of the slow ones, whose window is longer. */
        internal const val ZERO = (HOP - LATE) / RATE
        private const val SLOW_FPS = RATE.toDouble() / SLOW_HOP
        private const val SLOW_ZERO = -(LATE + SLOW_HOP) / RATE
        /** How sure a bar is that was found by a drop. */
        private const val BAR_BY_DROP = 0.55f

        /** Sure of the beats (0.5 and up, [SongAnalysis.SURE]) from two to one on. */
        internal fun sureOf(likely: Double) = (likely * 0.75).let { if (likely > 0.9) 1.0 else it }

        /** Which rows of [bars] are of drums, of notes and of the song's sections. */
        private val CUES = listOf(0..6, 7..12, 13..19)
        /** What each row of [bars] says for each of [BarFinder.PLACES]. Fitted, see docs/design/dj/tight. */
        internal val HEARD = arrayOf(
            doubleArrayOf(0.160, 0.017, 0.053, 0.012, -0.012, 0.065, 0.115),
            doubleArrayOf(0.233, 0.045, 0.023, 0.001, -0.012, -0.066, 0.075),
            doubleArrayOf(0.079, -0.071, 0.036, 0.039, -0.015, 0.134, 0.080),
            doubleArrayOf(0.149, 0.020, 0.011, 0.016, -0.010, 0.036, 0.044),
            doubleArrayOf(0.388, 0.137, 0.008, -0.018, -0.015, -0.062, 0.039),
            doubleArrayOf(-0.039, -0.038, 0.096, 0.035, -0.019, 0.169, 0.222),
            doubleArrayOf(0.172, 0.022, 0.030, 0.008, -0.010, 0.003, 0.074),
            doubleArrayOf(0.689, -0.153, -0.345, -0.402, 0.704, -0.258, 0.029),
            doubleArrayOf(0.662, -0.417, -0.345, -0.801, 0.822, 0.240, -0.218),
            doubleArrayOf(0.950, -0.585, -1.371, -2.129, -0.161, 0.228, -0.115),
            doubleArrayOf(0.483, -0.155, -0.315, 0.246, 0.444, -0.162, -0.024),
            doubleArrayOf(0.364, -0.104, -0.428, -0.604, 0.462, 0.094, -0.100),
            doubleArrayOf(0.549, -0.110, -1.455, -1.593, 0.253, 0.144, 0.136),
            doubleArrayOf(-0.681, 0.021, -0.114, 0.652, -0.132, -0.821, -0.241),
            doubleArrayOf(1.029, -0.084, -0.931, 0.208, -0.003, 1.005, -0.032),
            doubleArrayOf(0.301, -0.197, 0.612, -0.620, 0.039, -1.584, -0.703),
            doubleArrayOf(-0.218, 0.642, -0.075, -0.169, 0.068, 0.245, -0.228),
            doubleArrayOf(0.041, -0.347, -0.252, 0.229, 0.177, -0.091, -0.481),
            doubleArrayOf(1.017, 0.283, -0.380, 0.071, -0.150, -0.174, -0.423),
            doubleArrayOf(1.092, -0.471, -0.166, 0.022, -0.086, -0.052, -0.038),
        )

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

/** Phrases, key and jump marks of a song, from its notes and its low, mid and high power. */
internal class Shape(private val slow: Floats, beats: BeatGrid?, private val start: Double, private val end: Double) {
    private val frames = slow.size / SongAnalyzer.SLOW_VALUES
    private val fps = SongAnalyzer.RATE.toDouble() / SongAnalyzer.SLOW_HOP
    private val width = 15
    private val row = SongAnalyzer.SLOW_VALUES

    /** 1 when nothing speaks against four beats to a bar, less for a waltz. */
    var inFours = 1f
        private set

    private val firstBeat = beats?.nextBeat(max(0.0, start - 0.05)) ?: 0
    private val count = beats?.let { max(0, floor(it.beatAt(end)).toInt() - firstBeat) } ?: 0
    /** Per beat: 12 notes, then low, mid and high power. (The bass notes are not needed here.) */
    private val perBeat = Array(count) { k -> between(beats!!.timeAt(firstBeat + k), beats.timeAt(firstBeat + k + 1)) }

    /** The middles of the slow windows lie half a window before their ends. */
    private fun frameAt(time: Double) = ((time + SongAnalyzer.COARSE / 2.0 / SongAnalyzer.RATE) * fps - 1).roundToInt()

    private fun between(a: Double, b: Double): FloatArray {
        val out = FloatArray(width)
        val i0 = frameAt(a).coerceIn(0, frames - 1)
        val i1 = max(i0 + 1, frameAt(b)).coerceAtMost(frames)
        for (i in i0 until i1) for (v in 0 until width) out[v] += slow.a[i * row + v]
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

    /** [g] with its phrases counted from the bar where most begins anew. */
    fun phrases(g: BeatGrid): BeatGrid {
        if (count < 8) return g
        // Threes only beat fours when the bars really are three long.
        val change = DoubleArray(count) { if (it == 0) 0.0 else unlike(sum(it - 1, it), sum(it, it + 1)) }
        val m = change.average()
        val d = sqrt(change.sumOf { (it - m) * (it - m) } / count) + 1e-6
        val mark = DoubleArray(count) { ((change[it] - m) / d).coerceIn(-2.0, 3.0) }
        fun best(every: Int, x: DoubleArray): Pair<Int, Double> = (0 until every).map { o ->
            var s = 0.0; var n = 0
            for (k in o until x.size step every) { s += x[k]; n++ }
            o to s / max(1, n)
        }.maxBy { it.second }
        val four = best(4, mark)
        val three = best(3, mark)
        inFours = if (three.second > 0.35 && three.second > four.second * 1.6) 0.4f else 1f
        val first = Math.floorMod(g.bar - firstBeat, 4)

        // A phrase starts where the 4 bars after differ most from the 4 bars before.
        val bars = (count - first) / 4
        var phrase = 0
        if (bars >= 16) {
            val bar = Array(bars) { sum(first + 4 * it, first + 4 * it + 4) }
            val news = DoubleArray(bars) { if (it < 4 || it > bars - 4) 0.0 else novelty(bar, it, 4) }
            val top = max(news.max(), 1.0) // under 1 it is only the player's unevenness
            // With little to go by, phrases are counted from the first bar.
            phrase = best(8, DoubleArray(bars) { (news[it] / top).pow(1.5) + if (it % 8 == 0) 0.15 else 0.0 }).first
        }
        val barBeat = firstBeat + first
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
            for (v in 0 until 12) top = max(top, slow.a[i * row + v])
            if (top > 1e-4f) for (v in 0 until 12) notes[v] += slow.a[i * row + v] / top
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

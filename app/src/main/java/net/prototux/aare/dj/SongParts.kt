package net.prototux.aare.dj

import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A stretch of a song in which about the same goes on. Counted in beats of the song's grid. */
data class Part(
    val kind: Kind,
    /** The beat it starts on, always the first of a bar. */
    val beat: Int,
    val beats: Int,
    /** 1 (calm) to 10 (the song's loudest). */
    val energy: Int,
) {
    val end: Int get() = beat + beats

    enum class Kind {
        INTRO, VERSE,
        /** A chorus, or the part after the drop. */
        PEAK,
        /** The drums or the bass rest. */
        BREAK,
        /** A break that climbs towards a peak. */
        BUILD,
        OUTRO,
    }
}

/**
 * What goes on in each bar of a song: how much low, middle and high sound, how busy, how much tune,
 * how likely somebody sings, and which notes sound. 18 bytes a bar.
 */
class Bars(
    /** The beat bar 0 starts on. */
    val first: Int,
    private val data: ByteArray,
) {
    val count: Int get() = data.size / WIDTH
    fun beat(bar: Int) = first + bar * BeatGrid.BAR_BEATS
    /** The bar [beat] lies in; may be outside the song. */
    fun at(beat: Int) = Math.floorDiv(beat - first, BeatGrid.BAR_BEATS)

    private fun raw(bar: Int, v: Int): Int = if (bar in 0 until count) data[bar * WIDTH + v].toInt() and 255 else 0

    /** Levels in dB; [SILENT] outside the song. */
    fun low(bar: Int) = raw(bar, 0) / 3.0 + SILENT
    fun mid(bar: Int) = raw(bar, 1) / 3.0 + SILENT
    fun high(bar: Int) = raw(bar, 2) / 3.0 + SILENT
    fun level(bar: Int) = 10 * log10(power(low(bar)) + power(mid(bar)) + power(high(bar)))
    /** 0..1: how much is hit. */
    fun busy(bar: Int) = raw(bar, 3) / 255.0
    /** 0..1: how much of the sound is held notes rather than drums. */
    fun tune(bar: Int) = raw(bar, 4) / 255.0
    /** 0..1: how likely there is singing, or another lead that moves like a voice. */
    fun voice(bar: Int) = raw(bar, 5) / 255.0
    /** The strength of each of the 12 notes from C, 0..1. */
    fun note(bar: Int, n: Int) = raw(bar, 6 + n) / 255.0

    /** For a grid counted twice as fast: each bar is two. */
    internal fun doubled() = Bars(2 * first, ByteArray(2 * data.size) { data[it / WIDTH / 2 * WIDTH + it % WIDTH] })

    /** From [old] to [new], counted half as fast: two bars are one, from the first that starts one of the new bars. */
    internal fun halved(old: BeatGrid, new: BeatGrid): Bars {
        fun to(bar: Int) = Math.round(new.beatAt(old.timeAt(beat(bar)))).toInt()
        val skip = if (new.startsBar(to(0))) 0 else 1
        val n = max(0, (count - skip) / 2)
        return Bars(to(skip), ByteArray(n * WIDTH) { i ->
            val v = i % WIDTH
            val a = raw(skip + 2 * (i / WIDTH), v)
            val b = raw(skip + 2 * (i / WIDTH) + 1, v)
            (if (v == VOICE) max(a, b) else (a + b) / 2).toByte()
        })
    }

    internal fun write(o: DataOutputStream) { o.writeInt(first); o.writeInt(data.size); o.write(data) }

    companion object {
        internal const val WIDTH = 18
        private const val VOICE = 5
        const val SILENT = -80.0
        val NONE = Bars(0, ByteArray(0))
        internal fun power(db: Double) = Math.pow(10.0, db / 10)
        internal fun read(i: DataInputStream): Bars {
            val first = i.readInt()
            val n = i.readInt()
            require(n in 0..WIDTH * 20_000 && n % WIDTH == 0)
            return Bars(first, ByteArray(n).also { i.readFully(it) })
        }
    }
}

/** A quiet stretch and the beat at which all of it comes in: where a listener waits for it. */
class Drop(val beat: Int,
    /** Beats of quiet before it. */
    val quiet: Int,
    /** 0..1: how much comes in. */
    val strength: Double,
    /** The song's own opening, not a break later on. */
    val opening: Boolean) {
    companion object {
        /** Beats of quiet it takes, and how much more bass and sound (dB) must come. */
        const val QUIET = 16
        private const val BASS = 5.0
        private const val LEVEL = 3.0

        fun of(bars: Bars, parts: List<Part>): List<Drop> = parts.indices.drop(1).mapNotNull { i ->
            val p = parts[i]
            if (p.kind != Part.Kind.PEAK && p.kind != Part.Kind.VERSE) return@mapNotNull null
            val before = parts.subList(0, i).takeLastWhile { it.kind == Part.Kind.BREAK || it.kind == Part.Kind.BUILD || it.kind == Part.Kind.INTRO }
            val quiet = before.sumOf { it.beats }
            if (quiet < QUIET) return@mapNotNull null
            val k = bars.at(p.beat)
            fun jump(of: (Int) -> Double) = (0..3).sumOf { of(k + it) - of(k - 1 - it) } / 4
            val bass = jump(bars::low)
            val all = jump(bars::level)
            if (bass < BASS || all < LEVEL) return@mapNotNull null
            Drop(p.beat, quiet, ((bass - BASS) / 15 * 0.5 + (all - LEVEL) / 9 * 0.5).coerceIn(0.0, 1.0), before.first().kind == Part.Kind.INTRO)
        }
    }
}

/**
 * Hears whether somebody sings, with no trained model: the overtones of a voice slide and waver all
 * the time, those of drums, keys and most synths start where they stay. So the measure is the share
 * of the sound between 250 and 4000 Hz that lies in overtones that move a little (by an eighth of a
 * semitone to one semitone within 46 ms). A sliding guitar or synth lead counts as well, which is
 * right for mixing: two leads clash as two voices do.
 */
internal class VoiceFinder {
    private val fft = RealFft(SIZE)
    private val win = hann(SIZE)
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private val mag = FloatArray(SIZE / 2)
    private val sum = DoubleArray(SIZE / 2 + 1)

    /** The overtones of the last three moments: pitch in semitones and power, in rising order. */
    private val pitch = Array(3) { FloatArray(PEAKS) }
    private val power = Array(3) { FloatArray(PEAKS) }
    private val count = IntArray(3)
    private val total = FloatArray(3)
    private var turn = 0

    /** One figure (0..1) a moment, [HOP] samples apart. */
    val moving = Floats()

    /** [ring] holds the last [SIZE] samples from [from] on. */
    fun hear(ring: FloatArray, from: Int) {
        fft.run(ring, from, win, re, im)
        val a = LOW - AROUND - 1
        val b = min(SIZE / 2 - 1, HIGH + AROUND + 1)
        var top = 0f
        sum[a] = 0.0
        for (k in a until b) { mag[k] = sqrt(re[k] * re[k] + im[k] * im[k]); sum[k + 1] = sum[k] + mag[k]; top = max(top, mag[k]) }
        val now = turn
        turn = (turn + 1) % 3
        val before = turn // two moments ago
        var n = 0
        var all = 1e-9f
        for (k in LOW until HIGH) {
            val m = mag[k]
            all += m * m
            if (m <= mag[k - 1] || m < mag[k + 1] || m * m < top * top * 1e-3f || n == PEAKS) continue
            if (m < 2.5 * (sum[k + AROUND + 1] - sum[k - AROUND]) / (2 * AROUND + 1)) continue
            val l = ln(mag[k - 1] + 1e-9)
            val c = ln(m + 1e-9)
            val r = ln(mag[k + 1] + 1e-9)
            val d = l - 2 * c + r
            val off = if (d < 0) (0.5 * (l - r) / d).coerceIn(-0.5, 0.5) else 0.0
            pitch[now][n] = (12 / ln(2.0) * ln(k + off)).toFloat()
            power[now][n] = m * m
            n++
        }
        count[now] = n
        total[now] = all
        var moved = 0f
        var j = 0
        for (i in 0 until count[before]) {
            val p = pitch[before][i]
            while (j + 1 < n && abs(pitch[now][j + 1] - p) <= abs(pitch[now][j] - p)) j++
            if (n > 0) { val by = abs(pitch[now][j] - p); if (by > 0.12f && by < 1f) moved += power[before][i] }
        }
        moving.add(if (top < 1e-3f) 0f else moved / total[before].coerceAtLeast(1e-9f))
    }

    companion object {
        const val SIZE = 2048
        const val HOP = 512
        private const val AROUND = 15
        private const val PEAKS = 200
        private const val LOW = 250 * SIZE / SongAnalyzer.RATE
        private const val HIGH = 4000 * SIZE / SongAnalyzer.RATE
        /** The figure of a bar at which singing is as likely as not, and how fast it gets surer around it. Fitted, see docs/design/dj/pro. */
        const val EVEN = 0.14
        const val WIDTH = 0.02
    }
}

/** Puts together the bars and the parts of a song from what [SongAnalyzer] gathered. */
internal class PartFinder(grid: BeatGrid, start: Double, end: Double, bar: (Double, Double) -> DoubleArray) {
    /** From what [SongAnalyzer] gathered. */
    constructor(slow: Floats, flux: Floats, moving: Floats, grid: BeatGrid, start: Double, end: Double) :
        this(grid, start, end, Gathered(slow, flux, moving)::bar)

    private val firstBeat = grid.nextBar(start - 0.05)
    private val n = max(0, floor((grid.beatAt(end) - firstBeat) / 4 + 0.25).toInt())

    /** What one bar holds: low, mid, high (dB), busy, tune, voice, 12 notes. */
    private val raw = Array(n) { bar(grid.timeAt(firstBeat + 4 * it), grid.timeAt(firstBeat + 4 * it + 4)) }

    /** The raw voice figure of each bar, evened out over its neighbours; for fitting. */
    val voice = DoubleArray(n) { k ->
        fun v(i: Int) = raw[i.coerceIn(0, n - 1)][5]
        0.25 * v(k - 1) + 0.5 * v(k) + 0.25 * v(k + 1)
    }

    val bars: Bars by lazy {
        val d = ByteArray(n * Bars.WIDTH)
        for (k in 0 until n) {
            val r = raw[k]
            fun put(v: Int, x: Double) { d[k * Bars.WIDTH + v] = x.roundToInt().coerceIn(0, 255).toByte() }
            for (v in 0..2) put(v, (r[v] - Bars.SILENT) * 3)
            put(3, r[3] * 255); put(4, r[4] * 255)
            put(5, 255 / (1 + Math.exp(-(voice[k] - VoiceFinder.EVEN) / VoiceFinder.WIDTH)))
            for (v in 6 until 18) put(v, r[v] * 255)
        }
        Bars(firstBeat, d)
    }

    /**
     * The song cut into parts so that the bars within each are as alike as they can be, for a price
     * a cut that is lowest every 8 bars (dynamic programming over all the ways to cut).
     */
    private fun cuts(): IntArray {
        // Each figure in units of how much it usually varies.
        val f = Array(n) { k -> DoubleArray(18) { v -> when (v) {
            0 -> max(raw[k][0], loud(0) - 24) / 5
            1, 2 -> max(raw[k][v], loud(v) - 24) / 5
            3 -> raw[k][3] * 10
            4 -> raw[k][4] * 1.5
            5 -> voice[k] * 6
            else -> raw[k][v] * 0.7
        } } }
        val sum = Array(n + 1) { DoubleArray(18) }
        val sq = DoubleArray(n + 1)
        for (k in 0 until n) { var s = 0.0; for (v in 0 until 18) { sum[k + 1][v] = sum[k][v] + f[k][v]; s += f[k][v] * f[k][v] }; sq[k + 1] = sq[k] + s }
        fun unlike(a: Int, b: Int): Double { var s = sq[b] - sq[a]; for (v in 0 until 18) { val d = sum[b][v] - sum[a][v]; s -= d * d / (b - a) }; return s }
        val best = DoubleArray(n + 1) { if (it == 0) 0.0 else 1e18 }
        val from = IntArray(n + 1)
        for (b in 1..n) for (a in max(0, b - 48) until b) {
            val l = b - a
            val price = CUT * (if (l % 8 == 0) 1.0 else if (l % 4 == 0) 1.25 else if (a == 0 || b == n) 1.5 else if (l % 2 == 0) 2.0 else 3.0) + (if (l < 4 && a > 0 && b < n) CUT else 0.0)
            val s = best[a] + unlike(a, b) + price
            if (s < best[b]) { best[b] = s; from[b] = a }
        }
        val out = ArrayList<Int>()
        var b = n
        while (b > 0) { out += b; b = from[b] }
        out += 0
        return out.reversed().toIntArray()
    }

    private val louds = DoubleArray(3) { v -> raw.map { it[v] }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size * 4 / 5] } }
    private fun loud(v: Int) = louds[v]

    fun parts(): List<Part> {
        if (n < 8) return emptyList()
        val cut = cuts()
        class P(val a: Int, val b: Int) {
            fun mean(v: Int) = (a until b).sumOf { raw[it][v] } / (b - a)
            fun all(k: Int) = 10 * log10(Bars.power(raw[k][0]) + Bars.power(raw[k][1]) + Bars.power(raw[k][2]))
            val level = (a until b).sumOf { all(it) } / (b - a)
            val low = mean(0)
            val busy = mean(3)
            var kind = Part.Kind.VERSE
        }
        val p = (0 until cut.size - 1).map { P(cut[it], cut[it + 1]) }
        val levels = p.flatMap { x -> List(x.b - x.a) { x.level } }.sorted()
        val full = levels[levels.size * 4 / 5]
        val busies = p.flatMap { x -> List(x.b - x.a) { x.busy } }.sorted()
        val busyFull = busies[busies.size * 4 / 5]
        fun thin(x: P) = x.level < full - 4.5 || x.low < loud(0) - 7 || x.busy < busyFull * 0.5
        fun strength(x: P) = (x.level - full) / 3 + (x.busy / max(0.01, busyFull) - 1) * 2 + (x.low - loud(0)) / 8
        val rest = p.filter { !thin(it) }
        val a = p.indexOfFirst { !thin(it) }
        val z = p.indexOfLast { !thin(it) }
        val strong = rest.map(::strength).sorted()
        val peak = if (strong.isEmpty()) 0.0 else strong[strong.size / 2]
        for ((i, x) in p.withIndex()) x.kind = when {
            a < 0 -> Part.Kind.VERSE
            i < a -> Part.Kind.INTRO
            i > z -> Part.Kind.OUTRO
            thin(x) -> {
                val next = p[i + 1]
                val h = (x.b - x.a) / 2
                val climbs = h >= 2 && (x.b - h until x.b).sumOf { x.all(it) + 12 * raw[it][3] } / h > (x.a until x.a + h).sumOf { x.all(it) + 12 * raw[it][3] } / h + 1.5
                if (climbs && !thin(next)) Part.Kind.BUILD else Part.Kind.BREAK
            }
            strength(x) >= peak - 0.05 && x.b - x.a >= 4 -> Part.Kind.PEAK
            else -> Part.Kind.VERSE
        }
        return p.map { x ->
            val e = (10 + strength(x) * 1.6).roundToInt().coerceIn(1, 10)
            Part(x.kind, firstBeat + 4 * x.a, 4 * (x.b - x.a), e)
        }
    }

    companion object { private const val CUT = 7.0 }
}

private class Gathered(private val slow: Floats, private val flux: Floats, private val moving: Floats) {
    private val width = SongAnalyzer.SLOW_VALUES

    private fun moment(t: Double, hop: Int, late: Int) = ((t * SongAnalyzer.RATE + late) / hop - 1).roundToInt()

    /** Hands [f] the moments [a]..[b] seconds, when moment i is at (i+1)*[hop] - [late] samples. */
    private inline fun over(a: Double, b: Double, hop: Int, late: Int, size: Int, f: (Int) -> Unit) {
        val i0 = moment(a, hop, late).coerceIn(0, max(0, size - 1))
        for (i in i0 until max(i0 + 1, moment(b, hop, late)).coerceAtMost(size)) f(i)
    }

    /** What sounds between [a] and [b] seconds. */
    fun bar(a: Double, b: Double): DoubleArray {
        val out = DoubleArray(18)
        val s = DoubleArray(width)
        var c = 0
        over(a, b, SongAnalyzer.SLOW_HOP, SongAnalyzer.COARSE / 2, slow.size / width) { i -> for (v in 0 until width) s[v] += slow.a[i * width + v].toDouble(); c++ }
        for (v in 0 until width) s[v] /= max(1, c).toDouble()
        for (v in 0..2) out[v] = max(Bars.SILENT, 10 * log10(s[12 + v] + 1e-8))
        var hit = 0.0
        c = 0
        over(a, b, SongAnalyzer.HOP, 175, flux.size) { i -> hit += flux.a[i]; c++ }
        out[3] = (hit / max(1, c) / 0.25).coerceIn(0.0, 1.0)
        var notes = 0.0
        var top = 1e-9
        for (v in 0 until 12) { notes += s[v] * s[v]; top = max(top, s[v]) }
        out[4] = (notes / (s[13] + s[14] * 0.5 + 1e-7) / 2).coerceIn(0.0, 1.0)
        // The liveliest quarter of the bar: words have gaps between them.
        val m = ArrayList<Float>()
        over(a, b, VoiceFinder.HOP, VoiceFinder.SIZE / 2 + VoiceFinder.HOP, moving.size) { i -> m += moving.a[i] }
        m.sort()
        out[5] = if (m.isEmpty()) 0.0 else m[(m.size * 3 / 4).coerceAtMost(m.size - 1)].toDouble()
        for (v in 0 until 12) out[6 + v] = s[v] / top
        return out
    }
}

/**
 * The bars and parts of a song looked at before there were any, worked out from its drawing: how loud it is and how
 * loud its bass is, 50 times a second. Close to what listening again finds, in a moment instead of seconds. Nobody can
 * tell from it whether there is singing.
 */
internal class DrawnBars(private val wave: ByteArray) {
    fun bar(a: Double, b: Double): DoubleArray {
        val n = wave.size / 2
        val i0 = (a * SongAnalysis.WAVE_RATE).toInt().coerceIn(0, max(0, n - 1))
        val i1 = max(i0 + 1, (b * SongAnalysis.WAVE_RATE).toInt()).coerceAtMost(n)
        var all = 0.0
        var low = 0.0
        var rise = 0.0
        for (i in i0 until i1) {
            val p = at(2 * i)
            val l = at(2 * i + 1)
            all += p * p
            low += l * l
            if (i > 0) rise += max(0.0, p - at(2 * i - 2)) + max(0.0, l - at(2 * i - 1))
        }
        val c = max(1, i1 - i0)
        val out = DoubleArray(18)
        out[0] = db(low / c) + LOW
        out[1] = db(max(all - low, 0.05 * all) / c) + MID
        out[2] = out[1] + HIGH
        out[3] = (rise / c / (sqrt(all / c) + 0.02) * BUSY).coerceIn(0.0, 1.0)
        out[4] = 0.75
        // One bar in five, as in songs on average.
        out[5] = VoiceFinder.EVEN - 1.4 * VoiceFinder.WIDTH
        return out
    }

    private fun at(i: Int) = (wave[i].toInt() and 255) / 255.0
    private fun db(p: Double) = max(Bars.SILENT, 10 * log10(p + 1e-8))

    private companion object {
        // What brings these figures to the size of the heard ones, on average over 200 songs.
        const val LOW = -0.4
        const val MID = -6.6
        const val HIGH = -12.3
        const val BUSY = 1.97
    }
}

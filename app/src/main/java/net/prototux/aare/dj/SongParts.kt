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

    /** What only listening tells (tune, voice, notes) taken over from bars counted otherwise, by the seconds they share. */
    internal fun hearing(mine: BeatGrid, old: Bars, theirs: BeatGrid): Bars {
        if (old.count == 0) return this
        val d = data.copyOf()
        for (k in 0 until count) {
            val a = mine.timeAt(beat(k))
            val b = mine.timeAt(beat(k + 1))
            val i0 = old.at(floor(theirs.beatAt(a + 0.01)).toInt()).coerceIn(0, old.count - 1)
            val i1 = old.at(floor(theirs.beatAt(b - 0.01)).toInt()).coerceIn(i0, old.count - 1)
            for (v in 4 until WIDTH) {
                var s = 0.0
                var all = 1e-9
                for (i in i0..i1) { val w = max(0.001, min(b, theirs.timeAt(old.beat(i + 1))) - max(a, theirs.timeAt(old.beat(i)))); s += w * old.raw(i, v); all += w }
                d[k * WIDTH + v] = (s / all).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return Bars(first, d)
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
    val opening: Boolean,
    /** The bass was heard to come back right there, on a beat. */
    val sure: Boolean = true,
    /** ms after the beat at which its bass was heard to come in: some basses are slower than others. */
    val late: Double = 0.0) {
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

/**
 * Puts each drop where the bass really comes back. Parts are cut at bars, a bar or two early or late when that makes
 * them rounder, and a beat off with the bars; for a drop swap it has to be the very beat.
 */
internal class DropFinder(private val grid: BeatGrid, wave: ByteArray, private val rises: FloatArray? = null) {
    private val rate = SongAnalysis.WAVE_RATE.toDouble()
    private val size = wave.size / 2
    private val bass = FloatArray(size) { (wave[2 * it + 1].toInt() and 255) / 255f }

    fun drops(bars: Bars, parts: List<Part>): List<Drop> = Drop.of(bars, parts).map(::place).distinctBy { it.beat }

    private fun place(d: Drop): Drop {
        val beat = grid.period(d.beat.toDouble())
        val w = (4 * beat * rate).roundToInt()
        val mid = (grid.timeAt(d.beat) * rate).roundToInt()
        val a = mid - (AROUND * beat * rate).toInt()
        val b = mid + (AROUND * beat * rate).toInt()
        val lost = Drop(d.beat, d.quiet, d.strength, d.opening, sure = false)
        if (a - w < 0 || b + w > size) return lost
        // Where four beats of more and four of less bass meet: the square root keeps one kick from deciding.
        val top = (a - w until b + w).map { bass[it] }.sorted().let { it[it.size * 19 / 20] } + 1e-6f
        val sum = DoubleArray(b - a + 2 * w + 1)
        for (i in 0 until sum.size - 1) sum[i + 1] = sum[i] + sqrt(bass[a - w + i] / top)
        fun step(i: Int) = (sum[i - a + 2 * w] - 2 * sum[i - a + w] + sum[i - a]) / w
        val at = (a..b).maxBy { step(it) }
        if (step(at) < STEP) return lost
        // It may come back in two goes, and nobody can tell which of them counts.
        val once = (a..b).none { abs(it - at) > 2 * beat * rate && step(it) > ONCE * step(at) }
        var time = at / rate
        // To the hit itself.
        if (rises != null) {
            val i0 = ((time - 0.3 * beat - SongAnalyzer.ZERO) * SongAnalyzer.FPS).toInt().coerceIn(0, rises.size - 1)
            val i1 = ((time + 0.3 * beat - SongAnalyzer.ZERO) * SongAnalyzer.FPS).toInt().coerceIn(i0, rises.size - 1)
            time = (i0..i1).maxBy { rises[it] } / SongAnalyzer.FPS + SongAnalyzer.ZERO
        }
        // Where the bass gets louder fastest, told by its level alone: a hit without bass just before is not it.
        val near = (0.3 * beat * rate).toInt()
        fun rise(i: Int) = sqrt(bass[i] / top) + sqrt(bass[i + 1] / top) - sqrt(bass[i - 1] / top) - sqrt(bass[i - 2] / top)
        val louder = (max(2, (time * rate).toInt() - near)..min(size - 2, (time * rate).toInt() + near)).maxByOrNull(::rise)?.let { it / rate } ?: return lost
        val on = Math.rint(grid.beatAt(time)).toInt()
        val quiet = d.quiet + on - d.beat
        return Drop(on, quiet, d.strength, d.opening, rises != null && once && quiet >= Drop.QUIET && abs(grid.timeAt(on) - time) < NEAR && abs(louder - time) < AGREE, (time - grid.timeAt(on)) * 1000)
    }

    private companion object {
        /** Beats to either side of the cut to look. */
        const val AROUND = 8.5
        /** How much more bass it takes, 0..1. */
        const val STEP = 0.25
        const val NEAR = 0.020
        /** The two ways to tell agree; the drawing is 20 ms coarse. */
        const val AGREE = 0.030
        const val ONCE = 0.8
    }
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
 * Finds the beats of a song looked at before the finder was any good, from its drawing alone. The beats come out nearly
 * as well as from listening again (nine songs in ten within 20 ms); which one starts the bar can't often be told, so
 * such a song is mixed in ways that don't need it until it has been listened to again.
 */
internal class DrawnBeats(private val wave: ByteArray, start: Double, end: Double) {
    private val size = wave.size / 2
    private val rises: List<FloatArray> = run {
        fun rise(v: Int, f: (Float) -> Float) = FloatArray(size) { if (it == 0) 0f else max(0f, f(at(it, v)) - f(at(it - 1, v))) }
        val all = rise(0) { ln(1 + 20 * it) }
        val low = rise(1) { ln(1 + 40 * it) }
        listOf(FloatArray(size) { all[it] + low[it] }, all, low, rise(0) { it }, rise(1) { it })
    }
    private val seconds = size / FPS
    val net = Lattice(Hits(rises[0], FPS, ZERO), start, end)

    fun bars(g: BeatGrid) = BarFinder(g, 0.03, seconds - 0.03).apply {
        for (x in rises) hits(x, FPS, ZERO)
        val levels = BarFinder.Sums(2, size) { i, v -> 20 * log10(at(i, v) + 1e-3) }
        for ((v, beats) in listOf(0 to 8, 1 to 8, 1 to 2, 0 to 2)) step(levels, v, FPS, 0.0, beats, 0.1, 0.02)
        sections(wave)
    }

    private fun at(i: Int, v: Int) = (wave[2 * i + v].toInt() and 255) / 255f

    companion object {
        private const val FPS = SongAnalysis.WAVE_RATE.toDouble()
        private const val ZERO = 0.005
        /** As [SongAnalyzer.HEARD]. */
        internal val DRAWN = arrayOf(
            doubleArrayOf(0.337, 0.057, 0.049, 0.010, -0.021, 0.082, 0.080),
            doubleArrayOf(0.315, -0.087, 0.119, 0.027, -0.028, 0.128, 0.185),
            doubleArrayOf(0.285, 0.091, 0.010, 0.012, -0.019, 0.072, 0.016),
            doubleArrayOf(0.347, -0.216, 0.185, 0.019, -0.030, 0.195, 0.301),
            doubleArrayOf(0.544, 0.110, 0.020, -0.010, -0.023, 0.101, 0.087),
            doubleArrayOf(0.610, -0.114, 0.819, -0.228, -0.827, -0.759, -0.399),
            doubleArrayOf(2.121, 0.330, -0.655, -0.464, -0.861, -0.560, 0.418),
            doubleArrayOf(0.797, -0.662, 0.476, -0.142, -0.202, 0.511, -0.282),
            doubleArrayOf(2.207, 0.970, -0.276, -0.682, -0.330, -0.359, -0.030),
            doubleArrayOf(1.589, -0.079, -0.376, 0.080, -0.211, -0.758, -0.264),
            doubleArrayOf(1.427, -0.623, -0.250, -0.120, 0.011, 0.169, 0.307),
        )
        /** What the first beat once found is worth. */
        private const val OLD = 1.5

        /** [a], from an older finder, with better beats; its bars and parts cut anew. */
        fun better(a: SongAnalysis): SongAnalysis {
            val old = a.grid ?: return a.copy(barSure = 0f, drops = emptyList(), heard = false)
            val d = DrawnBeats(a.wave, a.start, a.end)
            val net = d.net.grid ?: return a.copy(confidence = 0f, barSure = 0f, drops = emptyList(), heard = false)
            val found = d.bars(net).find(DRAWN, old = old.timeAt(old.bar) to OLD)
            // Phrases stay where they were, as near as the bars allow.
            val near = Math.rint((found.grid.beatAt(old.timeAt(old.phrase)) - found.grid.bar) / 4).toInt() * 4 + found.grid.bar
            val g = BeatGrid(found.grid.anchors, found.grid.step, found.grid.bar, Math.floorMod(near, BeatGrid.PHRASE_BEATS))
            val find = PartFinder(g, a.start, a.end, DrawnBars(a.wave)::bar)
            val bars = find.bars.hearing(g, a.bars, old)
            val parts = find.parts()
            return a.copy(grid = g, confidence = min(a.confidence.toDouble(), SongAnalyzer.sureOf(found.beatSure)).toFloat(), barSure = min(found.barSure, 0.5).toFloat(),
                bars = bars, parts = parts, drops = DropFinder(g, a.wave).drops(bars, parts), heard = false,
                cues = a.cues.map { c -> c.copy(time = g.timeAt(Math.rint(g.beatAt(c.time)).toInt())) })
        }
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

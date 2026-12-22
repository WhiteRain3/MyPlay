package net.prototux.aare.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Plays a [Tape] at another speed. The deck says, block by block, from which place to which the song
 * should go; how that is made to sound is this class's business. Swappable: another way only needs
 * this interface.
 */
internal interface Stretcher {
    /** Starts afresh at a line place. */
    fun start(line: Double)

    /**
     * [n] frames of interleaved stereo into [out], during which the song should go from the line place
     * [from] to [to]. Calls follow on: each [from] is the last [to].
     */
    fun render(tape: Tape, from: Double, to: Double, out: FloatArray, n: Int)

    /** The line place really reached, which may stray a few milliseconds from the one asked for. */
    val at: Double

    /** True when another way can take over from [at] without a click. */
    val free: Boolean
}

/** Plain resampling: always exactly in place, but the pitch goes with the speed. For small changes. */
internal class ResampleStretcher(maxBlock: Int) : Stretcher {
    private val table = SincTable(TAPS, 0.97)
    private val buf = FloatArray(2 * (2 * maxBlock + 2 * TAPS))
    override var at = 0.0
        private set
    override val free get() = true

    override fun start(line: Double) { at = line }

    override fun render(tape: Tape, from: Double, to: Double, out: FloatArray, n: Int) {
        val step = (to - from) / n
        val first = Math.floor(from).toLong()
        if (from == first.toDouble() && step == 1.0) {
            tape.read(first, out, n)
        } else {
            val base = first - TAPS / 2
            tape.read(base, buf, min(buf.size / 2, (to - from).toInt() + TAPS + 3))
            for (i in 0 until n) {
                val p = from + i * step - base
                val w = p.toInt()
                out[2 * i] = table.at(buf, 2 * w, 2, p - w)
                out[2 * i + 1] = table.at(buf, 2 * w + 1, 2, p - w)
            }
        }
        at = to
    }

    private companion object { const val TAPS = 24 }
}

/**
 * Keeps the pitch. The song is copied untouched, and a few times a beat a short piece is skipped or
 * repeated with a 10 ms blend: away from drum hits, where the sound best goes on into itself, and
 * sized so that every beat lands in its place ([TOLERANCE] either way). See docs/design/dj/stretch.
 */
internal class BeatStretcher(private val rate: Int) : Stretcher {
    private val fade = rate / 100
    private val tol = (rate * TOLERANCE).toInt()
    private val piece = rate / 96
    private val cell = rate / 200
    private val rise = FloatArray(fade) { (0.5 - 0.5 * cos(PI * (it + 0.5) / fade)).toFloat() }

    private var p = 0L
    /** The beat being worked towards, and the joins planned before it. */
    private var from = 0L
    private var end = -NONE
    private var joins = 0
    private var join = 0
    private var planAt = -NONE

    /** The join found: where, how far it goes (+ skips, - repeats), how alike the two places sound. */
    private var joinAt = NONE
    private var lag = 0
    private var alike = 0.0
    private var faded = -1

    private val stereo = FloatArray(2 * REGION)
    private val mono = FloatArray(REGION)
    private val hit = FloatArray(REGION / 64)
    private var region = 0L
    private var regionLen = 0
    private val other = FloatArray(2 * fade)

    override val at: Double get() = if (faded >= 0) (p + faded + if (faded > fade / 2) lag else 0).toDouble() else p.toDouble()

    override val free: Boolean get() = faded < 0

    override fun start(line: Double) {
        p = Math.round(line)
        end = -NONE
        planAt = -NONE
        joinAt = NONE
        faded = -1
    }

    override fun render(tape: Tape, from: Double, to: Double, out: FloatArray, n: Int) {
        val speed = (to - from) / n
        var o = 0
        while (o < n) {
            if (faded >= 0) { o = blend(tape, out, o, n); continue }
            if (p >= planAt) plan(tape, from + o * speed, speed)
            if (p == joinAt) { faded = 0; continue }
            val k = min((n - o).toLong(), min(joinAt, planAt) - p).toInt()
            tape.read(p, out, k, o)
            p += k
            o += k
        }
    }

    private fun blend(tape: Tape, out: FloatArray, start: Int, n: Int): Int {
        val k = min(n - start, fade - faded)
        tape.read(p + faded, out, k, start)
        tape.read(p + faded + lag, other, k)
        for (i in 0 until k) {
            val wi = rise[faded + i]
            val wo = 1 - wi
            val g = 1 / sqrt(wi * wi + wo * wo + 2 * wi * wo * alike.toFloat())
            val a = 2 * (start + i)
            out[a] = g * (wo * out[a] + wi * other[2 * i])
            out[a + 1] = g * (wo * out[a + 1] + wi * other[2 * i + 1])
        }
        faded += k
        if (faded == fade) {
            p += fade + lag
            faded = -1
            joinAt = NONE
            join++
            planAt = if (join < joins) max(p, slot(join)) else max(p, end)
        }
        return start + k
    }

    /** Where the part of the beat for the [k]th join starts: joins keep clear of the beat itself. */
    private fun slot(k: Int): Long = from + ((end - from) * (0.12 + 0.82 * k / joins)).toLong()

    private fun plan(tape: Tape, ideal: Double, speed: Double) {
        joinAt = NONE
        if (p >= end || joins == 0) {
            // The next beat; one that is nearly here is passed over.
            from = p
            var e = tape.nextBeat(p.toDouble())
            if (e - p < rate / 20) e = tape.nextBeat(e + 1)
            end = max(p + 1, Math.round(e))
            join = 0
            joins = 1
            val off = (end - ideal) / speed - (end - p)
            joins = ceil((abs(off) - tol) / piece).toInt().coerceIn(1, max(1, ((end - p) * 0.82 / (4 * fade)).toInt()))
            planAt = slot(0)
            if (abs(off) <= tol * 0.6) { joins = 0; planAt = end }
            return
        }
        // Frames still to be put in (+) or taken out (-) before the beat, shared by the joins left.
        val off = (end - ideal) / speed - (end - p)
        if (abs(off) <= tol * 0.6 || join >= joins) { planAt = end; return }
        find(tape, off / (joins - join), max(p + 1, slot(join + 1) - fade - rate / 48))
        if (joinAt == NONE) { join++; planAt = if (join < joins) max(p + 1, slot(join)) else end }
        else planAt = NONE
    }

    private fun find(tape: Tape, want: Double, until: Long) {
        val mid = -Math.round(want).toInt()
        val reach = abs(mid) + tol + 2 * fade + 2 * cell
        val places = (min(until - p, (REGION - 2 * reach - 2).toLong()) / fade).toInt().coerceAtLeast(1)
        region = p - reach
        regionLen = min(REGION, places * fade + 2 * reach)
        tape.read(region, stereo, regionLen)
        for (i in 0 until regionLen) mono[i] = (stereo[2 * i] + stereo[2 * i + 1]) * 0.5f
        markHits()
        var best = -9.0
        for (c in 0 until places) {
            val a = reach + c * fade
            val l = nearest(a, mid)
            val score = found - 0.8 * min(1f, max(hits(a), hits(a + l)) / 3)
            if (score > best) { best = score; joinAt = p + c * fade; lag = l; alike = max(0.0, found) }
        }
        if (lag == 0) joinAt = NONE
    }

    private var found = 0.0

    /** How far from [mid] the sound best carries on from [a]: every fourth place first, then each. */
    private fun nearest(a: Int, mid: Int): Int {
        var l = mid - tol
        var top = mid
        found = -9.0
        while (l <= mid + tol) {
            // Where all sound the same, the join nearest to the size wanted.
            val c = alike(a, a + l, 4) - 0.02 * abs(l - mid) / tol
            if (c > found) { found = c; top = l }
            l += 4
        }
        val near = top
        found = -9.0
        for (d in max(mid - tol, near - 4)..min(mid + tol, near + 4)) {
            val c = alike(a, a + d, 1)
            if (c > found) { found = c; top = d }
        }
        return top
    }

    private fun alike(a: Int, b: Int, step: Int): Double {
        var x = 0f
        var ea = 1e-9f
        var eb = 1e-9f
        var i = 0
        while (i < 2 * fade) {
            val u = mono[a + i]
            val v = mono[b + i]
            x += u * v; ea += u * u; eb += v * v
            i += step
        }
        return x / sqrt(ea.toDouble() * eb)
    }

    /** How suddenly the sharp part of the sound grows, every 5 ms. */
    private fun markHits() {
        val cells = regionLen / cell
        var before = mono[0]
        var one = 99f
        var two = 99f
        for (c in 0 until cells) {
            var s = 0f
            for (i in c * cell until (c + 1) * cell) { val d = mono[i] - before; before = mono[i]; s += d * d }
            val v = ln(1e-5f + s)
            hit[c] = max(0f, v - min(one, two))
            two = one
            one = v
        }
    }

    private fun hits(a: Int): Float {
        var h = 0f
        for (c in max(0, a / cell - 1)..min(regionLen / cell - 1, (a + fade) / cell + 1)) h = max(h, hit[c])
        return h
    }

    private companion object {
        /** Later than any song, but far enough from the largest number to be added to. */
        const val NONE = Long.MAX_VALUE / 4
        const val REGION = 1 shl 16
        /** Seconds a beat may be out of place. */
        const val TOLERANCE = 0.003
    }
}

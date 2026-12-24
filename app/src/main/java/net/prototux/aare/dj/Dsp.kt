package net.prototux.aare.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/*
 * The DJ's sound tools. Everything here is plain Kotlin with no Android in it, so it runs in the
 * tests, and nothing allocates once built, so it can run on the audio thread.
 * All written from the published formulas; no code is taken from any library.
 */

internal fun dbToGain(db: Double) = 10.0.pow(db / 20)
internal fun gainToDb(g: Double) = 20 * log10(max(1e-9, g))

/** Fast Fourier transform of a fixed power-of-two size, in place. */
internal class Fft(val size: Int) {
    private val cosT = FloatArray(size / 2) { cos(2 * PI * it / size).toFloat() }
    private val sinT = FloatArray(size / 2) { sin(2 * PI * it / size).toFloat() }
    private val rev = IntArray(size)

    init {
        require(size >= 2 && size and (size - 1) == 0)
        val bits = Integer.numberOfTrailingZeros(size)
        for (i in 0 until size) rev[i] = Integer.reverse(i) ushr (32 - bits)
    }

    fun run(re: FloatArray, im: FloatArray) {
        for (i in 0 until size) {
            val j = rev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var half = 1
        while (half < size) {
            val step = size / (2 * half)
            var start = 0
            while (start < size) {
                var k = 0
                for (a in start until start + half) {
                    val b = a + half
                    val c = cosT[k]
                    val s = sinT[k]
                    val xr = re[b] * c + im[b] * s
                    val xi = im[b] * c - re[b] * s
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                    k += step
                }
                start += 2 * half
            }
            half *= 2
        }
    }
}

/** The same for sound, which has no imaginary part: half the work. Gives the lower half of the spectrum, 0 to [size] / 2. */
internal class RealFft(val size: Int) {
    private val half = size / 2
    private val fft = Fft(half)
    private val a = FloatArray(half)
    private val b = FloatArray(half)
    private val c = FloatArray(half + 1) { cos(2 * PI * it / size).toFloat() }
    private val s = FloatArray(half + 1) { sin(2 * PI * it / size).toFloat() }

    /** [x] from [from] on times [win]. */
    fun run(x: FloatArray, from: Int, win: FloatArray, re: FloatArray, im: FloatArray) {
        for (i in 0 until half) { a[i] = x[from + 2 * i] * win[2 * i]; b[i] = x[from + 2 * i + 1] * win[2 * i + 1] }
        fft.run(a, b)
        for (k in 0..half) {
            val i = if (k == half) 0 else k
            val j = if (k == 0) 0 else half - k
            // The even and the odd samples' spectra, taken apart and put together again.
            val er = (a[i] + a[j]) / 2
            val ei = (b[i] - b[j]) / 2
            val or = (b[i] + b[j]) / 2
            val oi = (a[j] - a[i]) / 2
            re[k] = er + or * c[k] + oi * s[k]
            im[k] = ei + oi * c[k] - or * s[k]
        }
    }
}

/** One second-order filter section for interleaved stereo. */
internal class Biquad(
    private val b0: Double, private val b1: Double, private val b2: Double,
    private val a1: Double, private val a2: Double,
) {
    private val z1 = DoubleArray(2)
    private val z2 = DoubleArray(2)

    fun reset() { z1.fill(0.0); z2.fill(0.0) }

    fun run(x: Double, ch: Int): Double {
        val y = b0 * x + z1[ch]
        z1[ch] = b1 * x - a1 * y + z2[ch]
        z2[ch] = b2 * x - a2 * y
        return y
    }

    companion object {
        private const val BUTTER = 0.7071067811865476

        fun lowPass(rate: Double, hz: Double): Biquad {
            val k = tan(PI * hz / rate)
            val n = 1 / (1 + k / BUTTER + k * k)
            return Biquad(k * k * n, 2 * k * k * n, k * k * n, 2 * (k * k - 1) * n, (1 - k / BUTTER + k * k) * n)
        }

        fun highPass(rate: Double, hz: Double, q: Double = BUTTER): Biquad {
            val k = tan(PI * hz / rate)
            val n = 1 / (1 + k / q + k * k)
            return Biquad(n, -2 * n, n, 2 * (k * k - 1) * n, (1 - k / q + k * k) * n)
        }

        /** What a fourth-order Linkwitz-Riley pair adds up to: level unchanged, only phase moved. */
        fun allPass(rate: Double, hz: Double): Biquad {
            val k = tan(PI * hz / rate)
            val n = 1 / (1 + k / BUTTER + k * k)
            val a1 = 2 * (k * k - 1) * n
            val a2 = (1 - k / BUTTER + k * k) * n
            return Biquad(a2, a1, 1.0, a1, a2)
        }

        /** The first stage of the loudness weighting in ITU-R BS.1770 (a high shelf). */
        fun loudnessShelf(rate: Double): Biquad {
            val k = tan(PI * 1681.974450955533 / rate)
            val q = 0.7071752369554196
            val vh = 10.0.pow(3.999843853973347 / 20)
            val vb = vh.pow(0.4996667741545416)
            val a0 = 1 + k / q + k * k
            return Biquad(
                (vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0,
                2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0,
            )
        }

        /** The second stage of the loudness weighting in ITU-R BS.1770 (a low cut). */
        fun loudnessCut(rate: Double): Biquad = highPass(rate, 38.13547087602444, 0.5003270373238773)
    }
}

/**
 * Low, mid and high, split at [LOW_HZ] and [HIGH_HZ] with steep (24 dB an octave) crossovers whose
 * parts add up to a level response. Each part has a gain; all three at 1 passes the sound through
 * untouched. Gains move in a straight line across a block, so nothing clicks.
 */
internal class ThreeBands(rate: Int) {
    private val r = rate.toDouble()
    private val lowA = Biquad.lowPass(r, LOW_HZ)
    private val lowB = Biquad.lowPass(r, LOW_HZ)
    private val restA = Biquad.highPass(r, LOW_HZ)
    private val restB = Biquad.highPass(r, LOW_HZ)
    private val midA = Biquad.lowPass(r, HIGH_HZ)
    private val midB = Biquad.lowPass(r, HIGH_HZ)
    private val highA = Biquad.highPass(r, HIGH_HZ)
    private val highB = Biquad.highPass(r, HIGH_HZ)
    private val lowPhase = Biquad.allPass(r, HIGH_HZ)
    private val all = arrayOf(lowA, lowB, restA, restB, midA, midB, highA, highB, lowPhase)

    private val now = floatArrayOf(1f, 1f, 1f)
    /** 0: the untouched sound, 1: the split one. Moves over [SWITCH_SECONDS]. */
    private var split = 0f
    private val splitStep = 1f / (rate * SWITCH_SECONDS)

    fun reset(low: Float = 1f, mid: Float = 1f, high: Float = 1f) {
        all.forEach { it.reset() }
        now[0] = low; now[1] = mid; now[2] = high
        split = if (low == 1f && mid == 1f && high == 1f) 0f else 1f
    }

    /** [n] frames of interleaved stereo in [x], in place, the gains arriving at the end of them. */
    fun run(x: FloatArray, n: Int, low: Float, mid: Float, high: Float) {
        if (n <= 0) return
        val equal = low == mid && mid == high && now[0] == now[1] && now[1] == now[2]
        val dl = (low - now[0]) / n
        val dm = (mid - now[1]) / n
        val dh = (high - now[2]) / n
        var gl = now[0]
        var gm = now[1]
        var gh = now[2]
        for (i in 0 until n) {
            gl += dl; gm += dm; gh += dh
            split = if (equal) max(0f, split - splitStep) else min(1f, split + splitStep)
            for (ch in 0..1) {
                val v = x[2 * i + ch]
                val lo = lowPhase.run(lowB.run(lowA.run(v.toDouble(), ch), ch), ch)
                val rest = restB.run(restA.run(v.toDouble(), ch), ch)
                val mi = midB.run(midA.run(rest, ch), ch)
                val hi = highB.run(highA.run(rest, ch), ch)
                val s = split
                val wet = if (s > 0f) (lo * gl + mi * gm + hi * gh).toFloat() else 0f
                x[2 * i + ch] = wet * s + v * gm * (1 - s)
            }
        }
        now[0] = low; now[1] = mid; now[2] = high
    }

    companion object {
        const val LOW_HZ = 200.0
        const val HIGH_HZ = 2500.0
        private const val SWITCH_SECONDS = 0.02f
    }
}

/**
 * The one-knob filter: 0 is open, towards -1 the highs go, towards 1 the lows go. A state-variable
 * filter, whose cutoff can move at every sample without noise.
 */
internal class SweepFilter(private val rate: Int) {
    private val s1 = DoubleArray(2)
    private val s2 = DoubleArray(2)
    private var at = 0f

    fun reset(position: Float = 0f) { s1.fill(0.0); s2.fill(0.0); at = position }

    fun run(x: FloatArray, n: Int, position: Float) {
        val to = position.coerceIn(-1f, 1f)
        if (n <= 0) return
        if (at == 0f && to == 0f) { s1.fill(0.0); s2.fill(0.0); return }
        val step = (to - at) / n
        var pos = at
        var g = 0.0
        for (i in 0 until n) {
            pos += step
            if (i % 16 == 0) g = tan(PI * min(cutoff(pos), rate * 0.45) / rate)
            val d = 1 / (1 + DAMP * g + g * g)
            // The last tenth of the way to the middle blends into the untouched sound.
            val wet = min(1f, abs(pos) / 0.1f)
            for (ch in 0..1) {
                val v = x[2 * i + ch].toDouble()
                val high = (v - (DAMP + g) * s1[ch] - s2[ch]) * d
                val band = g * high + s1[ch]
                s1[ch] = g * high + band
                val low = g * band + s2[ch]
                s2[ch] = g * band + low
                x[2 * i + ch] = ((if (pos < 0) low else high) * wet + v * (1 - wet)).toFloat()
            }
        }
        at = to
    }

    companion object {
        private const val DAMP = 1.2

        /** Highs away: 18 kHz down to 200 Hz. Lows away: 20 Hz up to 5 kHz. */
        fun cutoff(position: Float): Double =
            if (position < 0) 18_000 * (200.0 / 18_000).pow(-position.toDouble()) else 20 * 250.0.pow(position.toDouble())
    }
}

/**
 * Keeps the sum of two songs from clipping: it looks [LOOK_SECONDS] ahead, so the level is already
 * down when the peak comes, and lets go slowly. Below [ceiling] the sound is untouched (only late).
 */
internal class Limiter(rate: Int, private val ceiling: Float = 0.98f) {
    private val look = max(2, (rate * LOOK_SECONDS).toInt())
    /** Frames the sound comes out late. */
    val delay = look - 1
    private val held = FloatArray(2 * look)
    private val need = FloatArray(look) { 1f }
    private val past = FloatArray(look) { 1f }
    private var i = 0
    private var gain = 1f
    private var sum = look.toDouble()
    private var lowest = 1f
    private var lowestLeft = 0
    private val release = 1f / (rate * RELEASE_SECONDS)

    fun reset() { held.fill(0f); need.fill(1f); past.fill(1f); gain = 1f; sum = look.toDouble(); i = 0; lowest = 1f; lowestLeft = 0 }

    fun run(x: FloatArray, n: Int) {
        for (k in 0 until n) {
            val l = x[2 * k]
            val r = x[2 * k + 1]
            val peak = max(abs(l), abs(r))
            val want = if (peak > ceiling) ceiling / peak else 1f
            need[i] = want
            // The lowest gain wanted by any sample still inside.
            if (want <= lowest) { lowest = want; lowestLeft = look }
            else if (--lowestLeft <= 0) {
                lowest = 1f
                for (j in 0 until look) {
                    val age = (i - j + look) % look
                    if (need[j] <= lowest) { if (need[j] < lowest || look - age > lowestLeft) lowestLeft = look - age; lowest = need[j] }
                }
            }
            gain = min(lowest, gain + (1 - gain) * release)
            if (gain > 0.99999f && lowest == 1f) gain = 1f
            sum += gain - past[i]
            past[i] = gain
            val next = if (i + 1 == look) 0 else i + 1
            if (next == 0) { sum = 0.0; for (g in past) sum += g }
            // The average of the last gains, none higher than the oldest sample needs.
            val g = min(1.0, sum / look).toFloat()
            held[2 * i] = l; held[2 * i + 1] = r
            i = next
            x[2 * k] = held[2 * i] * g
            x[2 * k + 1] = held[2 * i + 1] * g
        }
    }

    companion object {
        private const val LOOK_SECONDS = 0.004f
        private const val RELEASE_SECONDS = 0.12f
    }
}

/** Values of a sound between its samples: a windowed sinc, tabled. */
internal class SincTable(val taps: Int, cutoff: Double, private val phases: Int = 512) {
    private val t = FloatArray((phases + 1) * taps)

    init {
        for (p in 0..phases) {
            val frac = p.toDouble() / phases
            var sum = 0.0
            for (k in 0 until taps) {
                val d = k - (taps / 2 - 1) - frac
                val x = d / (taps / 2)
                val w = if (abs(x) >= 1) 0.0 else 0.42 + 0.5 * cos(PI * x) + 0.08 * cos(2 * PI * x)
                val s = if (abs(d) < 1e-9) cutoff else sin(PI * cutoff * d) / (PI * d)
                t[p * taps + k] = (s * w).toFloat()
                sum += s * w
            }
            for (k in 0 until taps) t[p * taps + k] = (t[p * taps + k] / sum).toFloat()
        }
    }

    /** The value [frac] (0..1) after the sample at [at], from x[at + k*stride]; needs taps/2 either side. */
    fun at(x: FloatArray, at: Int, stride: Int, frac: Double): Float {
        val f = frac * phases
        val p = floor(f).toInt().coerceIn(0, phases - 1)
        val m = (f - p).toFloat()
        val row = p * taps
        var i = at - (taps / 2 - 1) * stride
        var a = 0f
        var b = 0f
        if (m == 0f) {
            for (k in 0 until taps) { a += t[row + k] * x[i]; i += stride }
            return a
        }
        for (k in 0 until taps) {
            a += t[row + k] * x[i]
            b += t[row + taps + k] * x[i]
            i += stride
        }
        return a + (b - a) * m
    }
}

/** Changes a stream's sample rate. Interleaved in and out; the output starts at the input's start. */
internal class Resampler(private val inRate: Int, private val outRate: Int, private val channels: Int) {
    private val shrink = min(1.0, outRate.toDouble() / inRate)
    private val taps = (32 / shrink).toInt() / 2 * 2 + 2
    private val table = SincTable(taps, shrink * 0.93)
    private val pad = taps / 2
    private var buf = FloatArray((8192 + 2 * pad) * channels)
    private var have = pad
    /** Output frames made so far; the next one's place is worked out from it, so it never drifts. */
    private var made = 0L
    private var base = -pad.toLong()

    /** Feeds [n] frames; [sink] gets each output frame's samples through [frame]. */
    fun run(x: FloatArray, off: Int, n: Int, sink: (FloatArray) -> Unit) {
        if (inRate == outRate) {
            for (i in 0 until n) { System.arraycopy(x, (off + i) * channels, frame, 0, channels); sink(frame) }
            return
        }
        var done = 0
        while (done < n) {
            val take = min(n - done, buf.size / channels - have)
            System.arraycopy(x, (off + done) * channels, buf, have * channels, take * channels)
            have += take
            done += take
            drain(sink)
        }
    }

    /** The last frames, once the input has ended. */
    fun finish(sink: (FloatArray) -> Unit) {
        if (inRate != outRate) run(FloatArray(pad * channels), 0, pad, sink)
    }

    private val frame = FloatArray(channels)

    private fun drain(sink: (FloatArray) -> Unit) {
        while (true) {
            val whole = made * inRate / outRate
            val i = (whole - base).toInt()
            if (i + pad >= have) break
            val frac = (made * inRate % outRate).toDouble() / outRate
            for (ch in 0 until channels) frame[ch] = table.at(buf, i * channels + ch, channels, frac)
            sink(frame)
            made++
        }
        val drop = ((made * inRate / outRate - base).toInt() - pad).coerceIn(0, have)
        if (drop > 0) {
            System.arraycopy(buf, drop * channels, buf, 0, (have - drop) * channels)
            have -= drop
            base += drop
        }
    }
}

internal fun hann(n: Int) = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / n)).toFloat() }

internal fun rms(x: FloatArray, from: Int = 0, to: Int = x.size): Double {
    var s = 0.0
    for (i in from until to) s += x[i] * x[i]
    return sqrt(s / max(1, to - from))
}

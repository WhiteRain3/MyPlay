package net.prototux.aare.dj

import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/** Songs made up for the tests, whose beats are known exactly. Interleaved stereo. */
internal object MadeUpSongs {
    class Made(val sound: FloatArray, val rate: Int, val beats: DoubleArray) {
        val seconds get() = sound.size / 2.0 / rate
    }

    private fun add(y: FloatArray, rate: Int, at: Double, seconds: Double, gain: Double, f: (Double) -> Double) {
        val start = Math.ceil(at * rate).toInt()
        for (i in max0(start) until minOf(y.size / 2, start + (seconds * rate).toInt())) {
            val v = (gain * f(i.toDouble() / rate - at)).toFloat()
            y[2 * i] += v
            y[2 * i + 1] += v
        }
    }

    private fun max0(i: Int) = if (i < 0) 0 else i
    private fun note(n: Int) = 440 * 2.0.pow((n - 69) / 12.0)

    private val chords = arrayOf(intArrayOf(57, 60, 64), intArrayOf(53, 57, 60), intArrayOf(48, 55, 64), intArrayOf(55, 59, 62))

    /**
     * A drum track with bass and chords (A minor, a chord a bar), its beats at [beats].
     * The first beat of a bar is beat [bar]. [parts] says how much plays in each 8 bars after that:
     * 0 only chords, 1 drums too, 2 all of it.
     */
    fun band(beats: DoubleArray, rate: Int, bar: Int = 0, parts: IntArray = intArrayOf(2), tail: Double = 0.5, seed: Long = 1): Made {
        val y = FloatArray(2 * ((beats.last() + tail) * rate).toInt())
        val r = Random(seed)
        val noise = FloatArray(rate / 2) { r.nextGaussian().toFloat() }
        fun hiss(t: Double) = noise[(t * rate).toInt().coerceAtMost(noise.size - 1)].toDouble()
        for (k in 0 until beats.size - 1) {
            val t = beats[k]
            val q = beats[k + 1] - t
            val inBar = Math.floorMod(k - bar, 4)
            val part = parts[(Math.floorDiv(k - bar, 32)).coerceIn(0, parts.size - 1)]
            val chord = chords[Math.floorMod(Math.floorDiv(k - bar, 4), 4)]
            if (part >= 1) {
                add(y, rate, t, 0.3, if (inBar == 0) 0.5 else 0.42) { sin(2 * PI * (48 * it + 7 * (1 - exp(-it * 30)))) * exp(-it * 9) + 0.2 * exp(-it * 600) }
                add(y, rate, t + q / 2, 0.08, 0.05) { hiss(it) * exp(-it * 50) }
                if (inBar % 2 == 1) add(y, rate, t, 0.25, 0.12) { hiss(it) * exp(-it * 18) + sin(2 * PI * 190 * it) * exp(-it * 22) }
            }
            if (part >= 2) for (h in doubleArrayOf(0.5, 0.75)) add(y, rate, t + h * q, q * 0.24, 0.14) { sin(2 * PI * note(chord[0] - 24) * it) * exp(-it * 5) }
            if (inBar == 0) for (n in chord) add(y, rate, t, 4 * q, 0.035) { x ->
                (1..4).sumOf { h -> sin(2 * PI * note(n) * h * x) / h } * minOf(1.0, x * 30, (4 * q - x) * 30).coerceAtLeast(0.0)
            }
        }
        return Made(y, rate, beats)
    }

    fun steady(bpm: Double, count: Int, first: Double = 0.3) = DoubleArray(count) { first + it * 60 / bpm }

    /** Clicks on the beat over silence, in one ear only, to see where each one lands. */
    fun clicks(bpm: Double, count: Int, rate: Int, first: Double, left: Boolean): Made {
        val b = steady(bpm, count, first)
        val y = FloatArray(2 * ((b.last() + 1) * rate).toInt())
        for (t in b) {
            val at = Math.round(t * rate).toInt()
            for (i in 0 until rate / 500) y[2 * (at + i) + if (left) 0 else 1] = (0.5 * exp(-i / (rate / 2000.0))).toFloat()
        }
        return Made(y, rate, b)
    }

    /** Syllables of uneven length and pitch with pauses, as someone talking. */
    fun speech(seconds: Double, rate: Int, seed: Long = 5): Made {
        val y = FloatArray(2 * (seconds * rate).toInt())
        val r = Random(seed)
        var t = 0.2
        while (t < seconds - 1) {
            val d = 0.07 + 0.22 * r.nextDouble()
            val f = 100 + 60 * r.nextDouble()
            val c = 400 + 1500 * r.nextDouble()
            add(y, rate, t, d, 0.12 + 0.15 * r.nextDouble()) { x -> (1..25).sumOf { h -> sin(2 * PI * f * h * x) / (1 + ((f * h - c) / 300).pow(2)) } * sin(PI * x / d) }
            t += d + 0.02 + (if (r.nextInt(7) == 0) 0.6 else 0.12) * r.nextDouble()
        }
        return Made(y, rate, doubleArrayOf(0.0, 1.0))
    }

    /** A pianist playing freely: each gap between notes different by up to [loose]. */
    fun free(seconds: Double, rate: Int, loose: Double = 0.5, seed: Long = 9): Made {
        val y = FloatArray(2 * (seconds * rate).toInt())
        val r = Random(seed)
        var t = 0.2
        while (t < seconds - 2) {
            val n = 48 + r.nextInt(36)
            add(y, rate, t, 1.6, 0.2) { x -> (1..5).sumOf { h -> sin(2 * PI * note(n) * h * x) / h } * exp(-x * 2.5) * minOf(1.0, x * 200) }
            t += 0.55 * (1 + loose * (2 * r.nextDouble() - 1))
        }
        return Made(y, rate, doubleArrayOf(0.0, 1.0))
    }

    fun analyse(m: Made): SongAnalysis {
        val an = SongAnalyzer(m.rate, 2)
        var i = 0
        val n = m.sound.size / 2
        while (i < n) { val k = minOf(5000, n - i); an.feed(m.sound, k, i); i += k }
        return an.finish()
    }
}

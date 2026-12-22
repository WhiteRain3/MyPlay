package net.prototux.aare.lyrics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * LS-1 part 2, pure: the measuring chirp and finding it in what the phone's mic heard.
 *
 * A short rising sweep ([LOW_HZ]..[HIGH_HZ], [LENGTH_MS], faded in and out) is played through the same path as
 * the music; the mic's recording is searched for it by cross-correlation. The match must stand out: its peak at
 * least [MIN_PROMINENCE] times the recording's typical correlation, so music or road noise alone never counts.
 * Several measurements must agree ([agree]) before anything is kept.
 */
object SyncChirp {
    const val RATE = 16_000
    const val LOW_HZ = 2_000.0
    const val HIGH_HZ = 6_000.0
    const val LENGTH_MS = 300
    /** The peak against the recording's typical correlation (its median of magnitudes). */
    const val MIN_PROMINENCE = 8.0
    /** Measurements this close (ms) are the same. */
    const val AGREE_MS = 30L

    /** The sweep at [rate], -1..1. */
    fun samples(rate: Int = RATE): FloatArray {
        val n = rate * LENGTH_MS / 1000
        val t = LENGTH_MS / 1000.0
        val k = (HIGH_HZ - LOW_HZ) / t
        return FloatArray(n) { i ->
            val s = i.toDouble() / rate
            val fade = 0.5 - 0.5 * cos(2 * PI * i / (n - 1)) // Hann: no clicks
            (sin(2 * PI * (LOW_HZ * s + k * s * s / 2)) * fade).toFloat()
        }
    }

    /**
     * Where the chirp starts in [recording] (in samples), or null when it can't be told from the rest.
     * Both at the same rate.
     */
    fun find(recording: FloatArray, chirp: FloatArray = samples()): Int? {
        val m = chirp.size
        val n = recording.size - m + 1
        if (n <= 0) return null
        val corr = DoubleArray(n)
        // Normalized by the recording's energy under the chirp, so a loud stretch of music doesn't win by loudness.
        var energy = 0.0
        for (j in 0 until m) energy += recording[j].toDouble() * recording[j]
        for (i in 0 until n) {
            if (i > 0) {
                val out = recording[i - 1].toDouble(); val inn = recording[i + m - 1].toDouble()
                energy += inn * inn - out * out
            }
            var acc = 0.0
            for (j in 0 until m) acc += recording[i + j] * chirp[j]
            corr[i] = if (energy > 1e-12) abs(acc) / sqrt(energy) else 0.0
        }
        var best = 0
        for (i in 1 until n) if (corr[i] > corr[best]) best = i
        val typical = corr.copyOf().also { it.sort() }[n / 2]
        if (corr[best] <= 0.0 || corr[best] < MIN_PROMINENCE * typical) return null
        return best
    }

    /**
     * The measurements that agree: the largest group within [AGREE_MS] of each other, if it has at least
     * two; then its median. Null: they don't agree (an echo, a door, music too loud).
     */
    fun agree(ms: List<Long>): Long? {
        val s = ms.sorted()
        var bestFrom = 0; var bestTo = -1
        var from = 0
        for (to in s.indices) {
            while (s[to] - s[from] > AGREE_MS) from++
            if (to - from > bestTo - bestFrom) { bestFrom = from; bestTo = to }
        }
        if (bestTo - bestFrom + 1 < 2) return null
        val g = s.subList(bestFrom, bestTo + 1)
        return g[g.size / 2]
    }
}

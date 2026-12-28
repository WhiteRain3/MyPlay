package net.prototux.aare.dj

import kotlin.math.min

/**
 * An echo in time with the music, for leaving a song: what is sent in comes back every [delay], each
 * time a little quieter and thinner, and rings on after the song itself has gone.
 */
internal class Echo(rate: Int) {
    private val line = FloatArray(2 * rate * 2)
    private val size = line.size / 2
    private val cut = Biquad.highPass(rate.toDouble(), 180.0)
    private val dull = Biquad.lowPass(rate.toDouble(), 4500.0)
    private var at = 0
    private var delay = rate / 2
    private var send = 0f
    /** Frames until the tail is too quiet to hear. */
    private var left = 0
    val ringing: Boolean get() = left > 0

    /** Empties it and sets how many frames lie between the repeats. */
    fun reset(delay: Int) {
        line.fill(0f); cut.reset(); dull.reset()
        this.delay = delay.coerceIn(1, size - 1)
        send = 0f
        left = 0
        hush = false
    }

    /** Ends the tail within a block. */
    fun hush() { hush = left > 0 || send > 0f }
    private var hush = false

    /** Takes in [n] frames of [x] (null: silence), [to] of it by their end, and adds the repeats to [out]. */
    fun run(x: FloatArray?, out: FloatArray, n: Int, to: Float) {
        if (left <= 0 && to == 0f && send == 0f) return
        if (to > 0f || send > 0f) left = delay * 16
        val step = (to - send) / n
        for (i in 0 until n) {
            send += step
            val from = 2 * (if (at >= delay) at - delay else at - delay + size)
            for (ch in 0..1) {
                val back = line[from + ch]
                val into = (if (x == null) 0f else x[2 * i + ch] * send) + back * KEEP
                line[2 * at + ch] = dull.run(cut.run(into.toDouble(), ch), ch).toFloat()
                out[2 * i + ch] += back * WET * if (hush) 1 - (i + 1f) / n else 1f
            }
            if (++at == size) at = 0
        }
        send = to
        left -= n
        if (hush) reset(delay)
    }

    companion object {
        /** How much of each repeat goes into the next. */
        private const val KEEP = 0.7f
        private const val WET = 0.9f
    }
}

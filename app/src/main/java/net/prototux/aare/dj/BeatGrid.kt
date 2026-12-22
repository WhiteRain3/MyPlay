package net.prototux.aare.dj

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln

/**
 * Where a song's beats are, in seconds of the song. Beat numbers may be fractions (12.5 is halfway
 * between beats 12 and 13), and run on past both ends at the nearest tempo.
 *
 * [anchors] are the times of beats 0, [step], 2*[step]... : two of them for a song at one speed, one
 * a beat for a band that speeds up and slows down.
 * [bar] is the number (0..3) of the first beat that starts a bar, [phrase] (0..31) of the first
 * that starts a phrase of [PHRASE_BEATS].
 */
class BeatGrid(val anchors: DoubleArray, val step: Int, val bar: Int, val phrase: Int) {
    init {
        require(anchors.size >= 2 && step >= 1)
        for (i in 1 until anchors.size) require(anchors[i] > anchors[i - 1]) { "beats out of order" }
    }

    val steady: Boolean get() = anchors.size == 2

    /** The usual tempo. */
    val bpm: Double = 60.0 * (anchors.size - 1) * step / (anchors.last() - anchors.first())

    fun timeAt(beat: Double): Double {
        val i = floor(beat / step).toInt().coerceIn(0, anchors.size - 2)
        return anchors[i] + (beat - i.toDouble() * step) / step * (anchors[i + 1] - anchors[i])
    }

    fun timeAt(beat: Int): Double = timeAt(beat.toDouble())

    fun beatAt(time: Double): Double {
        var lo = 0
        var hi = anchors.size - 2
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (anchors[mid] <= time) lo = mid else hi = mid - 1
        }
        return (lo + (time - anchors[lo]) / (anchors[lo + 1] - anchors[lo])) * step
    }

    /** Seconds a beat lasts around [beat]. */
    fun period(beat: Double): Double {
        val i = floor(beat / step).toInt().coerceIn(0, anchors.size - 2)
        return (anchors[i + 1] - anchors[i]) / step
    }

    /** The first beat at or after [time] that starts a group of [every] beats counted from [from]. */
    private fun nextOf(time: Double, every: Int, from: Int): Int =
        from + every * ceil((beatAt(time) - from) / every - 1e-6).toInt()

    fun nextBeat(time: Double): Int = nextOf(time, 1, 0)
    fun nextBar(time: Double): Int = nextOf(time, BAR_BEATS, bar)
    fun nextPhrase(time: Double): Int = nextOf(time, PHRASE_BEATS, phrase)

    fun startsBar(beat: Int) = Math.floorMod(beat - bar, BAR_BEATS) == 0
    fun startsPhrase(beat: Int) = Math.floorMod(beat - phrase, PHRASE_BEATS) == 0

    /** The owner's corrections, for when the finder counted at half or double speed or from the wrong beat. */
    fun doubled() = resampled(0.5, bar * 2, phrase * 2)
    fun halved() = resampled(2.0, bar / 2, phrase / 2)
    fun barMoved(by: Int) = BeatGrid(anchors, step, Math.floorMod(bar + by, BAR_BEATS), Math.floorMod(phrase + by, PHRASE_BEATS))

    private fun resampled(old: Double, newBar: Int, newPhrase: Int): BeatGrid {
        val shift = if (old == 2.0) bar % 2 else 0
        val last = (anchors.size - 1) * step
        val a = if (steady) doubleArrayOf(timeAt(shift), timeAt(shift + old * step))
        else DoubleArray(((last - shift) / old).toInt() + 1) { timeAt(shift + it * old) }
        return BeatGrid(a, if (steady) step else 1, Math.floorMod(newBar, BAR_BEATS), Math.floorMod(newPhrase, PHRASE_BEATS))
    }

    companion object {
        const val BAR_BEATS = 4
        const val PHRASE_BEATS = 32

        fun steady(first: Double, bpm: Double, bar: Int = 0, phrase: Int = bar) =
            BeatGrid(doubleArrayOf(first, first + 60 / bpm * 64), 64, bar, phrase)

        /**
         * How many beats of a song at [bpm] go to one beat of [other]: 1, 2 or a half, whichever
         * leaves the least to speed up or slow down (70 goes with 140).
         */
        fun beatsPerBeat(bpm: Double, other: Double): Double =
            doubleArrayOf(1.0, 2.0, 0.5).minBy { abs(ln(other * it / bpm)) }
    }
}

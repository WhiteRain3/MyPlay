package net.prototux.aare.dj

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A song's sound, decoded, at the mixer's own sample rate, in stereo. May still be filling up. */
interface Pcm {
    /** Frames in the whole song (an estimate until all of it is decoded). */
    val frames: Long

    /** Frames that can be read now, from the start. */
    val ready: Long

    /** Copies [n] frames from [at] as interleaved stereo. All of them lie inside [ready]. */
    fun read(at: Long, dst: FloatArray, dstFrame: Int, n: Int)

    /** One more user of the sound: each must [close] it once when done, and the last one's close frees its storage. */
    fun keep() = Unit
    fun close() = Unit
}

/** A song decoded into memory, for the tests and for short sounds. */
class MemoryPcm(private val x: FloatArray) : Pcm {
    override val frames: Long get() = x.size / 2L
    override val ready: Long get() = frames
    override fun read(at: Long, dst: FloatArray, dstFrame: Int, n: Int) =
        System.arraycopy(x, 2 * at.toInt(), dst, 2 * dstFrame, 2 * n)
}

/** A song ready to go on a deck. [analysis] is null while (or if) its beat is not known. */
class LoadedSong(val id: String, val pcm: Pcm, val analysis: SongAnalysis?)

/**
 * One deck's song as an endless line: loops and jumps are folded in here, so whatever reads it (the
 * time-stretch above all, which looks ahead) sees one piece of sound without seams.
 *
 * A place on the line is a "line place"; [song] turns it into a place in the song. Both are in
 * frames. Each seam is blended over [SEAM] frames just before it, so the hit after it stays whole.
 */
internal class Tape(private val rate: Int) {
    private var pcm: Pcm = NOTHING
    var grid: BeatGrid? = null
        private set

    /** Song place = line place + [shift], up to the next seam. */
    private var shift = 0L
    /** Whole beats taken by loops and jumps so far: beat on the line = beat in the song + this. */
    private var beatShift = 0

    /** Where the line jumps next, and to which song place; [NEVER]: nowhere. */
    private var seamAt = NEVER
    private var seamTo = 0L
    private var seamBeats = 0
    /** Frames of the loop that repeats at the seam, 0 for a single jump. */
    private var loop = 0L
    private var loopBeats = 0

    private val extra = FloatArray(2 * SEAM)
    private val fadeIn = FloatArray(SEAM) { sin(PI / 2 * (it + 0.5) / SEAM).toFloat().let { v -> v * v } }

    val frames: Long get() = pcm.frames
    val looping: Boolean get() = loop > 0
    val loopLength: Int get() = loopBeats
    /** The song place the loop starts at. */
    val loopStart: Long get() = if (loop > 0) seamTo else 0
    val jumpWaiting: Boolean get() = loop == 0L && seamAt != NEVER

    fun load(p: Pcm, g: BeatGrid?) { pcm = p; grid = g; shift = 0; beatShift = 0; clearSeam() }

    /** The beats have been found while the song plays. Loops and jumps made so far are forgotten, but not the place. */
    fun learn(g: BeatGrid?) { grid = g; beatShift = 0; if (loop > 0) clearSeam() }

    private fun clearSeam() { seamAt = NEVER; loop = 0; loopBeats = 0; seamBeats = 0 }

    fun song(line: Double): Double = when {
        line < seamAt -> line + shift
        loop > 0 -> seamTo + (line - seamAt).mod(loop.toDouble())
        else -> seamTo + (line - seamAt)
    }

    /** The beat on the line, which goes on counting through loops and jumps. Needs a grid. */
    fun beat(line: Double): Double = grid!!.beatAt((line + shift) / rate) + beatShift

    /** The line place of a beat, given the seams passed so far. */
    fun line(beat: Double): Double = grid!!.timeAt(beat - beatShift) * rate - shift

    /** The line place of the first beat after [line], or half a second on when there is no grid. */
    fun nextBeat(line: Double): Double {
        val g = grid ?: return line + rate / 2
        val at = song(line)
        val b = g.nextBeat(at / rate + 1e-4)
        return line + (g.timeAt(b) * rate - at)
    }

    /** Tells the line how far it has been played, so seams behind can be forgotten. */
    fun passed(line: Double) {
        while (line >= seamAt) {
            shift = seamTo - seamAt
            beatShift += seamBeats
            if (loop > 0) seamAt += loop else { clearSeam(); return }
        }
    }

    /** Repeats [beats] beats (up to a beat at a time apart) from the song beat [from] on. */
    fun loop(line: Double, from: Int, beats: Int): Boolean {
        val g = grid ?: return false
        passed(line)
        val a = (g.timeAt(from) * rate).toLong()
        val b = (g.timeAt(from + beats) * rate).toLong()
        if (a < 0 || b > pcm.frames || b - a < 2 * SEAM || line + shift >= b) return false
        loop = b - a
        loopBeats = beats
        seamAt = b - shift
        seamTo = a
        seamBeats = beats
        return true
    }

    /** The loop plays to its end once more, then the song goes on. */
    fun endLoop() { if (loop > 0) clearSeam() }

    /** At the line place [at], goes on from the song place [to] (both on a beat when there is a grid). */
    fun jump(at: Long, to: Long) {
        passed(at.toDouble() - rate / 2)
        val g = grid
        seamBeats = if (g == null) 0 else Math.round(g.beatAt((at + shift).toDouble() / rate) - g.beatAt(to.toDouble() / rate)).toInt()
        seamAt = at
        seamTo = to
        loop = 0
        loopBeats = 0
    }

    /** False while the decoder has not got as far as [n] frames past [line]. */
    fun has(line: Double, n: Int): Boolean {
        val s = song(line)
        return s >= pcm.frames || min(s + n, pcm.frames.toDouble()) <= pcm.ready
    }

    /** Interleaved stereo from the line; silence before the song and after it. */
    fun read(line: Long, dst: FloatArray, n: Int, dstFrame: Int = 0) {
        var at = line
        var out = dstFrame
        var left = n
        while (left > 0) {
            var turn = seamAt // the seam at or after [at]
            var place = at + shift
            if (at >= seamAt) {
                if (loop > 0) {
                    val round = (at - seamAt) / loop
                    turn = seamAt + (round + 1) * loop
                    place = seamTo + (at - seamAt - round * loop)
                } else { turn = NEVER; place = seamTo + (at - seamAt) }
            }
            val k = min(left.toLong(), turn - at).toInt()
            raw(place, dst, out, k)
            // The last frames before the seam blend into what comes before the place jumped to.
            val into = turn - SEAM
            if (turn != NEVER && at + k > into) {
                val a = max(at, into)
                val m = (at + k - a).toInt()
                raw(seamTo + (a - turn), extra, 0, m)
                for (i in 0 until m) {
                    val w = fadeIn[(a - into).toInt() + i]
                    val o = 2 * (out + (a - at).toInt() + i)
                    dst[o] += (extra[2 * i] - dst[o]) * w
                    dst[o + 1] += (extra[2 * i + 1] - dst[o + 1]) * w
                }
            }
            at += k; out += k; left -= k
        }
    }

    private fun raw(at: Long, dst: FloatArray, out: Int, n: Int) {
        val a = at.coerceIn(0, pcm.ready)
        val b = (at + n).coerceIn(a, pcm.ready)
        val before = (a - at).coerceIn(0, n.toLong()).toInt()
        val inside = (b - a).toInt()
        if (before > 0) dst.fill(0f, 2 * out, 2 * (out + before))
        if (inside > 0) pcm.read(a, dst, out + before, inside)
        if (before + inside < n) dst.fill(0f, 2 * (out + before + inside), 2 * (out + n))
    }

    companion object {
        const val SEAM = 240
        /** Later than any song, but far enough from the largest number to be added to. */
        private const val NEVER = Long.MAX_VALUE / 4
        val NOTHING: Pcm = MemoryPcm(FloatArray(0))
    }
}

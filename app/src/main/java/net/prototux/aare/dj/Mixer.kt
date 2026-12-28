package net.prototux.aare.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * One deck: a song, its speed, its cues and loops, its tone controls. Belongs to the audio thread;
 * nothing here allocates while playing, except [load].
 */
class Deck internal constructor(private val rate: Int, block: Int) {
    private val tape = Tape(rate)
    private val plain = ResampleStretcher(block)
    private val beats = BeatStretcher(rate)
    private var stretch: Stretcher = plain
    private val bands = ThreeBands(rate)
    private val sweep = SweepFilter(rate)

    var song: LoadedSong? = null
        private set
    var playing = false
        private set

    /** Where the song should be, on the tape's line: exact, and what the beat lock works with. */
    private var ideal = 0.0
    /** Song seconds per second heard. */
    var speed = 1.0
        private set
    /** Where [speed] is going, and how much it may change in a second. */
    private var speedTo = 1.0
    private var speedStep = 1e9

    /** Gains of the low, mid and high parts, and the filter (-1..1). Reached within a block. */
    var low = 1f
    var mid = 1f
    var high = 1f
    var filter = 0f

    /** Evens out loud and quiet songs. Moves to [trimTo] over a few seconds when that is learned late. */
    private var trim = 1f
    private var trimTo = 1f
    private val trimStep = 1f / (rate * 8)

    /** 0..1: fades in and out on play and pause, so neither clicks. */
    private var open = 0f
    private val openStep = 1f / (rate * 0.01f)

    val grid: BeatGrid? get() = tape.grid
    /** Seconds into the song. */
    val position: Double get() = max(0.0, tape.song(ideal)) / rate
    val duration: Double get() = tape.frames.toDouble() / rate
    val ended: Boolean get() = song != null && tape.song(ideal) >= tape.frames
    /** The beat on the line, counting on through loops and jumps. */
    val beat: Double get() = tape.beat(ideal)
    val loopBeats: Int get() = tape.loopLength
    /** Seconds into the song. */
    val loopFrom: Double get() = tape.loopStart.toDouble() / rate
    /** Really sounding: playing, or still fading out. */
    internal val sounding: Boolean get() = song != null && (playing || open > 0f)
    /** How far, in seconds, the sound strays from [position] right now. */
    internal val stray: Double get() = (stretch.at - ideal) / rate

    fun load(s: LoadedSong?, at: Double = 0.0) {
        song = s
        playing = false
        open = 0f
        val a = s?.analysis
        tape.load(s?.pcm ?: Tape.NOTHING, if (a != null && a.sure) a.grid else null)
        trimTo = trimOf(a)
        trim = trimTo
        ideal = Math.round(at * rate).toDouble()
        speed = 1.0; speedTo = 1.0
        low = 1f; mid = 1f; high = 1f; filter = 0f
        bands.reset(); sweep.reset()
        stretch = plain
        stretch.start(ideal)
    }

    private fun trimOf(a: SongAnalysis?) = if (a == null) 1f else dbToGain((LEVEL - a.loudness).coerceIn(-12.0, 6.0)).toFloat()

    /** The song's beats have been found while it plays. */
    internal fun learn(a: SongAnalysis) {
        val s = song ?: return
        song = LoadedSong(s.id, s.pcm, a)
        tape.learn(if (a.sure) a.grid else null)
        trimTo = trimOf(a)
    }

    /** Sets the tone controls at once, for a deck that is not sounding yet. */
    internal fun presetBands() = bands.reset(low, mid, high)

    fun play() { if (song != null && !ended) playing = true }
    fun pause() { playing = false }

    /** Goes to [to] now ([perSecond] 0) or by at most [perSecond] each second. */
    fun speed(to: Double, perSecond: Double = 0.0) {
        speedTo = to.coerceIn(1 - MAX_CHANGE, 1 + MAX_CHANGE)
        if (perSecond <= 0) { speed = speedTo; speedStep = 1e9 } else speedStep = perSecond
    }

    /** Goes to another place: at once while silent, on the next beat while playing. */
    fun seek(to: Double, onBeat: Boolean = true) {
        val place = Math.round(to.coerceIn(0.0, duration) * rate)
        if (!sounding) {
            ideal = place.toDouble()
            tape.load(song?.pcm ?: return, tape.grid)
            stretch.start(ideal)
            return
        }
        val soon = Math.round(ideal) + rate / 50
        val g = tape.grid
        val at = if (onBeat && g != null) Math.round(tape.nextBeat(soon.toDouble())) else soon
        tape.jump(at, place)
    }

    /** A jump is still ahead, or only just behind. */
    val jumping: Boolean get() = tape.jumpWaiting

    /** In [frames] of the song, goes on from [to] seconds; the two decks need not be on a beat for it. */
    internal fun jump(frames: Double, to: Double) = tape.jump(Math.round(ideal + frames), Math.round(to.coerceIn(0.0, duration) * rate))

    /** Loops [beats] beats from the beat now playing; false when they do not fit. */
    fun loop(beats: Int): Boolean {
        val g = tape.grid ?: return false
        return tape.loop(ideal, Math.floor(g.beatAt(position) + 0.02).toInt(), beats)
    }

    fun endLoop() = tape.endLoop()

    /** Line place of a beat, for the lock. */
    internal fun lineOf(beat: Double) = tape.line(beat)
    internal val line: Double get() = ideal

    /** Frames until the song place [seconds] is reached at the current speed, or a negative number. */
    internal fun framesTo(seconds: Double): Double = (seconds * rate - tape.song(ideal)) / speed

    /**
     * [n] frames into [out]. [target]: the line place to be at when they are over (the beat lock), or
     * NaN to go at the deck's own speed. False when there was nothing to play.
     */
    internal fun render(out: FloatArray, n: Int, target: Double = Double.NaN): Boolean {
        if (!sounding) return false
        if (!tape.has(ideal, n + rate)) { out.fill(0f, 0, 2 * n); return false } // the decoder is behind: wait
        if (target.isNaN()) {
            val step = speedStep * n / rate
            speed += (speedTo - speed).coerceIn(-step, step)
        } else {
            speed = ((target - ideal) / n).coerceIn(1 - MAX_CHANGE, 1 + MAX_CHANGE)
            speedTo = speed
        }
        choose()
        val to = ideal + speed * n
        stretch.render(tape, ideal, to, out, n)
        ideal = to
        // The stretch may still step back a little, so seams are forgotten only once well behind.
        tape.passed(min(ideal, stretch.at) - rate / 24)
        val want = if (playing) 1f else 0f
        for (i in 0 until n) {
            if (open != want) open = if (want > open) min(1f, open + openStep) else max(0f, open - openStep)
            if (trim != trimTo) trim = if (trimTo > trim) min(trimTo, trim + trimStep) else max(trimTo, trim - trimStep)
            val g = open * trim
            out[2 * i] *= g
            out[2 * i + 1] *= g
        }
        bands.run(out, n, low, mid, high)
        sweep.run(out, n, filter)
        if (ended) { playing = false; open = 0f }
        return true
    }

    /**
     * Near its own speed a song is resampled; further off, the pitch is kept. Once it is, it stays so
     * until the song is back at its own speed, because changing over in between would be heard.
     */
    private fun choose() {
        if (stretch === plain) {
            if (abs(speed - 1) > SMALL_CHANGE) { beats.start(ideal); stretch = beats }
        } else if (speed == 1.0 && speedTo == 1.0 && stretch.free) {
            // Back at its own speed: whatever is being heard now is the place.
            ideal = stretch.at
            plain.start(ideal)
            stretch = plain
        }
    }

    companion object {
        /** The most a song is ever sped up or slowed down. */
        const val MAX_CHANGE = 0.08
        /** Up to here the pitch may move with the speed: a quarter of a semitone. */
        const val SMALL_CHANGE = 0.015
        /** Every song is brought to about this loudness, leaving room for two at once. */
        const val LEVEL = -14.0
    }
}

/**
 * Two decks on one clock, added up into one stereo stream. Once lined up they cannot drift apart: the
 * following deck is told, block by block, exactly where to be.
 */
class Mixer(val rate: Int) {
    val a = Deck(rate, BLOCK)
    val b = Deck(rate, BLOCK)
    private val one = FloatArray(2 * BLOCK)
    private val two = FloatArray(2 * BLOCK)
    private val limiter = Limiter(rate)
    /** The echo a song is left with, how much goes into it, and from which deck. */
    private val echo = Echo(rate)
    internal var send = 0f
    private var sender: Deck? = null

    /** Readies the echo for [from], its repeats [seconds] apart. */
    internal fun echoOf(from: Deck, seconds: Double) { sender = from; send = 0f; echo.reset((seconds * rate).toInt()) }

    /** ...and ends it, whatever still repeats. */
    internal fun hush() { send = 0f; echo.hush() }

    /** Gets each song's sound that is needed no more, to close it (which may take a moment: not here). */
    var onDrop: (Pcm) -> Unit = { it.close() }
    /** All that was handed in and not yet dropped. */
    private val mine = ArrayList<Pcm>(4)

    /** Takes over one use of [p]. */
    internal fun own(p: Pcm) { if (mine.none { it === p }) mine += p }

    /** Drops what is on no deck, except [a] and [b]. */
    internal fun tidy(a: Pcm? = null, b: Pcm? = null) {
        var i = mine.size
        while (--i >= 0) {
            val p = mine[i]
            if (this.a.song?.pcm !== p && this.b.song?.pcm !== p && a !== p && b !== p) { mine.removeAt(i); onDrop(p) }
        }
    }

    private var leader: Deck? = null
    private var perBeat = 1.0
    private var offset = 0.0

    /** Frames the sound comes out late because the limiter looks ahead. */
    val delay: Int get() = limiter.delay

    fun other(d: Deck) = if (d === a) b else a

    /**
     * Makes the other deck follow [lead]: its beat [theirs] falls on [lead]'s beat [leads], and it plays
     * [perBeat] beats to each of [lead]'s. Both need a grid.
     */
    fun lock(lead: Deck, leads: Double, theirs: Double, perBeat: Double = 1.0) {
        check(lead.grid != null && other(lead).grid != null)
        leader = lead
        this.perBeat = perBeat
        offset = theirs - leads * perBeat
    }

    fun unlock() { leader = null }
    val locked: Boolean get() = leader != null

    /** [n] frames of interleaved stereo; [each] hears each deck alone, for the tests. */
    fun render(out: FloatArray, n: Int, at: Int = 0, each: ((Deck, FloatArray, Int) -> Unit)? = null) {
        var done = 0
        while (done < n) {
            val k = min(BLOCK, n - done)
            val lead = leader ?: a
            val follow = other(lead)
            val x = lead.render(one, k)
            val target = if (leader != null && follow.playing && lead.sounding) follow.lineOf(lead.beat * perBeat + offset) else Double.NaN
            val y = follow.render(two, k, target)
            if (x) each?.invoke(lead, one, k)
            if (y) each?.invoke(follow, two, k)
            val o = 2 * (at + done)
            for (i in 0 until 2 * k) out[o + i] = (if (x) one[i] else 0f) + (if (y) two[i] else 0f)
            val heard = if (sender === lead) (if (x) one else null) else if (y) two else null
            if (o == 0) { echo.run(heard, out, k, send); limiter.run(out, k) } else {
                val into = if (heard === one) two else one
                System.arraycopy(out, o, into, 0, 2 * k)
                echo.run(heard, into, k, send)
                limiter.run(into, k)
                System.arraycopy(into, 0, out, o, 2 * k)
            }
            done += k
        }
    }

    companion object {
        /** 10 ms at 48 kHz. */
        const val BLOCK = 480
    }
}

/** Fades with the same power all the way: the two gains' squares add up to one. */
internal object Fade {
    fun up(x: Double): Double = sin(PI / 2 * x.coerceIn(0.0, 1.0))
    fun down(x: Double): Double = up(1 - x)
}

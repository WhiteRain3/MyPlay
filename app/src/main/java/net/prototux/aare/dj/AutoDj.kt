package net.prototux.aare.dj

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Plays song after song and mixes each into the next. It drives the [mixer] from the audio thread:
 * everything here, [render] included, must be called from that one thread.
 *
 * It never starts sound by itself: [render] is silent until [start], and after [pause].
 */
class AutoDj(private val mixer: Mixer) {
    private var lead = mixer.a
    private val spare: Deck get() = mixer.other(lead)

    /** The song counted as playing: changes once a mix, when the next one becomes the louder. */
    var now: LoadedSong? = null
        private set
    var next: LoadedSong? = null
        private set
    var plan: MixPlan? = null
        private set
    var mixing = false
        private set
    /** 0..1 through the mix now running. */
    var progress = 0.0
        private set
    var playing = false
        private set

    var style = MixStyle.SMOOTH
        set(v) { field = v; if (!mixing) replan() }

    /** [now] has changed. Called from [render]. */
    var onNow: (LoadedSong) -> Unit = {}
    /** The next song is playing by itself: time to [queue] another. Called from [render]. */
    var onMixed: () -> Unit = {}
    /** The last song is over and nothing was queued. */
    var onEnd: () -> Unit = {}

    /** Gets each song's sound that is needed no more, to close it (which may take a moment: not here). */
    var onDrop: (Pcm) -> Unit = { it.close() }
    /** All that was handed in and not yet dropped. */
    private val mine = ArrayList<Pcm>(4)

    private var asked = false
    private var mixBeat = 0.0
    private var mixFrames = 0L
    private var told = false

    /** The deck [now] plays on. */
    val deck: Deck get() = if (mixing && told) spare else lead
    val position: Double get() = deck.position
    val speed: Double get() = deck.speed

    /** Seconds heard until the next mix starts; NaN when none is planned. */
    val untilMix: Double get() = plan?.let { if (mixing) 0.0 else max(0.0, (it.start - lead.position) / lead.speed) } ?: Double.NaN

    /** Seconds the mix now running still takes, about; 0 when none runs. */
    val mixLeft: Double get() = if (mixing) (plan?.seconds ?: 0.0) * (1 - progress) else 0.0

    private fun own(song: LoadedSong) { if (mine.none { it === song.pcm }) mine += song.pcm }

    /** Drops what no deck and no plan uses any more. */
    private fun tidy() {
        var i = mine.size
        while (--i >= 0) {
            val p = mine[i]
            if (mixer.a.song?.pcm !== p && mixer.b.song?.pcm !== p && next?.pcm !== p && now?.pcm !== p) { mine.removeAt(i); onDrop(p) }
        }
    }

    /** Plays [song] from [at] seconds, in place of whatever was on. Like [queue], it takes over one use of its sound. */
    fun start(song: LoadedSong, at: Double = song.analysis?.start ?: 0.0) {
        own(song)
        mixer.unlock()
        spare.load(null)
        lead.load(song, at)
        lead.play()
        now = song
        next = null
        mixing = false
        playing = true
        asked = false
        replan()
        tidy()
    }

    /** Goes straight to the song queued, after the one before it ran out. */
    fun startNext() { if (!mixing) next?.let { start(it); onNow(it); onMixed() } }

    /** Sets the song to mix into, or none. Ignored while a mix runs. */
    fun queue(song: LoadedSong?) {
        song?.let(::own)
        if (mixing) return tidy()
        next = song
        if (song != null && playing && lead.ended) start(song) else replan()
        tidy()
    }

    /** The playing song's beats have been found. During a mix this waits for the next song: nothing is done. */
    fun learn(id: String, a: SongAnalysis) {
        if (mixing || now?.id != id) return
        lead.learn(a)
        now = lead.song
        replan()
    }

    /** Goes to [at] seconds of the playing song. Does nothing while a mix runs. */
    fun seek(at: Double) {
        if (mixing) return
        lead.seek(at, onBeat = false)
        replan(from = at)
    }

    /** Mix into the next song from the next bar. Does nothing while a mix runs or with nothing queued. */
    fun mixNow() {
        if (mixing || next == null) return
        asked = true
        replan()
    }

    /** Silence at once, and both decks empty. */
    fun stop() {
        mixer.unlock()
        mixer.a.load(null)
        mixer.b.load(null)
        now = null; next = null; plan = null
        mixing = false; playing = false; asked = false; progress = 0.0
        tidy()
    }

    /** Both decks stop and go on in step. */
    fun pause() { playing = false; mixer.a.pause(); mixer.b.pause() }

    fun resume() {
        if (now == null) return
        playing = true
        lead.play()
        if (mixing) spare.play()
    }

    /** The playing song from its start. While mixing, the song coming in is left alone. */
    fun restart() {
        if (mixing) return
        asked = false
        lead.seek(now?.analysis?.start ?: 0.0, onBeat = false)
        replan(from = now?.analysis?.start ?: 0.0)
    }

    private fun replan(from: Double = lead.position) {
        val a = now
        val b = next
        if (a == null || b == null) { plan = null; return }
        val earliest = from + (MixPlanner.NOTICE + LOAD_SECONDS) * lead.speed
        fun at(speed: Double) = MixPlanner.plan(a.analysis, lead.duration, b.analysis, b.pcm.frames.toDouble() / mixer.rate, earliest, speed, style, asked)
        // The song may still be easing back to its own speed; work with the speed it will have by then.
        val first = at(lead.speed)
        val by = max(0.0, first.start - from) / lead.speed * EASE
        val then = lead.speed + (1 - lead.speed).coerceIn(-by, by)
        plan = if (abs(then - lead.speed) < 1e-9) first else at(then)
    }

    /** [n] frames of interleaved stereo. [each] hears each deck alone, for the tests. */
    fun render(out: FloatArray, n: Int, each: ((Deck, FloatArray, Int) -> Unit)? = null) {
        var done = 0
        while (done < n) {
            var k = min(Mixer.BLOCK, n - done)
            if (playing && !mixing) k = untilStart(k)
            if (playing && mixing) steer(k)
            mixer.render(out, k, done, each)
            if (playing && mixing) { mixFrames += k; if (progress >= 1) finish() }
            if (playing && !mixing && lead.ended) over()
            done += k
        }
    }

    /** Starts the mix if its moment has come, else how many of [k] frames to play up to it. */
    private fun untilStart(k: Int): Int {
        val p = plan ?: return k
        val left = lead.framesTo(p.start)
        if (left >= k) return k
        if (left > 0.5) return ceil(left).toInt().coerceIn(1, k)
        begin(p)
        return k
    }

    private fun begin(p: MixPlan) {
        val b = next ?: return
        val need = ((max(0.0, p.entry) + LOAD_SECONDS + 1) * mixer.rate).toLong()
        if (b.pcm.ready < min(need, b.pcm.frames)) {
            // Not decoded yet: look for the next place, unless the song is nearly out.
            if (lead.duration - lead.position > 2) { replan(); return }
        }
        lead.speed(lead.speed) // held through the mix
        spare.load(b, p.entry)
        if (p.matched) {
            val g = lead.grid!!
            val t = spare.grid!!
            mixBeat = Math.rint(g.beatAt(p.start)) + (lead.beat - g.beatAt(lead.position))
            spare.speed(p.speed)
            mixer.lock(lead, mixBeat, Math.rint(t.beatAt(p.entry)), p.perBeat)
        }
        MixCurve.apply(0.0, p, lead, spare)
        spare.presetBands()
        spare.play()
        mixing = true
        told = false
        mixFrames = 0
        progress = 0.0
    }

    private fun steer(k: Int) {
        val p = plan ?: return
        progress = if (p.matched) (lead.beat - mixBeat) / p.beats else mixFrames / (p.seconds * mixer.rate)
        progress = progress.coerceIn(0.0, 1.0)
        MixCurve.apply(progress, p, lead, spare)
        if (progress >= 0.5 && !told) tell()
    }

    private fun tell() {
        told = true
        now = next
        now?.let(onNow)
    }

    private fun finish() {
        if (!told) tell()
        mixer.unlock()
        lead.load(null)
        lead = spare
        lead.low = 1f; lead.mid = 1f; lead.high = 1f
        // Back to its own speed, too slowly to be noticed.
        lead.speed(1.0, EASE)
        next = null
        plan = null
        mixing = false
        asked = false
        progress = 0.0
        tidy()
        onMixed()
    }

    private fun over() {
        val b = next
        if (b != null) { start(b); onNow(b); onMixed() } else { playing = false; onEnd() }
    }

    companion object {
        /** Change of speed a second after a mix: 8% takes 80 seconds. */
        const val EASE = 0.001
        private const val LOAD_SECONDS = 0.4
    }
}

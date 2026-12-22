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

    private var asked = false
    private var mixBeat = 0.0
    private var mixFrames = 0L
    private var told = false
    /** Set while a fade begun by hand is being finished, in place of the [plan]'s own curve. */
    private var hands: Hands? = null
    /** Seconds in which the playing deck's sound still goes back to normal. */
    private var easing = 0.0

    /** The deck [now] plays on. */
    val deck: Deck get() = if (mixing && told) spare else lead
    val position: Double get() = deck.position
    val speed: Double get() = deck.speed

    /** Seconds heard until the next mix starts; NaN when none is planned. */
    val untilMix: Double get() = plan?.let { if (mixing) 0.0 else max(0.0, (it.start - lead.position) / lead.speed) } ?: Double.NaN

    /** Seconds the mix now running still takes, about; 0 when none runs. */
    val mixLeft: Double get() = if (mixing) (plan?.seconds ?: 0.0) * (1 - progress) else 0.0

    private fun own(song: LoadedSong) = mixer.own(song.pcm)

    /** Drops what no deck and no plan uses any more. */
    private fun tidy() = mixer.tidy(next?.pcm, now?.pcm)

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
        easing = 0.0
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
        hands = null; easing = 0.0
        tidy()
    }

    /** How the two decks stood when someone else took them. */
    class Left(val lead: Deck, val next: LoadedSong?, val mixing: Boolean, val progress: Double, val perBeat: Double, val playing: Boolean)

    /** Leaves the decks as they are, for [TwoDecks]. */
    internal fun letGo(): Left {
        val l = Left(lead, next, mixing, progress, plan?.perBeat ?: 1.0, playing)
        now = null; next = null; plan = null
        mixing = false; playing = false; asked = false; progress = 0.0
        hands = null; easing = 0.0
        return l
    }

    private class Hands(old: Deck, new: Deck) {
        private val from = floatArrayOf(old.low, old.mid, old.high, old.filter, new.low, new.mid, new.high, new.filter)
        fun apply(x: Double, old: Deck, new: Deck) {
            val out = Fade.down(x).toFloat()
            val up = Fade.up(x).toFloat()
            old.low = from[0] * out; old.mid = from[1] * out; old.high = from[2] * out; old.filter = from[3] * (1 - x).toFloat()
            fun rise(v: Float) = v + (1 - v) * up
            new.low = rise(from[4]); new.mid = rise(from[5]); new.high = rise(from[6]); new.filter = from[7] * (1 - x).toFloat()
        }
    }

    /**
     * Takes over decks that were worked by hand, as they are. With [new], both are playing: [old] is faded out and
     * [new] brought up within [seconds] ([heard]: it is the louder one already). Else [old] goes on, or stays paused, with
     * [then] as the next song, its sound back at normal within [ease] seconds.
     */
    internal fun take(old: Deck, new: Deck?, seconds: Double, heard: Boolean, then: LoadedSong?, ease: Double) {
        lead = old
        now = if (heard) new?.song else old.song
        next = if (new != null) new.song else then
        playing = old.playing || new?.playing == true
        asked = false
        progress = 0.0
        mixing = new != null
        if (new != null) {
            plan = MixPlan(old.position, new.position, style, false, 0, 1.0, new.speed, seconds)
            hands = Hands(old, new)
            mixFrames = 0
            told = heard
            return
        }
        mixer.unlock()
        hands = null
        easing = ease
        old.speed(1.0, EASE)
        if (!playing) { easing = 0.0; old.low = 1f; old.mid = 1f; old.high = 1f; old.filter = 0f }
        replan()
    }

    private fun ease(k: Int) {
        val part = min(1.0, k / (easing * mixer.rate)).toFloat()
        lead.low += (1 - lead.low) * part; lead.mid += (1 - lead.mid) * part; lead.high += (1 - lead.high) * part
        lead.filter -= lead.filter * part
        easing = max(0.0, easing - k.toDouble() / mixer.rate)
        if (easing == 0.0) { lead.low = 1f; lead.mid = 1f; lead.high = 1f; lead.filter = 0f }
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
        val earliest = from + (MixPlanner.NOTICE + LOAD_SECONDS + easing) * lead.speed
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
            if (playing && !mixing && easing > 0) ease(k)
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
        hands?.apply(progress, lead, spare) ?: MixCurve.apply(progress, p, lead, spare)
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
        hands = null
        lead.low = 1f; lead.mid = 1f; lead.high = 1f; lead.filter = 0f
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

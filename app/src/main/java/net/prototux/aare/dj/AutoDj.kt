package net.prototux.aare.dj

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Where in the old song the next one takes the lead. */
enum class MixPlace { DROP, PHRASE, BAR }

/** Why two songs are only faded into each other. */
enum class Simple { NOT_CHECKED, NO_BEAT }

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

    /** A move to be found, which takes too long for the audio thread. */
    class Ask internal constructor(internal val number: Int, private val a: SongAnalysis, private val b: SongAnalysis, private val style: MixStyle,
        private val from: Double, private val speed: Double, private val soon: Soon, private val last: Move?, private val lean: Lean, private val row: Int = 1) {
        /** Any thread. Null when none will do. */
        fun find(): Transition? = runCatching { TransitionPlanner(a, b, style, lean).plan(from, speed, soon, last, row = row) }.getOrNull()
    }

    /** Has a move found, and hands it to [answer] on the audio thread. By itself it is done on the spot. */
    var onAsk: (Ask) -> Unit = { answer(it, it.find()) }
    @Volatile private var asks = 0
    /** Whether anybody still waits for the answer. Any thread. */
    fun wants(ask: Ask) = ask.number == asks
    /** Seconds since the move still being found was asked for; NaN when none is. */
    private var waited = Double.NaN
    /** The same, over all that came too late in a row: they count together. */
    private var waitedInAll = 0.0
    /** Mixes made the plain way because no move was found in time, or none at all, for two songs that could have had one. */
    var fellBack = 0
        private set
    /** How many of them because the answer did not come in time. */
    var tooLate = 0
        private set
    private var late = false
    /** How long, in seconds, finding one takes here. */
    private var takes = 0.3
    private var mover: Mover? = null
    /** What the owner's thumbs say of each move. Counts from the next one looked for. */
    var lean: Lean = Lean.NONE
    /** The move made last, so that they vary. */
    private var last: Move? = null
    /** How often in a row. */
    private var row = 1

    /** [now] has changed. Called from [render]. */
    var onNow: (LoadedSong) -> Unit = {}
    /** The next song is playing by itself: time to [queue] another. Called from [render]. */
    var onMixed: () -> Unit = {}
    /** The last song is over and nothing was queued. */
    var onEnd: () -> Unit = {}

    /** The mix now running or planned; null while it is being found, or by hand. */
    val move: Move? get() = plan?.let { p -> if (hands != null || !mixing && !waited.isNaN()) null else p.by?.move ?: if (p.matched) null else Move.FADE }

    private var soon = Soon.NO
    private val asked: Boolean get() = soon != Soon.NO
    private var mixBeat = 0.0
    private var mixFrames = 0L
    private var told = false
    /** Set while a fade begun by hand is being finished, in place of the [plan]'s own curve. */
    private var hands: Hands? = null
    /** Seconds in which the playing deck's sound still goes back to normal. */
    private var easing = 0.0

    /** The deck the last song is still leaving, for a hundredth of a second after a [cut]. */
    private var leaving: Deck? = null

    /** The deck [now] plays on. */
    val deck: Deck get() = if (mixing && told) spare else lead
    val position: Double get() = deck.position
    val speed: Double get() = deck.speed

    /** Seconds heard until the next mix starts; NaN when none is planned. */
    val untilMix: Double get() = plan?.let { if (mixing) 0.0 else if (!waited.isNaN()) Double.NaN else max(0.0, (it.start - lead.position) / lead.speed) } ?: Double.NaN

    /** Seconds the mix now running still takes, about; 0 when none runs. */
    val mixLeft: Double get() = if (mixing) (plan?.seconds ?: 0.0) * (1 - (mover?.part ?: progress)) else 0.0

    private fun own(song: LoadedSong) = mixer.own(song.pcm)

    /** Drops what no deck and no plan uses any more. */
    private fun tidy() = mixer.tidy(next?.pcm, now?.pcm)

    /** Plays [song] from [at] seconds, in place of whatever was on. Like [queue], it takes over one use of its sound. */
    fun start(song: LoadedSong, at: Double = song.analysis?.start ?: 0.0) {
        own(song)
        dropMove()
        leaving = null
        spare.load(null)
        lead.load(song, at)
        lead.play()
        now = song
        next = null
        mixing = false
        playing = true
        soon = Soon.NO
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
        // Asked for with a song that is no longer wanted: it has to be asked for again.
        if (song == null) soon = Soon.NO
        if (song != null && playing && lead.ended) start(song) else replan()
        tidy()
    }

    /** More has been found out about the playing song or the next one. During a mix this waits: nothing is done. */
    fun learn(id: String, a: SongAnalysis) {
        if (mixing) return
        if (now?.id == id) { lead.learn(a); now = lead.song }
        else next?.takeIf { it.id == id }?.let { next = LoadedSong(id, it.pcm, a) } ?: return
        replan()
    }

    /** Goes to [at] seconds of the playing song. Does nothing while a mix runs. */
    fun seek(at: Double) {
        if (mixing) return
        lead.seek(at, onBeat = false)
        replan(from = at)
    }

    /**
     * Mix into the next song at the next good place. Asked again, or while a mix still leads up to its handover: a [cut].
     * Does nothing with nothing queued, or once the next song has the lead.
     */
    fun mixNow() {
        if (mixing) { if (!told) cut(); return }
        if (next == null) return
        if (asked) return cut()
        soon = Soon.GOOD_SPOT
        replan()
    }

    /**
     * On to the next song at once, without a mix: the one playing is gone within a hundredth of a second. A mix that
     * runs is over then, and the next song goes on from where it is.
     */
    fun cut() {
        val b = next
        if (b == null && !mixing || !playing) return
        val old = lead
        val new = spare
        val had = mixing && told
        if (!mixing) new.load(b, b?.analysis?.start ?: 0.0)
        // Nothing was mixed, as far as anybody listens.
        mixing = false
        if (!had) tell()
        old.pause()
        new.endLoop()
        new.play()
        leaving = old
        mixer.hush()
        settle(new)
    }

    /** The song that leaves has faded out. */
    private fun left() {
        val d = leaving ?: return
        if (d.sounding) return
        leaving = null
        d.load(null)
        tidy()
    }

    /** Seconds heard until the next song takes the lead; NaN when that is not known, or over. */
    val untilOver: Double get() {
        mover?.let { return if (it.over) Double.NaN else it.untilOver }
        val p = plan ?: return Double.NaN
        if (mixing || !waited.isNaN()) return Double.NaN
        val at = p.by?.let { lead.grid?.timeAt(it.beatA) } ?: return untilMix + if (p.matched) p.seconds else p.seconds / 2
        return max(0.0, (at - lead.position) / lead.speed)
    }

    /** What sort of place that is; null when it is none in particular. */
    val place: MixPlace? get() {
        val p = plan ?: return null
        val t = p.by
        return when {
            t?.move == Move.DROP -> MixPlace.DROP
            t != null -> if (t.phrase) MixPlace.PHRASE else MixPlace.BAR
            p.matched -> MixPlace.PHRASE
            else -> null
        }
    }

    /** Why the mix running or coming is only a simple one; null when it is not, or not yet known. */
    val simple: Simple? get() = if (mixing) simply else if (next == null || !waited.isNaN() || plan == null || plan?.by != null) null else whySimple()
    private var simply: Simple? = null
    /** Looked at by an older finder or not at all; else there is no beat to go by, or no move will do. */
    private fun whySimple() = if (listOf(now, next).any { s -> s?.analysis?.let { it.sure && it.bars.count == 0 } ?: true }) Simple.NOT_CHECKED else Simple.NO_BEAT

    /** Silence at once, and both decks empty. */
    fun stop() {
        dropMove()
        leaving = null
        last = null
        mixer.a.load(null)
        mixer.b.load(null)
        now = null; next = null; plan = null
        mixing = false; playing = false; soon = Soon.NO; progress = 0.0
        hands = null; easing = 0.0
        tidy()
    }

    /** No move runs or is being found any more. */
    private fun dropMove() {
        mixer.unlock()
        mixer.send = 0f
        mover = null
        asks++
        waited = Double.NaN
    }

    /** How the two decks stood when someone else took them. */
    class Left(val lead: Deck, val next: LoadedSong?, val mixing: Boolean, val progress: Double, val perBeat: Double, val playing: Boolean)

    /** Leaves the decks as they are, for [TwoDecks]. */
    internal fun letGo(): Left {
        leaving?.let { leaving = null; it.load(null) }
        val l = Left(lead, next, mixing, progress, plan?.perBeat ?: 1.0, playing)
        // The lock stays: the hand goes on from it.
        mixer.send = 0f
        mover = null
        asks++
        waited = Double.NaN
        now = null; next = null; plan = null
        mixing = false; playing = false; soon = Soon.NO; progress = 0.0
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
        soon = Soon.NO
        progress = 0.0
        mixing = new != null
        if (new != null) {
            plan = MixPlan(old.position, new.position, style, false, 0, 1.0, new.speed, seconds)
            hands = Hands(old, new)
            simply = null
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
        if (mixing) mover?.resume() ?: spare.play()
    }

    /** The playing song from its start. While mixing, the song coming in is left alone. */
    fun restart() {
        if (mixing) return
        soon = Soon.NO
        lead.seek(now?.analysis?.start ?: 0.0, onBeat = false)
        replan(from = now?.analysis?.start ?: 0.0)
    }

    /** Where the song would be mixed without a move: also what happens when none is found. */
    private fun replanPlain(from: Double = lead.position): Double {
        val a = now
        val b = next
        if (a == null || b == null) { plan = null; return lead.speed }
        val earliest = earliest(from)
        fun at(speed: Double) = MixPlanner.plan(a.analysis, lead.duration, b.analysis, b.pcm.frames.toDouble() / mixer.rate, earliest, speed, style, soon)
        // The song may still be easing back to its own speed; work with the speed it will have by then.
        val first = at(lead.speed)
        val by = max(0.0, first.start - from) / lead.speed * EASE
        val then = lead.speed + (1 - lead.speed).coerceIn(-by, by)
        plan = if (abs(then - lead.speed) < 1e-9) first else at(then)
        return then
    }

    private fun earliest(from: Double) = from + (MixPlanner.NOTICE + LOAD_SECONDS + easing) * lead.speed

    private fun replan(from: Double = lead.position, again: Boolean = false) {
        asks++
        waited = Double.NaN
        if (!again) waitedInAll = 0.0
        late = false
        val then = replanPlain(from)
        if (!canMove()) return
        val x = now!!.analysis!!
        val y = next!!.analysis!!
        // Until the answer comes the song plays on, so that much of it is no longer to be had.
        waited = 0.0
        onAsk(Ask(asks, x, y, style, earliest(from) + 1.5 * takes * lead.speed, then, soon, last, lean, row))
    }

    /** Both songs are known well enough for a real move. */
    private fun canMove() = listOf(now, next).all { s -> s?.analysis?.let { it.sure && it.bars.count >= TransitionPlanner.LEAST } == true }

    /** The answer to an [Ask]. One that is no longer wanted is passed over. */
    fun answer(ask: Ask, t: Transition?) {
        if (ask.number != asks || mixing) return
        takes = max(takes * 0.8, waited)
        waited = Double.NaN
        if (t == null) { if (plan.let { it != null && it.start < lead.position }) replanPlain(); return }
        // It took longer than ever before, and its moment has gone.
        if (t.start < lead.position && !lead.jumping) return replan(again = true)
        plan = MixPlan(t.start, t.entry, style, t.locked, t.beats, t.perBeat, 1.0, t.seconds, t)
    }

    /** [n] frames of interleaved stereo. [each] hears each deck alone, for the tests. */
    fun render(out: FloatArray, n: Int, each: ((Deck, FloatArray, Int) -> Unit)? = null) {
        var done = 0
        while (done < n) {
            var k = min(Mixer.BLOCK, n - done)
            if (playing && !mixing) k = untilStart(k)
            if (playing && mixing) { mover?.let { k = it.upTo(k) }; steer(k) }
            if (playing && !mixing && easing > 0) ease(k)
            mixer.render(out, k, done, each)
            left()
            if (playing && mixing) { mixFrames += k; if (progress >= 1) finish() }
            if (playing && !mixing && lead.ended) over()
            done += k
        }
    }

    /** Starts the mix if its moment has come, else how many of [k] frames to play up to it. */
    private fun untilStart(k: Int): Int {
        val p = plan ?: return k
        if (!waited.isNaN()) {
            waited += k.toDouble() / mixer.rate
            waitedInAll += k.toDouble() / mixer.rate
            // A better way is on its way, and until the plain one is due there is all the time in the world.
            // After that, and when a mix was asked for, only so much; and a song that is nearly out can't wait.
            if (!asked && p.start > lead.position + lead.speed) return k
            if (waitedInAll < PATIENCE && lead.duration - lead.position > p.seconds + 2) return k
            asks++
            late = true
            waited = Double.NaN
            if (p.start < lead.position) { replanPlain(); return k }
        }
        // It has been sent to another place and is still leaving the old one, which may lie past the mix.
        if (lead.jumping) return k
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
        p.by?.let { return begin(p, it, b) }
        if (canMove()) { fellBack++; if (late) tooLate++ }
        simply = whySimple()
        leaving = null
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

    private fun begin(p: MixPlan, t: Transition, b: LoadedSong) {
        simply = null
        leaving = null
        mover = Mover(mixer, lead, spare, t).also { it.begin(b) }
        mixing = true
        told = false
        progress = 0.0
    }

    private fun steer(k: Int) {
        mover?.let { m ->
            m.steer(k)
            progress = if (m.done) 1.0 else m.progress
            if (m.over && !told) tell()
            return
        }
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
        plan?.by?.move.let { row = if (it == last) row + 1 else 1; last = it }
        lead.load(null)
        settle(spare)
    }

    /** [on] plays by itself from now on. */
    private fun settle(on: Deck) {
        dropMove()
        lead = on
        hands = null
        easing = 0.0
        lead.low = 1f; lead.mid = 1f; lead.high = 1f; lead.filter = 0f
        // Back to its own speed, too slowly to be noticed.
        lead.speed(1.0, EASE)
        next = null
        plan = null
        mixing = false
        soon = Soon.NO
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
        /** So long, in seconds, a move may take to be found; then the mix goes ahead without. */
        private const val PATIENCE = 8.0
    }
}

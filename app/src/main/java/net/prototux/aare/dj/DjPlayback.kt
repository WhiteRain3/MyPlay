package net.prototux.aare.dj

import android.os.Handler
import android.os.SystemClock
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.random.Random

/** Why nothing is playing, or less than asked. */
enum class DjProblem { NO_PERMISSION, NO_SONGS, NOTHING_PLAYS, NO_SPACE, NO_SOUND }

/** A song in its turn. The same song coming round again is another [Turn]. */
data class Turn(val number: Long, val song: DjSong)

/** All a screen or a player needs to know about Auto DJ. */
data class DjState(
    /** Auto DJ has been started and not yet stopped. */
    val on: Boolean = false,
    val playing: Boolean = false,
    /** The first song is still being fetched. */
    val loading: Boolean = false,
    val last: Turn? = null,
    val now: Turn? = null,
    /** Chosen, and once [nextReady] decoded too. */
    val next: Turn? = null,
    val nextReady: Boolean = false,
    /** A mix was asked for and starts as soon as the next song is ready. */
    val asked: Boolean = false,
    val style: MixStyle = MixStyle.SMOOTH,
    val mixing: Boolean = false,
    /** 0..1 through the mix. */
    val progress: Double = 0.0,
    /** Seconds the mix still takes, about. */
    val mixLeft: Double = 0.0,
    /** Seconds until the next mix, as of [at]; NaN when none is planned. */
    val untilMix: Double = Double.NaN,
    /** The mix now running or planned, and its length in beats; null while it is not known. */
    val move: Move? = null,
    val moveBeats: Int = 0,
    /** Seconds until the next song takes the lead, as of [at], and at what sort of place; NaN when not known, or over. */
    val untilOver: Double = Double.NaN,
    val place: MixPlace? = null,
    /** Why the mix now running or planned is only a simple one; null when it is not. */
    val simple: Simple? = null,
    /** Mixes so far that were made the plain way though a real move was possible. */
    val fellBack: Int = 0,
    /** Seconds into the song, as heard at [at] (elapsed realtime), moving on by [speed] while [playing]. */
    val position: Double = 0.0,
    val speed: Double = 1.0,
    val duration: Double = 0.0,
    val at: Long = 0,
    /** Artwork of [now], [next] and [last], as JPEG. */
    val art: ByteArray? = null,
    val nextArt: ByteArray? = null,
    val lastArt: ByteArray? = null,
    val problem: DjProblem? = null,
    /** Songs met so far that cannot be mixed. */
    val cantMix: Int = 0,
    /** The two decks, while they are open: then [now] is the song heard more, and there is no [next]. */
    val decks: DecksState? = null,
)

/** Decodes one song; a stand-in for [SongDecoder] in the tests. */
fun interface DjDecoder {
    fun decode(song: DjSong, started: (Pcm) -> Unit, cancelled: () -> Boolean): Decoded
}

class Decoded(val pcm: Pcm?, val why: SongDecoder.Problem?)

/**
 * Auto DJ as a player: chooses songs, has them decoded and their beats found ahead of time, and keeps
 * the audio thread supplied. Call it on the main thread only; [changed] is called there too.
 */
class DjPlayback(
    private val songs: DjSongs,
    internal val store: AnalysisStore,
    internal val decoder: DjDecoder,
    private val output: DjOutput,
    private val focus: DjFocus,
    internal val main: Handler,
    private val order: () -> SongOrder.Lead,
    style: MixStyle,
    private val rate: Int = RATE,
    private val random: Random = Random.Default,
) {
    var state = DjState(style = style)
        private set
    /** Several may listen: the player and the screens. */
    val changed = LinkedHashSet<(DjState) -> Unit>()

    internal var audio: DjAudio? = null
        private set
    val desk = DjDesk(this)
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "myplay-dj-songs").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 } }
    /** Frees the songs' storage, away from the audio thread. */
    private val closer: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "myplay-dj-close").apply { isDaemon = true } }
    /** Goes up with every start and stop; work begun under an older number is dropped. */
    @Volatile private var run = 0
    /** Goes up when another next song is wanted than the one being fetched. */
    @Volatile private var fetch = 0
    private var turns = 0L
    private var pausedForOther = false
    /** The song ran out before another was ready. */
    private var ranOut = false
    /** ...and the next one is to start as soon as it is: not once the driver, a call or another player has said pause. */
    private var goOn = false
    /** The song last handed to the audio thread as the next one. */
    private var handed: DjSong? = null
    /** What is played from. */
    @Volatile private var source = DjSource.ALL
    /** A set was put in order already. */
    private fun lead(source: String) = if (source.startsWith(DjSource.SET)) SongOrder.Lead.LISTED else order()
    /** Set by the worker. */
    @Volatile private var queue: DjQueue? = null

    private fun set(s: DjState) { state = s; changed.toList().forEach { it(s) } }

    // ---- what one can ask of it ----

    /** Plays [source] (a [DjSource.id]) from the beginning, or a [first] song of it. */
    fun start(source: String, first: String? = null) {
        val mine = ++run
        fetch++
        pausedForOther = false
        ranOut = false
        goOn = false
        audio?.silence()
        set(DjState(on = true, loading = true, playing = true, style = state.style))
        main.removeCallbacks(sleep)
        worker.execute {
            if (!songs.allowed() && !DjSource.free(source, store)) return@execute problem(mine, DjProblem.NO_PERMISSION)
            this.source = source
            val all = songs.songs(source)
            if (all.isEmpty()) return@execute problem(mine, DjProblem.NO_SONGS)
            val q = DjQueue(all, lead(source), { store.fixes.get(it.id).weight }, { store.history.taste() }) { store.get(it.id) }
            queue = q
            all.filter { store.isBad(it.id) }.forEach(q::failed)
            var s = first?.let { f -> all.firstOrNull { it.id == f } }
                ?: if (q.lead == SongOrder.Lead.LISTED) q.next() else q.any(random)
            while (s != null && mine == run) {
                if (open(mine, s, q)) return@execute
                s = q.next()
            }
            if (mine == run) problem(mine, DjProblem.NOTHING_PLAYS)
        }
    }

    fun pause() {
        pausedForOther = false
        goOn = false
        hold()
        focus.leave()
    }

    private fun hold() {
        if (!state.on || !state.playing) return
        if (desk.isOpen) { audio?.tellDecks { it.hold() }; return }
        audio?.tell { it.pause() }
        set(fresh().copy(playing = false))
        main.postDelayed(sleep, SLEEP_MS)
    }

    fun resume() {
        if (!state.on || state.playing) return
        if (!focus.take(::lost, ::back)) return
        pausedForOther = false
        state.decks?.let { d -> audio?.tellDecks { it.goOn(); if (!it.playing) it.play(d.picked) }; return }
        main.removeCallbacks(sleep)
        if (ranOut) { if (state.nextReady) audio?.tell { it.startNext() } else audio?.tell { it.restart() } }
        ranOut = false
        goOn = false
        audio?.tell { it.resume() }
        set(fresh().copy(playing = true, problem = null))
    }

    /** Mix into the next song at the next good place, or as soon as it is ready. Once more, before the next song has the lead: on the next bar. */
    fun mixNow() {
        val s = state
        if (!s.on || s.now == null || s.decks != null) return
        // The next song has the lead already, or is not here yet.
        if (s.mixing && s.next == null || s.asked && !s.nextReady) return
        if (!s.playing) resume()
        if (!s.mixing) set(state.copy(asked = true))
        if (s.nextReady) audio?.tell { it.mixNow() }
    }

    /** This song from its start; in its first seconds, back to the last one with a mix. */
    fun previous() {
        val s = state
        if (!s.on || s.mixing || s.now == null || s.decks != null) return
        val last = s.last
        if (last == null || heard(s) > BACK_SECONDS) return seek(0.0)
        fetch(last.song, thenMix = true)
    }

    fun seek(seconds: Double) {
        if (!state.on || state.mixing || desk.isOpen) return
        audio?.tell { it.seek(seconds) }
        set(fresh().copy(position = seconds, untilMix = Double.NaN, at = SystemClock.elapsedRealtime()))
    }

    fun style(to: MixStyle) {
        if (to == state.style) return
        set(state.copy(style = to))
        audio?.tell { it.style = to }
    }

    fun stop() {
        run++
        fetch++
        main.removeCallbacks(sleep)
        main.removeCallbacks(watch)
        focus.leave()
        audio?.let { a -> a.silence(); a.quit() }
        audio = null
        pausedForOther = false
        ranOut = false
        goOn = false
        set(DjState(style = state.style, problem = state.problem))
        worker.execute { queue = null }
    }

    /** For good: this object cannot be used again. */
    fun release() { stop(); worker.shutdown() }

    internal fun drop(p: Pcm) { try { closer.execute { p.close() } } catch (_: RejectedExecutionException) { p.close() } }

    /** Where the song is now, in seconds, as heard. */
    fun heard(s: DjState = state): Double =
        if (s.playing && s.at > 0) s.position + (SystemClock.elapsedRealtime() - s.at) / 1000.0 * s.speed else s.position

    // ---- for the two decks ----

    internal fun put(s: DjState) = set(s)
    internal val round: Int get() = run
    internal fun newTurn(s: DjSong) = Turn(++turns, s)
    internal fun queued() = queue
    /** The next song on its way is not wanted any more. */
    internal fun dropFetch() { fetch++ }
    internal fun work(job: (DjQueue?) -> Unit) { worker.execute { job(queue) } }
    /** Small jobs that must not wait for a song being decoded. */
    internal fun aside(job: () -> Unit) { try { closer.execute(job) } catch (_: RejectedExecutionException) { } }
    internal fun takeFocus() = focus.take(::lost, ::back)
    internal fun artOf(s: DjSong) = songs.art(s)
    internal fun learned(id: String, a: SongAnalysis) { desk.found(id, a); audio?.let { if (desk.isOpen) it.tellDecks { d -> d.learn(id, a) } else it.tell { dj -> dj.learn(id, a) } } }
    internal fun watchSoon() { main.removeCallbacks(watch); main.postDelayed(watch, DECKS_MS) }

    /** The decks have started, or all stopped. */
    internal fun playingIs(on: Boolean) {
        main.removeCallbacks(sleep)
        if (on) { pausedForOther = false; return }
        if (!pausedForOther) focus.leave()
        main.postDelayed(sleep, SLEEP_MS)
    }

    /** Auto DJ has the decks back, as [g] says. */
    internal fun taken(g: TwoDecks.Given, turns: Map<String, Turn>, art: Map<String, ByteArray?>) {
        val now = g.now?.let(turns::get) ?: return stop()
        val next = g.next?.let(turns::get)
        handed = next?.song
        set(fresh().copy(decks = null, now = now, next = next, last = g.last?.let(turns::get), art = art[now.song.id], nextArt = g.next?.let(art::get), lastArt = g.last?.let(art::get),
            nextReady = next != null && !g.mixing, mixing = g.mixing, playing = g.playing, asked = false, duration = now.song.seconds))
        worker.execute { queue?.started(now.song) }
        main.removeCallbacks(sleep)
        if (!g.playing) main.postDelayed(sleep, SLEEP_MS)
        if (!g.mixing && next == null) fetch(null, thenMix = false)
    }

    // ---- the worker's part ----

    private fun problem(mine: Int, why: DjProblem) { main.post { if (mine == run) { set(state.copy(problem = why)); stop() } } }

    /** Decodes and starts the first song; false when it does not play. */
    private fun open(mine: Int, s: DjSong, q: DjQueue): Boolean {
        val known = store.get(s.id)
        val got = decoder.decode(s, { pcm -> pcm.keep(); main.post { if (mine == run) begin(s, LoadedSong(s.id, pcm, known)) else drop(pcm) } }, { mine != run })
        if (got.pcm == null) return failed(mine, s, q, got.why)
        q.started(s)
        main.post { if (mine == run) state.now?.takeIf { it.song == s }?.let { set(fresh().copy(duration = got.pcm.frames.toDouble() / rate)) } }
        val a = try { if (known == null) learn(s, got.pcm) { mine != run } else null } finally { got.pcm.close() }
        if (a != null) {
            q.learned(s)
            main.post { if (mine == run) learned(s.id, a) }
        }
        main.post { if (mine == run) fetch(null, thenMix = false) }
        return true
    }

    private fun failed(mine: Int, s: DjSong, q: DjQueue, why: SongDecoder.Problem?): Boolean {
        when (why) {
            SongDecoder.Problem.CANCELLED, null -> return true
            // Not the song's fault: do not hold it against it, and do not try them all.
            SongDecoder.Problem.NO_SPACE -> { problemLater(mine); return true }
            else -> { why.cantMix?.let { store.markBad(s.id, it) }; q.failed(s) }
        }
        main.post { if (mine == run) set(state.copy(cantMix = q.unplayable)) }
        return false
    }

    /** No room for the next song: the one playing plays on, and the screen says why. */
    private fun problemLater(mine: Int) = main.post {
        if (mine != run) return@post
        set(state.copy(problem = DjProblem.NO_SPACE, asked = false))
        if (state.now == null) stop()
    }

    internal fun learn(s: DjSong, pcm: Pcm, cancelled: () -> Boolean): SongAnalysis? =
        look(s, pcm, rate, store, cancelled)

    /** Gets [wanted], or else the best song to follow, ready to be mixed in. Main thread. */
    private fun fetch(wanted: DjSong?, thenMix: Boolean) {
        if (desk.isOpen) return
        val mine = run
        val turn = ++fetch
        val stale = { mine != run || turn != fetch }
        if (thenMix) { set(state.copy(next = null, nextReady = false, nextArt = null, asked = true)); audio?.tell { it.queue(null) } }
        worker.execute {
            val q = queue ?: return@execute
            q.lead = lead(source)
            var s = wanted ?: q.next()
            while (s != null && !stale()) {
                val song: DjSong = s
                main.post { if (!stale()) set(state.copy(next = Turn(++turns, song), nextReady = false, nextArt = null)) }
                val got = decoder.decode(song, {}, stale)
                if (got.pcm != null) {
                    val a = store.get(song.id) ?: learn(song, got.pcm, stale)?.also { q.learned(song) }
                    val lean = store.history.taste().moves
                    // Our one use of it goes on to the deck, or ends here.
                    main.post { if (!stale()) { audio?.tell { it.lean = lean }; ready(song, LoadedSong(song.id, got.pcm, a)); art(song) } else drop(got.pcm) }
                    return@execute
                }
                if (failed(mine, song, q, got.why)) return@execute
                s = q.next()
            }
        }
    }

    // ---- back on the main thread ----

    private fun begin(s: DjSong, loaded: LoadedSong) {
        if (!focus.take(::lost, ::back)) { drop(loaded.pcm); set(state.copy(problem = DjProblem.NO_SOUND)); return stop() }
        val a = audio ?: DjAudio(output, rate, ::drop) { main.post { set(state.copy(problem = DjProblem.NO_SOUND)); stop() } }.also { a -> audio = a; a.onDecks = { main.post { desk.look() } }; a.start() }
        val mine = run
        val style = state.style
        val play = state.playing
        a.tell { dj ->
            dj.style = style
            dj.onNow = { l ->
                // Null where nothing was mixed: one song had ended before the other began.
                val move = if (dj.mixing) dj.move ?: Move.BASS_SWAP else null
                val beats = dj.plan?.beats ?: 0
                main.post { if (mine == run && !desk.isOpen) { if (move != null) keep(state.now?.song?.id, l.id, move, beats); nowIs(l.id) } }
            }
            dj.onMixed = { main.post { if (mine == run && !desk.isOpen) mixed() } }
            dj.onEnd = { main.post { if (mine == run && !desk.isOpen) ended() } }
            dj.start(loaded)
            if (!play) dj.pause()
        }
        set(state.copy(loading = false, now = Turn(++turns, s), next = null, nextReady = false, position = 0.0, speed = 1.0,
            duration = loaded.pcm.frames.toDouble() / rate, at = SystemClock.elapsedRealtime(), untilMix = Double.NaN))
        art(s)
        main.removeCallbacks(watch)
        main.postDelayed(watch, WATCH_MS)
    }

    private fun ready(s: DjSong, l: LoadedSong) {
        handed = s
        if (ranOut && goOn && focus.take(::lost, ::back)) {
            // Too late to be mixed in: it simply starts.
            ranOut = false
            goOn = false
            main.removeCallbacks(sleep)
            audio?.tell { it.start(l) }
            set(state.copy(playing = true))
            nowIs(l.id)
            mixed()
            return
        }
        val mix = state.asked
        audio?.tell { it.queue(l); if (mix) it.mixNow() }
        set(state.copy(nextReady = true))
    }

    /** Remembers a mix that was made. */
    private fun keep(from: String?, to: String, move: Move, beats: Int) {
        val time = System.currentTimeMillis()
        if (from != null) worker.execute { store.history.add(time, from, to, move, beats) }
    }

    /** The next song has become the louder one. */
    private fun nowIs(id: String) {
        val n = state.next?.takeIf { it.song.id == id } ?: Turn(++turns, handed?.takeIf { it.id == id } ?: return)
        val old = state.now
        set(state.copy(last = old, now = n, next = null, nextReady = false, lastArt = state.art, art = state.nextArt, nextArt = null, duration = n.song.seconds, position = 0.0, at = 0))
        worker.execute { queue?.started(n.song) }
        if (state.art == null) art(n.song)
        look()
    }

    private fun mixed() {
        set(fresh().copy(mixing = false, asked = false, progress = 0.0))
        fetch(null, thenMix = false)
    }

    /** The last song ran out with nothing after it. */
    private fun ended() {
        ranOut = true
        goOn = true
        set(fresh().copy(playing = false))
        main.postDelayed(sleep, SLEEP_MS)
    }

    private fun art(s: DjSong) {
        val mine = run
        worker.execute {
            val a = songs.art(s) ?: return@execute
            main.post {
                if (mine != run) return@post
                if (state.now?.song == s) set(state.copy(art = a)) else if (state.next?.song == s) set(state.copy(nextArt = a))
            }
        }
    }

    private fun lost(forAWhile: Boolean) {
        val was = state.playing || goOn
        goOn = false
        hold()
        // A call: go on after it. Another player: that is what is wanted now.
        pausedForOther = forAWhile && was
        if (desk.isOpen && forAWhile) return
        if (!forAWhile) focus.leave()
    }

    private fun back() {
        if (!pausedForOther) return
        // It had run out, and the next one is still not here: it starts when it is.
        if (ranOut && !state.nextReady) { pausedForOther = false; goOn = true } else resume()
    }

    /** Paused this long, the DJ gives up its memory and storage. */
    private val sleep = Runnable { if (state.on && !state.playing) stop() }

    private val watch = object : Runnable {
        override fun run() { if (state.on) { if (desk.isOpen) desk.look() else if (state.playing) look(); main.postDelayed(this, if (desk.isOpen) DECKS_MS else WATCH_MS) } }
    }

    /** The state with the audio thread's latest figures. */
    private fun fresh(): DjState {
        val n = audio?.now?.takeIf { it.at > 0 } ?: return state
        return state.copy(position = n.position, speed = n.speed, untilMix = n.untilMix, mixing = n.mixing, progress = n.progress, mixLeft = n.mixLeft, at = n.at, move = n.move, moveBeats = n.beats, fellBack = n.fellBack, untilOver = n.untilOver, place = n.place, simple = n.simple)
    }

    private fun look() { val f = fresh(); if (f != state) set(f) }

    companion object {
        const val RATE = 48_000
        const val BACK_SECONDS = 5.0
        private const val WATCH_MS = 250L
        private const val DECKS_MS = 100L
        private const val SLEEP_MS = 10 * 60_000L
    }
}

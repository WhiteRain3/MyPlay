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
    /** ...and at once: a plain change, the moment that song is ready. */
    val atOnce: Boolean = false,
    /** The song ran out before another was ready: that one starts by itself. */
    val waiting: Boolean = false,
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
    /** How many of them because the answer did not come in time. */
    val tooLate: Int = 0,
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
    /** [now] came to the phone lately, Auto DJ plays it for the first time, and it has no thumb yet. */
    val new: Boolean = false,
    /** The thumb just given. */
    val thumbed: Thumbed? = null,
    /** [next] and some good ones in its place, the best first. Empty while they are looked for. */
    val upNext: List<UpNext> = emptyList(),
    /** Songs met so far that cannot be mixed. */
    val cantMix: Int = 0,
    /** The two decks, while they are open: then [now] is the song heard more, and there is no [next]. */
    val decks: DecksState? = null,
)

/** What a thumb was taken for, shown for a moment; so long another press changes it or takes it back. */
data class Thumbed(val up: Boolean, /** Null: it was for the song. */ val move: Move?, val simple: Boolean = false, val undone: Boolean = false,
    /** Down twice: the mix was badly made, and the song keeps what it had. */
    val bad: Boolean = false)

/** A song that could come next: [bpm] and [key] where known, [move] how it would be mixed in; null when that is not known. */
data class UpNext(val song: DjSong, val bpm: Double?, val key: Int, val move: Move? = null, val planned: Boolean = false)

/** Auto DJ is what the car's player shows ([shown]: its app there; [self]: this app). */
fun DjState.plays(shown: String?, self: String): Boolean = on && now != null && decks == null && shown == "media:$self"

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
    /** All songs of the phone, whatever is played from. */
    private val library: () -> List<DjSong> = { emptyList() },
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
    private var goOn: Boolean
        get() = state.waiting
        set(v) { if (v != state.waiting) set(state.copy(waiting = v)) }
    /** When [DjState.now] took over from another song. */
    private var cameAt = Long.MIN_VALUE / 2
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
    /** [first]: the song to begin with, by its id; [from]: how far into it, in seconds, asked for when it is about to sound. */
    fun start(source: String, first: String? = null, from: (() -> Double)? = null) {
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
            store.history.then.settle(all, library)
            val twins = store.twins.which(all)
            val q = DjQueue(all, lead(source), { store.fixes.get(it.id).weight }, { store.history.taste() }, fresh(all), twins, store.twins.hidden(), DjPast.of(store.history.recent(), twins::of), random) { store.get(it.id) }
            queue = q
            all.filter { store.isBad(it.id) }.forEach(q::failed)
            val wanted = first?.let { f -> all.firstOrNull { it.id == f } }
            var s = wanted
                ?: if (q.lead == SongOrder.Lead.LISTED) q.next() else q.any(random)
            while (s != null && mine == run) {
                if (open(mine, s, q, from.takeIf { s == wanted })) return@execute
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

    /**
     * "Next": mix into the next song at the next good place, or as soon as it is ready. Asked again, or while a mix runs:
     * change to it now, or the moment it is ready. A song that has only just taken over is not skipped: whoever asked meant that one.
     */
    fun mixNow() {
        // What the audio thread did a moment ago counts too.
        val s = fresh()
        if (!s.on || s.now == null || s.decks != null) return
        val since = SystemClock.elapsedRealtime() - cameAt
        if (since < MEANT_MS) { audio?.tell { if (it.mixing) it.cut() }; return }
        // On to the next one so soon says a little of this one. Changing at once says nothing of the mix.
        val inMix = s.mixing && s.next != null
        if (!s.asked && !inMix && s.playing && s.last != null && since < SOON_SECONDS * 1000L) s.now.song.let { x -> aside { store.history.hint(false, 0.25, mapOf(Traits.song(x.id) to 1.0)) } }
        if (!s.playing) {
            // It ran out: what comes next starts by itself, or with this.
            if (goOn) return set(state.copy(asked = true, atOnce = true))
            val out = ranOut && s.nextReady
            resume()
            if (out || !state.playing) return
        }
        val now = s.asked || inMix
        set(state.copy(asked = true, atOnce = now))
        when {
            now -> audio?.tell { it.cut() }
            s.nextReady -> audio?.tell { it.mixNow() }
        }
    }

    // ---- thumbs ----

    /** A mix made, or about to be; what is said of it early waits until it is. */
    private class Made(val move: Move?, val simple: Boolean) {
        /** Its place in the history. The [aside] thread's own. */
        var id = 0L
        /** Elapsed realtime until which a thumb is still for it. */
        var until = Long.MAX_VALUE
        @Volatile var rating = DjMix.Rating.NONE
    }
    private var made: Made? = null
    private var coming: Made? = null

    /** The last thumb: about a mix or a song. */
    private class Given(val mix: Made?, val song: DjSong?, val new: Boolean, val rating: DjMix.Rating, val at: Long,
        /** What had been said of the mix before the first press, */
        val mixWas: DjMix.Rating,
        /** and of the song. */
        val songWas: Was)
    /** The [aside] thread's own. */
    private class Was { var thumb: Thumb? = null }
    private var given: Given? = null
    private val unthumb = Runnable { set(state.copy(thumbed = null)) }

    /**
     * A thumb: while a mix runs and for a while after, for the mix; else for the song. Within a few seconds,
     * - down again: not the song, the mix was badly made. Where no mix has been yet, it takes the thumb back;
     * - up after down, or after down twice: takes it back, and what was said before holds again;
     * - up again: takes it back; down after up: down.
     */
    fun thumb(up: Boolean) {
        val s = state
        if (!s.on || s.now == null || s.decks != null) return
        val now = SystemClock.elapsedRealtime()
        val before = given?.takeIf { now - it.at < TAKE_BACK_MS && it.rating != DjMix.Rating.NONE }
        val rating = when {
            before == null -> if (up) DjMix.Rating.UP else DjMix.Rating.DOWN
            up -> DjMix.Rating.NONE
            before.rating == DjMix.Rating.UP -> DjMix.Rating.DOWN
            before.mix ?: made != null -> DjMix.Rating.BAD_MIX
            else -> DjMix.Rating.NONE
        }
        val mix = if (before != null) before.mix ?: made.takeIf { rating == DjMix.Rating.BAD_MIX } else if (s.mixing && s.next != null) coming ?: Made(s.move, s.simple != null).also { coming = it } else made?.takeIf { now < it.until }
        val song = if (before != null) before.song else if (mix == null) s.now.song else null
        val new = before?.new ?: s.new
        val mixWas = if (before?.mix != null) before.mixWas else mix?.rating ?: DjMix.Rating.NONE
        val songWas = before?.songWas ?: Was()
        val undone = rating == DjMix.Rating.NONE
        // A thumb up pressed twice is gone altogether; a thumb down that was not meant leaves things as they were.
        val clear = before?.rating == DjMix.Rating.UP
        if (mix != null) {
            mix.rating = if (undone && !clear) mixWas else rating
            aside { if (mix.id != 0L) store.history.rate(mix.id, mix.rating) }
        }
        if (song != null) aside {
            if (before == null) songWas.thumb = store.history.saidOf(song)
            when {
                rating == DjMix.Rating.BAD_MIX || undone && !clear -> store.history.putBack(song, songWas.thumb)
                else -> store.history.rateSong(song, rating, new)
            }
        }
        given = Given(mix, song, new, rating, now, mixWas, songWas)
        val rated = song != null && !undone && rating != DjMix.Rating.BAD_MIX
        set(s.copy(thumbed = Thumbed(up, mix?.let { it.move ?: Move.FADE }, mix?.simple == true, undone, rating == DjMix.Rating.BAD_MIX),
            new = if (song != null && song == s.now.song) new && !rated else s.new))
        main.removeCallbacks(unthumb)
        main.postDelayed(unthumb, TAKE_BACK_MS)
    }

    // ---- what comes next ----

    /** Chosen while a mix ran: comes after it. */
    private var wish: DjSong? = null

    /** One of [DjState.upNext] is to come next. */
    fun choose(id: String) {
        val s = state
        val pick = s.upNext.firstOrNull { it.song.id == id }?.song ?: return
        if (s.next?.song == pick || !playNext(pick)) return
        val not = s.next?.song
        aside {
            store.history.hint(true, 0.25, mapOf(Traits.song(pick.id) to 1.0))
            if (not != null) store.history.hint(false, 0.1, mapOf(Traits.song(not.id) to 1.0))
        }
    }

    /** [song], any on the phone, comes next, mixed in when the time has come. During a mix: after it. */
    fun playNext(song: DjSong): Boolean {
        val s = state
        if (!s.on || s.now == null || s.decks != null || s.now.song == song) return false
        if (s.mixing) { wish = song; return true }
        audio?.tell { it.queue(null) }
        fetch(song, thenMix = false)
        return true
    }

    /** Not that one after this one: it goes from the list, and the two hardly come together again. */
    fun notThis(id: String) {
        val s = state
        val now = s.now?.song ?: return
        val not = s.upNext.firstOrNull { it.song.id == id } ?: return
        if (!s.on || s.mixing || s.decks != null) return
        aside { store.history.notAfter(now.id, id) }
        worker.execute { queue?.skip(not.song) }
        if (s.next?.song == not.song) {
            audio?.tell { it.queue(null) }
            set(state.copy(next = null, nextReady = false, nextArt = null, upNext = s.upNext - not))
            fetch(null, thenMix = false)
        } else set(state.copy(upNext = s.upNext - not))
    }

    /** All that could come next, the best first; only those with [query] in them. [found] is called on the main thread. */
    fun browse(query: String, found: (List<DjPick>) -> Unit) {
        val now = state.now?.song
        val mine = ++browsing
        aside { val l = if (mine == browsing) queue?.picks(now, query) else null; main.post { if (mine == browsing && l != null) found(l) } }
    }
    @Volatile private var browsing = 0

    /** Come to the phone since it was first looked at, and never played by Auto DJ. */
    private fun fresh(all: List<DjSong>): Set<String> {
        val new = store.history.then.added(all)
        return if (new.isEmpty()) new else store.heard.without(all.filter { it.id in new }).map { it.id }.toSet()
    }

    /** Auto DJ plays [t]: for the first time ever? */
    private fun hear(t: Turn) {
        aside {
            val new = store.heard.first(t.song) && store.history.then.added(listOf(t.song)).isNotEmpty() && t.song.id !in store.history.ratedSongs()
            if (new) main.post { if (state.now == t) set(state.copy(new = true)) }
        }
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
        forget()
        main.removeCallbacks(unthumb)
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
        forget()
        val now = g.now?.let(turns::get) ?: return stop()
        val next = g.next?.let(turns::get)
        handed = next?.song
        set(fresh().copy(decks = null, now = now, next = next, last = g.last?.let(turns::get), art = art[now.song.id], nextArt = g.next?.let(art::get), lastArt = g.last?.let(art::get),
            nextReady = next != null && !g.mixing, mixing = g.mixing, playing = g.playing, asked = false, atOnce = false, duration = now.song.seconds))
        worker.execute { queue?.started(now.song) }
        main.removeCallbacks(sleep)
        if (!g.playing) main.postDelayed(sleep, SLEEP_MS)
        if (!g.mixing && next == null) fetch(null, thenMix = false)
    }

    // ---- the worker's part ----

    private fun problem(mine: Int, why: DjProblem) { main.post { if (mine == run) { set(state.copy(problem = why)); stop() } } }

    /** Decodes and starts the first song; false when it does not play. */
    private fun open(mine: Int, s: DjSong, q: DjQueue, from: (() -> Double)?): Boolean {
        val known = store.get(s.id)
        val got = decoder.decode(s, { pcm -> pcm.keep(); main.post { if (mine == run) begin(s, LoadedSong(s.id, pcm, known), from) else drop(pcm) } }, { mine != run })
        if (got.pcm == null) return failed(mine, s, q, got.why)
        q.started(s)
        main.post { if (mine == run) state.now?.takeIf { it.song == s }?.let { set(fresh().copy(duration = got.pcm.frames.toDouble() / rate)) } }
        val a = try { if (known == null || !known.heard) learn(s, got.pcm) { mine != run } else null } finally { got.pcm.close() }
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
        set(state.copy(problem = DjProblem.NO_SPACE, asked = false, atOnce = false))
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
        val at = state.now?.song to heard()
        if (thenMix) { set(state.copy(next = null, nextReady = false, nextArt = null, asked = true, atOnce = false)); audio?.tell { it.queue(null) } }
        worker.execute {
            val q = queue ?: return@execute
            q.lead = lead(source)
            val few = q.few(1 + OTHERS)
            var s = wanted ?: few.firstOrNull()
            while (s != null && !stale()) {
                val song: DjSong = s
                main.post { if (!stale()) set(state.copy(next = Turn(++turns, song), nextReady = false, nextArt = null, upNext = emptyList())) }
                val got = decoder.decode(song, {}, stale)
                if (got.pcm != null) {
                    val a = store.get(song.id) ?: learn(song, got.pcm, stale)?.also { q.learned(song) }
                    val lean = store.history.taste().lean(random)
                    // Our one use of it goes on to the deck, or ends here.
                    val again = a != null && !a.heard
                    if (again) got.pcm.keep()
                    main.post { if (!stale()) { audio?.tell { it.lean = lean }; ready(song, LoadedSong(song.id, got.pcm, a)); art(song) } else drop(got.pcm) }
                    fun tell() {
                        val l = offer(listOf(song) + few.filter { it != song }.take(OTHERS), at, lean, stale)
                        main.post { if (!stale() && state.next?.song == song) set(state.copy(upNext = l)) }
                    }
                    try {
                        tell()
                        // Looked at by an older finder: it can be mixed at once, and better once it is listened to. That takes a while, and ends when another song is asked for.
                        val better = if (again) learn(song, got.pcm, stale) else null
                        if (better != null) { q.learned(song); main.post { if (mine == run) learned(song.id, better) }; tell() }
                    } finally { if (again) got.pcm.close() }
                    return@execute
                }
                if (failed(mine, song, q, got.why)) return@execute
                s = q.next()
            }
        }
    }

    /** What each of [songs] would be like after the one playing, [at] so many seconds into it. */
    private fun offer(songs: List<DjSong>, at: Pair<DjSong?, Double>, lean: Lean, stale: () -> Boolean): List<UpNext> {
        val x = at.first?.let { store.get(it.id) }?.takeIf { it.sure }
        val style = state.style
        return songs.mapIndexed { i, s ->
            val y = if (stale()) null else store.get(s.id)
            val t = if (x == null || y == null || !y.sure) null else runCatching { TransitionPlanner(x, y, style, lean).run { plan(at.second) ?: plan(0.0) } }.getOrNull()
            UpNext(s, y?.takeIf { it.sure }?.grid?.bpm, y?.key ?: -1, t?.move ?: if (x != null && y != null) Move.FADE else null, i == 0)
        }
    }

    // ---- back on the main thread ----

    private fun begin(s: DjSong, loaded: LoadedSong, from: (() -> Double)?) {
        if (!focus.take(::lost, ::back)) { drop(loaded.pcm); set(state.copy(problem = DjProblem.NO_SOUND)); return stop() }
        val a = audio ?: DjAudio(output, rate, ::drop) { main.post { set(state.copy(problem = DjProblem.NO_SOUND)); stop() } }.also { a -> audio = a; a.onDecks = { main.post { desk.look() } }; a.start() }
        val mine = run
        val style = state.style
        val play = state.playing
        // Not into its last moments: there would be nothing left to mix.
        val at = from?.invoke()?.coerceAtMost(loaded.pcm.frames.toDouble() / rate - LAST_S)?.takeIf { it > 0 }
        a.tell { dj ->
            dj.style = style
            dj.onNow = { l ->
                // Null where nothing was mixed: one song had ended before the other began.
                val move = if (dj.mixing) dj.move ?: Move.BASS_SWAP else null
                val beats = dj.plan?.beats ?: 0
                val how = dj.plan?.by
                val simple = dj.simple != null
                main.post { if (mine == run && !desk.isOpen) { if (move != null) keep(state.now?.song?.id, l.id, move, beats, how, simple) else { made = null; coming = null }; nowIs(l.id) } }
            }
            dj.onMixed = { main.post { if (mine == run && !desk.isOpen) mixed() } }
            dj.onEnd = { main.post { if (mine == run && !desk.isOpen) ended() } }
            if (at == null) dj.start(loaded) else dj.start(loaded, at)
            if (!play) dj.pause()
        }
        forget()
        val first = Turn(++turns, s)
        set(state.copy(loading = false, now = first, next = null, nextReady = false, new = false, upNext = emptyList(), position = at ?: 0.0, speed = 1.0,
            duration = loaded.pcm.frames.toDouble() / rate, at = SystemClock.elapsedRealtime(), untilMix = Double.NaN))
        hear(first)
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
        val now = state.atOnce
        audio?.tell { it.queue(l); if (now) it.cut() else if (mix) it.mixNow() }
        set(state.copy(nextReady = true))
    }

    /** Remembers a mix that was made. */
    private fun keep(from: String?, to: String, move: Move, beats: Int, how: Transition?, simple: Boolean) {
        val time = System.currentTimeMillis()
        val next = state.next?.song?.takeIf { it.id == to }
        val m = coming ?: Made(move, simple)
        coming = null
        made = m
        if (from != null) aside {
            m.id = store.history.add(time, from, to, move, beats, Traits.of(move, beats, how, store.get(from), store.get(to), next, store.history.names))
            if (m.rating != DjMix.Rating.NONE) store.history.rate(m.id, m.rating)
        }
    }

    /** No mix is being talked about any more. */
    private fun forget() { made = null; coming = null; given = null; wish = null }

    /** The next song has become the louder one. */
    private fun nowIs(id: String) {
        val n = state.next?.takeIf { it.song.id == id } ?: Turn(++turns, handed?.takeIf { it.id == id } ?: return)
        val old = state.now
        cameAt = SystemClock.elapsedRealtime()
        set(state.copy(last = old, now = n, next = null, nextReady = false, lastArt = state.art, art = state.nextArt, nextArt = null, asked = false, atOnce = false, duration = n.song.seconds, position = 0.0, at = 0, new = false, upNext = emptyList()))
        hear(n)
        worker.execute { queue?.started(n.song) }
        if (state.art == null) art(n.song)
        look()
    }

    private fun mixed() {
        coming = null
        made?.let { if (it.until == Long.MAX_VALUE) it.until = SystemClock.elapsedRealtime() + SOON_SECONDS * 1000L }
        // What was asked for since the song took over is for the one after it.
        set(fresh().copy(mixing = false, progress = 0.0))
        fetch(wish.also { wish = null }, thenMix = false)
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
        return state.copy(position = n.position, speed = n.speed, untilMix = n.untilMix, mixing = n.mixing, progress = n.progress, mixLeft = n.mixLeft, at = n.at, move = n.move, moveBeats = n.beats, fellBack = n.fellBack, tooLate = n.tooLate, untilOver = n.untilOver, place = n.place, simple = n.simple)
    }

    private fun look() { val f = fresh(); if (f != state) set(f) }

    companion object {
        const val RATE = 48_000
        const val BACK_SECONDS = 5.0
        /** So long after a mix a thumb is still for it. */
        const val SOON_SECONDS = 30
        /** So long after a song took over, "next" still means that change. */
        const val MEANT_MS = 2_000L
        /** A song taken over from another player begins at least so long before its end. */
        const val LAST_S = 10.0
        /** So long a thumb shows, and can be changed or taken back. */
        const val TAKE_BACK_MS = 4000L
        /** Songs offered in place of the next one. */
        const val OTHERS = 4
        private const val WATCH_MS = 250L
        private const val DECKS_MS = 100L
        private const val SLEEP_MS = 10 * 60_000L
    }
}

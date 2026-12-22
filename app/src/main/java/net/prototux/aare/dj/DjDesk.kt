package net.prototux.aare.dj

import java.text.Normalizer

/** One deck, for the screen. */
data class DeckState(
    val song: DjSong? = null,
    val art: ByteArray? = null,
    /** Beats, cues and waveform; null while they are being looked for. */
    val analysis: SongAnalysis? = null,
    /** A song on its way to this deck. */
    val loading: DjSong? = null,
    val playing: Boolean = false,
    /** Starts on the other deck's next beat. */
    val waiting: Boolean = false,
    /** Seconds into the song, as heard at [DecksState.at], moving on by [speed] while [playing]. */
    val position: Double = 0.0,
    val speed: Double = 1.0,
    val duration: Double = 0.0,
    /** Beats of the loop that is on, and the second it starts at. */
    val loop: Int = 0,
    val loopFrom: Double = 0.0,
    val low: Float = 1f, val mid: Float = 1f, val high: Float = 1f,
    val filter: Float = 0f,
) {
    val sure: Boolean get() = analysis?.sure == true
    val bpm: Double? get() = analysis?.takeIf { it.sure }?.grid?.let { it.bpm * speed }
}

data class DecksState(
    val a: DeckState = DeckState(), val b: DeckState = DeckState(),
    val picked: Side = Side.A,
    val fader: Double = 0.0,
    val sync: Boolean = true,
    /** False when the two songs cannot be matched. */
    val canSync: Boolean = true,
    val locked: Boolean = false,
    /** Why the last song did not get onto its deck. */
    val problem: DjProblem? = null,
    val at: Long = 0,
) {
    fun of(s: Side) = if (s == Side.A) a else b
}

/** A song to put on a deck, and how well it goes with the one on the other. */
data class DjPick(val song: DjSong, val bpm: Double?, val key: Int, val match: Match) {
    enum class Match { BEST, GOOD, NONE, UNKNOWN }
}

/**
 * The two decks, on the main thread: [DjPlayback]'s other half while they are open. Every command is refused unless
 * [parked] says the car stands, asked anew each time; [close] gives what plays back to Auto DJ.
 */
class DjDesk internal constructor(private val dj: DjPlayback) {
    /** Unknown counts as moving. */
    var parked: () -> Boolean = { false }
    val isOpen: Boolean get() = dj.state.decks != null

    private class Known(val turn: Turn, val analysis: SongAnalysis?, val art: ByteArray?)
    private val known = HashMap<String, Known>()
    private val loading = HashMap<Side, DjSong>()
    private val ticket = hashMapOf(Side.A to 0, Side.B to 0)

    private inline fun may(then: () -> Unit) { if (isOpen && parked()) then() }

    /** Takes over from Auto DJ, which must have a song on. */
    fun open(): Boolean {
        val s = dj.state
        if (isOpen) return true
        val audio = dj.audio ?: return false
        if (!parked() || !s.on || s.now == null) return false
        known.clear(); loading.clear()
        s.last?.let { keep(it, s.lastArt) }
        s.now.let { keep(it, s.art) }
        s.next?.let { keep(it, s.nextArt) }
        dj.dropFetch()
        dj.put(s.copy(decks = DecksState(), next = null, nextReady = false, nextArt = null, last = null, lastArt = null, mixing = false, asked = false, untilMix = Double.NaN))
        audio.openDecks()
        audio.tellDecks { d -> val side = d.louder; dj.main.post { pick(side) } }
        dj.watchSoon()
        return true
    }

    private fun keep(t: Turn, art: ByteArray?) {
        known[t.song.id] = Known(t, known[t.song.id]?.analysis, art)
        dj.aside {
            val a = dj.store.get(t.song.id) ?: return@aside
            dj.main.post { known[t.song.id]?.let { if (it.analysis == null) known[t.song.id] = Known(it.turn, a, it.art) }; look() }
        }
    }

    /** Auto DJ carries on with what plays. The car moves off, or the screen is left. */
    fun close() {
        if (!isOpen) return
        val audio = dj.audio
        // A song not on its deck yet stays away; one already there is decoded to its end.
        for (s in loading.keys) ticket[s] = ticket.getValue(s) + 1
        loading.clear()
        dj.put(dj.state.copy(decks = null))
        val mine = dj.round
        audio?.closeDecks { g -> dj.main.post { if (mine == dj.round) dj.taken(g, known.mapValues { it.value.turn }, known.mapValues { it.value.art }) } } ?: dj.stop()
    }

    // ---- the controls ----

    fun pick(side: Side) = may { dj.put(dj.state.copy(decks = dj.state.decks!!.copy(picked = side))) }

    fun playPause(side: Side) = may {
        val d = dj.state.decks!!.of(side)
        if (d.song == null) return
        if (!d.playing && !d.waiting && !dj.takeFocus()) return
        dj.audio?.tellDecks { it.playPause(side) }
    }

    fun cueBy(side: Side, step: Int) = tell { it.cueBy(side, step) }
    fun cue(side: Side, index: Int) = tell { it.cue(side, index) }
    fun loop(side: Side, beats: Int) = tell { it.loop(side, beats) }
    fun sync(side: Side) = tell { it.sync(side) }
    fun fade(steps: Int) = tell { it.fade(steps) }
    fun tempo(side: Side, steps: Int) = tell { it.tempo(side, steps) }
    fun filter(side: Side, steps: Int) = tell { if (steps == 0) it.resetFilter(side) else it.turnFilter(side, steps) }
    fun eq(side: Side, band: Band, steps: Int) = tell { if (steps == 0) it.resetEq(side, band) else it.turnEq(side, band, steps) }

    private fun tell(order: (TwoDecks) -> Unit) = may { dj.audio?.tellDecks(order) }

    /** Puts [song] on a deck in place of what is there. */
    fun load(side: Side, song: DjSong) = may {
        val mine = dj.round
        val t = ticket.getValue(side) + 1
        ticket[side] = t
        loading[side] = song
        dj.put(dj.state.copy(decks = dj.state.decks!!.copy(problem = null)))
        look()
        val stale = { mine != dj.round || t != ticket.getValue(side) }
        dj.work { queue ->
            if (stale()) return@work
            val a = dj.store.get(song.id)
            val got = dj.decoder.decode(song, { pcm ->
                pcm.keep()
                dj.main.post {
                    if (stale() || !isOpen) dj.drop(pcm) else {
                        loading.remove(side)
                        known[song.id] = Known(dj.newTurn(song), a, null)
                        dj.audio?.tellDecks { it.load(side, LoadedSong(song.id, pcm, a)) } ?: dj.drop(pcm)
                    }
                }
            }, stale)
            if (got.pcm == null) {
                val why = if (got.why == SongDecoder.Problem.NO_SPACE) DjProblem.NO_SPACE else DjProblem.NOTHING_PLAYS
                if (got.why == SongDecoder.Problem.UNREADABLE || got.why == SongDecoder.Problem.TOO_LONG) { dj.store.markBad(song.id); queue?.failed(song) }
                dj.main.post { if (!stale()) { loading.remove(side); dj.state.decks?.let { dj.put(dj.state.copy(decks = it.copy(problem = why))) }; look() } }
                return@work
            }
            queue?.started(song)
            val found = try { if (a == null) dj.learn(song, got.pcm, stale) else null } finally { got.pcm.close() }
            if (found != null) queue?.learned(song)
            val art = dj.artOf(song)
            dj.main.post {
                val k = known[song.id] ?: return@post
                known[song.id] = Known(k.turn, found ?: k.analysis, art)
                if (found != null) dj.learned(song.id, found)
                look()
            }
        }
    }

    /** The songs of the source, the best match for the other deck first; [query]: only those with it in the title or the artist. */
    fun browse(side: Side, query: String, got: (List<DjPick>) -> Unit) = may {
        val other = dj.state.decks!!.of(side.other).song
        dj.aside {
            val list = dj.queued()?.picks(other, query).orEmpty()
            dj.main.post { got(list) }
        }
    }

    /** The beats of a song that Auto DJ was still looking for. */
    internal fun found(id: String, a: SongAnalysis) { known[id]?.let { known[id] = Known(it.turn, a, it.art) } }

    // ---- what the audio thread says ----

    /** Brings the state up to date. */
    internal fun look() {
        val s = dj.state
        val was = s.decks ?: return
        val n = dj.audio?.decksNow ?: return
        fun deck(side: Side): DeckState {
            val d = n.of(side)
            val k = d.id?.let(known::get)
            return DeckState(k?.turn?.song, k?.art, k?.analysis, loading[side], d.playing, d.waiting, d.position, d.speed, d.duration, d.loop, d.loopFrom, d.low, d.mid, d.high, d.filter)
        }
        val decks = was.copy(a = deck(Side.A), b = deck(Side.B), fader = n.fader, sync = n.sync, canSync = n.canSync, locked = n.locked, at = n.at)
        val loud = n.of(n.louder)
        val k = loud.id?.let(known::get)
        val playing = n.a.going || n.b.going
        dj.put(s.copy(decks = decks, now = k?.turn ?: s.now, art = if (k != null) k.art else s.art, playing = playing, position = loud.position, speed = loud.speed, duration = loud.duration, at = n.at))
        if (playing != s.playing) dj.playingIs(playing)
    }
}

/** For finding: no accents, no capitals. */
internal fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

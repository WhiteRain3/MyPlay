package net.prototux.aare.dj

import kotlin.random.Random

/** Which song comes after which: every song once before any comes again. Pure; any thread. */
class DjQueue(private val songs: List<DjSong>, var lead: SongOrder.Lead, private val never: (DjSong) -> Boolean = { false }, private val known: (DjSong) -> SongAnalysis?) {
    private val byId = songs.associateBy { it.id }
    /** All that Auto DJ may choose; the owner's own hand may choose any. */
    private val wanted = songs.filterNot(never).ifEmpty { songs }
    private val left = LinkedHashSet(wanted.map { it.id })
    private val bad = HashSet<String>()
    private val facts = HashMap<String, SongOrder.Song>()

    var last: DjSong? = null
        private set
    var now: DjSong? = null
        private set

    /** Songs that turned out not to play. */
    val unplayable: Int get() = bad.size

    private fun facts(s: DjSong): SongOrder.Song = facts.getOrPut(s.id) {
        val a = known(s)
        SongOrder.Song(s.id, s.artist, if (a != null && a.sure) a.grid!!.bpm else 0.0, a?.key ?: -1, a?.energy ?: 0)
    }

    /** More is known about a song now. */
    @Synchronized fun learned(s: DjSong) { facts.remove(s.id) }

    @Synchronized fun started(s: DjSong) {
        if (now != null && now != s) last = now
        now = s
        left.remove(s.id)
    }

    @Synchronized fun failed(s: DjSong) { bad += s.id; left.remove(s.id); if (last == s) last = null }

    /** All that can be played, the best to go with [other] first; [query]: only those with it in the title or the artist. */
    @Synchronized fun picks(other: DjSong?, query: String): List<DjPick> {
        val to = other?.let(::facts)
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        val some = songs.filter { s -> s.id !in bad && s.id != other?.id && (words.isEmpty() || plain(s.title + " " + s.artist.orEmpty()).let { t -> words.all { it in t } }) }
        val all = some.map { s ->
            val f = facts(s)
            val match = when {
                to == null || to.bpm <= 0 || f.bpm <= 0 -> DjPick.Match.UNKNOWN
                else -> {
                    val by = kotlin.math.abs(to.bpm * BeatGrid.beatsPerBeat(f.bpm, to.bpm) / f.bpm - 1)
                    if (by > Deck.MAX_CHANGE) DjPick.Match.NONE else if (by <= Deck.MAX_CHANGE / 2 && Keys.distance(to.key, f.key) <= 1) DjPick.Match.BEST else DjPick.Match.GOOD
                }
            }
            DjPick(s, f.bpm.takeIf { it > 0 }, f.key, match) to if (to == null) 0.0 else SongOrder.cost(to, f, SongOrder.Lead.SMART)
        }
        return all.sortedBy { it.second }.map { it.first }
    }

    /** Any song to begin with. */
    @Synchronized fun any(random: Random): DjSong? = wanted.filter { it.id !in bad }.randomOrNull(random)

    /** The best song to follow, or null when none but the one playing can be played. */
    @Synchronized fun next(): DjSong? {
        if (left.isEmpty()) wanted.forEach { if (it.id !in bad && it != now) left += it.id }
        val pool = left.mapNotNull { byId[it] }
        return SongOrder.next(now?.let(::facts), pool.map(::facts), lead)?.let { byId[it.id] }
    }
}

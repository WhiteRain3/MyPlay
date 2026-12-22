package net.prototux.aare.dj

/** Which song comes after which: every song once before any comes again. Pure; one thread. */
class DjQueue(private val songs: List<DjSong>, var lead: SongOrder.Lead, private val known: (DjSong) -> SongAnalysis?) {
    private val byId = songs.associateBy { it.id }
    private val left = LinkedHashSet(songs.map { it.id })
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
    fun learned(s: DjSong) { facts.remove(s.id) }

    fun started(s: DjSong) {
        if (now != null && now != s) last = now
        now = s
        left.remove(s.id)
    }

    fun failed(s: DjSong) { bad += s.id; left.remove(s.id); if (last == s) last = null }

    /** The best song to follow, or null when none but the one playing can be played. */
    fun next(): DjSong? {
        if (left.isEmpty()) songs.forEach { if (it.id !in bad && it != now) left += it.id }
        val pool = left.mapNotNull { byId[it] }
        return SongOrder.next(now?.let(::facts), pool.map(::facts), lead)?.let { byId[it.id] }
    }
}

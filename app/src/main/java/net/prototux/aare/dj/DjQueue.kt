package net.prototux.aare.dj

import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/** Which song comes after which: every song once before any comes again. Pure; any thread, but [next] takes its time. */
class DjQueue(private val songs: List<DjSong>, var lead: SongOrder.Lead, private val weight: (DjSong) -> DjSongFix.Weight = { DjSongFix.Weight.NORMAL },
    private val taste: () -> DjTaste = { DjTaste.NONE }, fresh: Set<String> = emptySet(), private val known: (DjSong) -> SongAnalysis?) {
    private val byId = songs.associateBy { it.id }
    /** All that Auto DJ may choose; the owner's own hand may choose any. */
    private val wanted = songs.filter { weight(it) != DjSongFix.Weight.NEVER }.ifEmpty { songs }
    private val more = songs.filter { weight(it) == DjSongFix.Weight.MORE }.map { it.id }.toSet()
    private val left = LinkedHashSet(wanted.map { it.id })
    private val bad = HashSet<String>()
    private val facts = HashMap<String, SongOrder.Song>()
    /** What was played, in order. */
    private val played = ArrayList<String>()
    private val asked = ConcurrentHashMap<Pair<String, String>, Move>()
    /** New on the phone and never played: worked in now and then. Where nearly all are new, none is. */
    private val fresh = if (fresh.size * 4 > songs.size) emptySet() else fresh

    var last: DjSong? = null
        private set
    var now: DjSong? = null
        private set

    /** Songs that turned out not to play. */
    val unplayable: Int get() = bad.size

    private fun facts(s: DjSong): SongOrder.Song = facts.getOrPut(s.id) {
        val a = known(s)
        SongOrder.Song(s.id, s.artist, if (a != null && a.sure) a.grid!!.bpm else 0.0, a?.key ?: -1, a?.energy ?: 0, a?.drive?.toDouble() ?: 0.0, s.id in more)
    }

    /** More is known about a song now. */
    @Synchronized fun learned(s: DjSong) { facts.remove(s.id); asked.keys.removeAll { it.first == s.id || it.second == s.id } }

    @Synchronized fun started(s: DjSong) {
        if (now != null && now != s) last = now
        if (now != s) played += s.id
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

    /** Not that one, this time round. */
    @Synchronized fun skip(s: DjSong) { left.remove(s.id) }

    /** Any song to begin with. */
    @Synchronized fun any(random: Random): DjSong? = wanted.filter { it.id !in bad }.randomOrNull(random)

    /**
     * The best song to follow, or null when none but the one playing can be played. Reads what is known of a few
     * songs and tries mixes of them: not on the main thread, and nobody else waits for the queue meanwhile.
     */
    fun next(): DjSong? = few(1).firstOrNull()

    /** The best [count] to follow, the best first; as [next]. */
    fun few(count: Int): List<DjSong> {
        val liked = taste()
        var due = false
        val before: List<SongOrder.Song>
        val pool: List<SongOrder.Song>
        val by: SongOrder.Lead
        synchronized(this) {
            if (left.isEmpty()) wanted.forEach { if (it.id !in bad && it != now) left += it.id }
            before = played.mapNotNull { byId[it] }.map(::facts)
            // Those wanted more often need not wait until all others were heard, only for a while.
            if (songs.size > 2 * AGAIN) for (id in more + byId.keys.filter(liked::likes)) if (id !in bad && id !in played.takeLast(AGAIN)) left += id
            pool = left.mapNotNull { byId[it] }.map(::facts)
            by = lead
            due = played.takeLast(EVERY).none { it in fresh }
        }
        val open = HashMap<String, SongAnalysis?>()
        fun all(id: String) = open.getOrPut(id) { byId[id]?.let(known)?.takeIf { it.sure } }
        val lean = liked.lean()
        val set = SetPlanner(by, liking = { a, b -> liked.of(a, b) - if (due && b.id in fresh) FRESH else 0.0 }) { a, b ->
            (asked[a.id to b.id] ?: run {
                val x = all(a.id)
                val y = all(b.id)
                // The shape of the best mix, wherever the song playing is now.
                if (x == null || y == null) null else runCatching { TransitionPlanner(x, y, MixStyle.SMOOTH).plan(0.0) }.getOrNull()?.move?.also { asked[a.id to b.id] = it }
            })?.let { SetPlanner.worth(it, lean) }
        }
        return set.few(before, pool, count).mapNotNull { byId[it.id] }
    }

    private companion object {
        /** A song wanted more often may come again after this many others. */
        const val AGAIN = 20
        /** A new song about every so many, and what it may cost more than another. */
        const val EVERY = 4
        const val FRESH = 1.0
    }
}

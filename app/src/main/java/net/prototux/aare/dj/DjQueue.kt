package net.prototux.aare.dj

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** What was played on other days, for [DjQueue]; ids as [TwinFinder.Which.of] gives them. */
internal class DjPast(
    /** Not to be played again yet, the longest ago first. */
    val resting: List<String> = emptyList(),
    /** How often each was played, long ago counting less. */
    val plays: Map<String, Double> = emptyMap(),
) {
    companion object {
        /** A song rests for so many others, or so many hours of play, whichever is more. */
        const val SONGS = 60
        private const val HOURS = 3.0
        private const val HOUR = 60 * 60_000.0
        /** Half as much after so long. */
        private const val HALF = 21 * 24 * HOUR
        /** The longest time between two mixes that was still one evening. */
        private const val PAUSE = 15 * 60_000L

        fun of(history: List<DjMix>, same: (String) -> String, now: Long = System.currentTimeMillis()): DjPast {
            val l = history.sortedBy { it.time }
            val plays = HashMap<String, Double>()
            val last = LinkedHashSet<String>()
            var played = 0.0
            for ((i, m) in l.withIndex().reversed()) {
                val to = same(m.to)
                val from = same(m.from)
                // The first song of an evening was never mixed into.
                val began = i == 0 || same(l[i - 1].to) != from
                val old = Math.pow(0.5, (now - m.time).coerceAtLeast(0) / HALF)
                plays.merge(to, old, Double::plus)
                if (began) plays.merge(from, old, Double::plus)
                if (last.size < SONGS || played < HOURS * HOUR) { last += to; last += from }
                if (i > 0) played += (m.time - l[i - 1].time).coerceIn(0, PAUSE)
            }
            return DjPast(last.toList().asReversed(), plays)
        }
    }
}

/**
 * Which song comes after which: every song once before any comes again, and none that was played lately, also on other
 * days. Several files of one recording ([twins]) are one song. Pure; any thread, but [next] takes its time.
 */
class DjQueue internal constructor(private val songs: List<DjSong>, var lead: SongOrder.Lead, private val weight: (DjSong) -> DjSongFix.Weight = { DjSongFix.Weight.NORMAL },
    private val taste: () -> DjTaste = { DjTaste.NONE }, fresh: Set<String> = emptySet(), private val twins: TwinFinder.Which = TwinFinder.Which.NONE, hidden: Set<String> = emptySet(),
    private val past: DjPast = DjPast(), private val random: Random = Random.Default, private val known: (DjSong) -> SongAnalysis?) {
    private val byId = songs.associateBy { it.id }
    /** All that Auto DJ may choose; the owner's own hand may choose any. Of twins the first in the order of their group; a word about one is about all. */
    private var wanted: List<DjSong> = run {
        val never = songs.filter { weight(it) == DjSongFix.Weight.NEVER }.map { twins.of(it.id) }.toSet()
        val one = twins.groups.flatMap { g -> g.filter { it.id in byId }.let { l -> l - setOfNotNull(l.firstOrNull { it.id !in hidden } ?: l.firstOrNull()) } }.map { it.id }.toSet()
        // A set is played as it was put together.
        if (lead == SongOrder.Lead.LISTED) songs.filter { weight(it) != DjSongFix.Weight.NEVER }.ifEmpty { songs }
        else songs.filter { it.id !in one && twins.of(it.id) !in never }.ifEmpty { songs.filter { it.id !in one } }
    }
    /** Wanted more often, as [TwinFinder.Which.of] gives them. */
    private val more = songs.filter { weight(it) == DjSongFix.Weight.MORE }.map { twins.of(it.id) }.toSet()
    private val hidden = hidden
    /** In a small library the rest is shorter: there is always a third to choose from. */
    private val rests = min(max(DjPast.SONGS, past.resting.size), wanted.size * 2 / 3)
    private val had = wanted.minOfOrNull { past.plays[twins.of(it.id)] ?: 0.0 } ?: 0.0
    /** A little luck for each song, another every time: or the same songs would always follow each other. */
    private val luck = HashMap<String, Double>()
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
        SongOrder.Song(s.id, s.artist, if (a != null && a.sure) a.grid!!.bpm else 0.0, a?.key ?: -1, a?.energy ?: 0, a?.drive?.toDouble() ?: 0.0, twins.of(s.id) in more)
    }

    /** More is known about a song now. */
    @Synchronized fun learned(s: DjSong) { facts.remove(s.id); asked.keys.removeAll { it.first == s.id || it.second == s.id } }

    @Synchronized fun started(s: DjSong) {
        if (now != null && now != s) last = now
        if (now != s) played += s.id
        now = s
        gone(s.id)
    }

    /** It, and the same recording in other files. */
    private fun gone(id: String) { if (lead == SongOrder.Lead.LISTED) left.remove(id) else left.removeAll { twins.same(it, id) } }

    /** What was played lately, here or before, by [TwinFinder.Which.of]. */
    private fun resting(): Set<String> = (past.resting + played.map(twins::of)).asReversed().asSequence().distinct().take(rests).toSet()

    @Synchronized fun failed(s: DjSong) {
        bad += s.id
        val waited = left.remove(s.id)
        if (last == s) last = null
        // Another file of the same recording may well play. Not one the owner has hidden.
        if (lead == SongOrder.Lead.LISTED || wanted.none { it.id == s.id }) return
        val other = twins.groups.firstOrNull { g -> g.any { it.id == s.id } }?.firstOrNull { it.id in byId && it.id !in bad && it.id !in hidden } ?: return
        wanted = wanted.map { if (it.id == s.id) byId.getValue(other.id) else it }
        if (waited) left += other.id
    }

    /** All that can be played, the best to go with [other] first; [query]: only those with it in the title or the artist. */
    @Synchronized fun picks(other: DjSong?, query: String): List<DjPick> {
        val to = other?.let(::facts)
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        val some = songs.filter { s -> s.id !in bad && (other == null || !twins.same(s.id, other.id)) && (words.isEmpty() || plain(s.title + " " + s.artist.orEmpty()).let { t -> words.all { it in t } }) }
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
    @Synchronized fun skip(s: DjSong) { gone(s.id) }

    /** Any song to begin with. */
    @Synchronized fun any(random: Random): DjSong? = wanted.filter { it.id !in bad }.let { l -> resting().let { r -> l.filter { twins.of(it.id) !in r } }.ifEmpty { l } }
        .shuffled(random).take(TRIES).minByOrNull { past.plays[twins.of(it.id)] ?: 0.0 }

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
            if (left.none { it !in bad }) wanted.forEach { if (it.id !in bad && it != now) left += it.id }
            before = played.mapNotNull { byId[it] }.map(::facts)
            by = lead
            if (by == SongOrder.Lead.LISTED) pool = left.mapNotNull { byId[it] }.let { l -> l.dropWhile { s -> now.let { it != null && twins.same(s.id, it.id) } }.ifEmpty { l } }.map(::facts)
            else {
                val rest = resting()
                // Those wanted more often need not wait until all others were heard, only until they have rested.
                if (songs.size > 2 * AGAIN) for (s in wanted) if ((twins.of(s.id) in more || liked.likes(s.id)) && s.id !in bad && twins.of(s.id) !in rest) left += s.id
                val all = left.mapNotNull { byId[it] }
                pool = all.filter { twins.of(it.id) !in rest }.ifEmpty { wanted.filter { it.id !in bad && it != now && twins.of(it.id) !in rest } }.ifEmpty { all }.map(::facts)
            }
            due = played.takeLast(EVERY).none { it in fresh }
        }
        val open = HashMap<String, SongAnalysis?>()
        fun all(id: String) = open.getOrPut(id) { byId[id]?.let(known)?.takeIf { it.sure } }
        val lean = liked.lean()
        val set = SetPlanner(by, liking = { a, b -> liked.of(a, b) + often(b.id) - if (due && b.id in fresh) FRESH else 0.0 }) { a, b ->
            (asked[a.id to b.id] ?: run {
                val x = all(a.id)
                val y = all(b.id)
                // The shape of the best mix, wherever the song playing is now.
                if (x == null || y == null) null else runCatching { TransitionPlanner(x, y, MixStyle.SMOOTH).plan(0.0) }.getOrNull()?.move?.also { asked[a.id to b.id] = it }
            })?.let { SetPlanner.worth(it, lean) }
        }
        return set.few(before, pool, count).mapNotNull { byId[it.id] }
    }

    /** What a song costs more for having been played more than others, and for this evening's luck. */
    private fun often(id: String): Double {
        val n = (past.plays[twins.of(id)] ?: 0.0) - had
        return min(OFTEN_MOST, OFTEN * n) * (if (twins.of(id) in more) 0.5 else 1.0) + LUCK * synchronized(luck) { luck.getOrPut(id) { random.nextDouble() } }
    }

    private companion object {
        /** Each time a song was played more than the one played least costs so much, up to a clash and a half. */
        const val OFTEN = 0.7
        const val OFTEN_MOST = 4.0
        const val LUCK = 0.8
        /** To begin with: the one played least of so many. */
        const val TRIES = 5
        /** In a library larger than twice this, a song wanted more often comes again before all others were heard. */
        const val AGAIN = 20
        /** A new song about every so many, and what it may cost more than another. */
        const val EVERY = 4
        const val FRESH = 1.0
    }
}

package net.prototux.aare.dj

import android.content.Context
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min
import kotlin.math.roundToInt
import net.prototux.aare.Settings

/** The mood of a set: how its energy goes. */
enum class DjProfile {
    /** Calm all through. */
    CHILL,
    /** In the middle all through. */
    STEADY,
    /** A short warm-up, and then high with small rests. */
    PARTY,
    /** From calm to wild. */
    BUILD_UP;

    /** For a set of [count] songs. */
    internal fun shape(count: Int) = SetPlanner.Shape(3.0, if (this == PARTY || this == BUILD_UP) 6 else SetPlanner.PEAKS) { n ->
        when (this) {
            CHILL -> if (n % 4 == 2) 0.3 else 0.15
            STEADY -> if (n % 4 == 2) 0.6 else 0.5
            PARTY -> if (n == 0) 0.5 else if (n == 1) 0.7 else if (n % 6 == 0) 0.65 else 0.9
            BUILD_UP -> 0.1 + 0.85 * n / (count - 1).coerceAtLeast(1)
        }
    }
}

/** How one song of a set goes into the next. Keys as in [Keys.name], -1 unknown; [move] FADE where a beat is missing. */
data class PlannedMix(val from: String, val to: String, val move: Move, val beats: Int, val keyFrom: Int, val keyTo: Int)

/** A set worked out: the songs in order, the changes between them (one fewer), and about how long it plays. */
data class DjPlan(val songs: List<DjSong>, val mixes: List<PlannedMix>, val seconds: Double)

/** A set saved. [songs] are [DjSong.id]s of [source]; play it with [Dj.start] or choose it as the source, by [playId]. */
data class DjSet(val id: String, val name: String, val source: String, val songs: List<String>, val seconds: Double) {
    val playId: String get() = DjSource.SET + id
}

/** The sets saved on this phone, a small file each. */
class DjSetStore(private val dir: File) {
    fun all(): List<DjSet> = dir.listFiles().orEmpty().filter { it.name.all(Char::isDigit) }.sortedByDescending { it.name.toLong() }.mapNotNull { get(it.name) }

    fun get(id: String): DjSet? = if (id.isEmpty() || !id.all(Char::isDigit)) null else runCatching {
        DataInputStream(File(dir, id).inputStream().buffered()).use { f ->
            require(f.readInt() == 1)
            DjSet(id, f.readUTF(), f.readUTF(), seconds = f.readDouble(), songs = List(f.readInt().also { require(it in 0..MOST) }) { f.readUTF() })
        }
    }.getOrNull()

    /** Null when it could not be kept. [id]: the set it replaces, or null for a new one. */
    fun put(name: String, source: String, songs: List<String>, seconds: Double, id: String? = null): DjSet? = runCatching {
        require(songs.size <= MOST && (id == null || id.isNotEmpty() && id.all(Char::isDigit)))
        dir.mkdirs()
        val set = DjSet(id ?: new(), name.take(200), source, songs, seconds)
        val part = File.createTempFile("new", null, dir)
        DataOutputStream(part.outputStream().buffered()).use { f ->
            f.writeInt(1); f.writeUTF(set.name); f.writeUTF(source); f.writeDouble(seconds); f.writeInt(songs.size); songs.forEach(f::writeUTF)
        }
        if (part.renameTo(File(dir, set.id))) set else null.also { part.delete() }
    }.getOrNull()

    fun delete(id: String) { if (id.isNotEmpty() && id.all(Char::isDigit)) File(dir, id).delete() }

    private fun new() = LAST.updateAndGet { maxOf(it + 1, System.currentTimeMillis()) }.toString()

    private companion object {
        const val MOST = 5000
        val LAST = AtomicLong()
    }
}

/** Sets made on the phone. All of it reads the storage and most of it takes seconds: not on the main thread. */
object DjSets {
    /**
     * Chooses songs of [source] for about [minutes]. [locked]: songs that must come at these places, counted from 0 (the first
     * song, too). [stop] is asked now and then; null when it said so, or when there is nothing to choose from.
     */
    fun plan(context: Context, source: String, profile: DjProfile, minutes: Int, locked: Map<Int, String> = emptyMap(), stop: () -> Boolean = { false }): DjPlan? =
        plan(PhoneSongs(context.applicationContext).songs(source), Dj.store(context), Settings(context).djStyle, profile, minutes, locked, stop)

    /** The same songs in the owner's own order: how each goes into the next now. */
    fun again(context: Context, songs: List<DjSong>, stop: () -> Boolean = { false }): DjPlan? = Maker(Dj.store(context), Settings(context).djStyle, stop).mixes(songs)

    fun all(context: Context): List<DjSet> = Dj.store(context).sets.all()
    /** [source]: where the songs come from; of a saved set, where its own came from. */
    fun save(context: Context, name: String, source: String, plan: DjPlan, id: String? = null): DjSet? = Dj.store(context).sets.run { put(name, get(source.removePrefix(DjSource.SET))?.takeIf { source.startsWith(DjSource.SET) }?.source ?: source, plan.songs.map { it.id }, plan.seconds, id) }

    /** The songs of a saved set that are still on the phone. */
    fun songs(context: Context, set: DjSet): List<DjSong> = PhoneSongs(context.applicationContext).songs(set.playId)

    /** Auto DJ plays all music again if this set was its source. */
    fun delete(context: Context, set: DjSet) {
        Dj.store(context).sets.delete(set.id)
        Settings(context).run { if (djSource == set.playId) djSource = DjSource.ALL }
    }

    internal fun plan(songs: List<DjSong>, store: AnalysisStore, style: MixStyle, profile: DjProfile, minutes: Int, locked: Map<Int, String>, stop: () -> Boolean = { false }): DjPlan? {
        val maker = Maker(store, style, stop)
        val keep = locked.values.toSet()
        val twins = store.twins.which(songs)
        // One file of each recording: the one kept by hand, or the one that Auto DJ plays.
        val kept = keep.map(twins::of).toSet()
        val head = twins.groups.associate { g -> twins.of(g[0].id) to g[0].id }
        val some = songs.filter { s -> !store.isBad(s.id) && (s.id in keep || twins.of(s.id) !in kept && head.getOrDefault(twins.of(s.id), s.id) == s.id && store.fixes.get(s.id).weight != DjSongFix.Weight.NEVER) }
        if (some.isEmpty()) return null
        val past = DjPast.of(store.history.recent(), twins::of)
        val byId = some.associateBy { it.id }
        val facts = some.map(maker::facts)
        val want = 60.0 * minutes
        val least = (locked.filterValues { it in byId }.keys.maxOrNull() ?: 0) + 1
        fun fit(n: Int) = n.coerceAtLeast(least).coerceIn(1, some.size)
        fun set(count: Int): DjPlan? {
            val planner = SetPlanner(shape = profile.shape(count), liking = { a, b -> maker.taste.of(a, b) + min(1.5, 0.3 * (past.plays[twins.of(b.id)] ?: 0.0)) }, blends = maker::blends)
            val order = runCatching { planner.plan(emptyList(), facts, count, locked) }.getOrElse { if (it is Stopped) return null else throw it }
            return maker.mixes(order.map { byId.getValue(it.id) })
        }
        // A song is mostly left before its end: first a guess of how many are needed, and then once more by how it came out.
        val usual = facts.mapNotNull { maker.length(it.id) }.ifEmpty { listOf(240.0) }.average()
        val count = fit((want / (0.8 * usual)).roundToInt())
        val first = set(count) ?: return null
        val again = fit((want / (first.seconds / first.songs.size)).roundToInt())
        if (again == count) return first
        val second = set(again) ?: return null
        return if (kotlin.math.abs(second.seconds - want) < kotlin.math.abs(first.seconds - want)) second else first
    }

    private class Stopped : RuntimeException()

    private class Maker(private val store: AnalysisStore, private val style: MixStyle, private val stop: () -> Boolean) {
        val taste = store.history.taste()
        private val lean = taste.lean()
        private val open = HashMap<String, SongAnalysis?>()
        private val asked = HashMap<Pair<String, String>, Double?>()
        private val lengths = HashMap<String, Double>()

        fun length(id: String): Double? = lengths[id]

        fun facts(s: DjSong): SongOrder.Song {
            val a = store.get(s.id)
            (a?.duration ?: s.seconds.takeIf { it > 0 })?.let { lengths[s.id] = it }
            return SongOrder.Song(s.id, s.artist, if (a != null && a.sure) a.grid!!.bpm else 0.0, a?.key ?: -1, a?.energy ?: 0, a?.drive?.toDouble() ?: 0.0, store.fixes.get(s.id).weight == DjSongFix.Weight.MORE)
        }

        private fun of(id: String) = open.getOrPut(id) { store.get(id) }

        /** The whole song is there to choose a place in. */
        private fun way(from: String, to: String, style: MixStyle, last: Move?, row: Int = 1): Transition? {
            if (stop()) throw Stopped()
            val a = of(from)?.takeIf { it.sure } ?: return null
            val b = of(to)?.takeIf { it.sure } ?: return null
            return runCatching { TransitionPlanner(a, b, style, lean).plan(0.0, last = last, row = row) }.getOrNull()
        }

        fun blends(a: SongOrder.Song, b: SongOrder.Song): Double? = asked.getOrPut(a.id to b.id) { way(a.id, b.id, MixStyle.SMOOTH, null)?.let { SetPlanner.worth(it.move, lean) } }

        /** Null when stopped. */
        fun mixes(songs: List<DjSong>): DjPlan? = try {
            var last: Move? = null
            var row = 1
            var seconds = 0.0
            // Where the song now looked at was come into, in its own seconds.
            var since = songs.firstOrNull()?.let { of(it.id)?.start } ?: 0.0
            val mixes = songs.zipWithNext { x, y ->
                val a = of(x.id)
                val b = of(y.id)
                val t = way(x.id, y.id, style, last, row)
                row = if (t?.move == last) row + 1 else 1
                last = t?.move
                seconds += ((t?.let { a!!.grid!!.timeAt(it.beatA) } ?: a?.end ?: x.seconds) - since).coerceAtLeast(0.0)
                since = t?.let { b!!.grid!!.timeAt(it.beatB) } ?: b?.start ?: 0.0
                PlannedMix(x.id, y.id, t?.move ?: Move.FADE, t?.beats ?: 0, a?.key ?: -1, b?.key ?: -1)
            }
            songs.lastOrNull()?.let { seconds += ((of(it.id)?.end ?: it.seconds) - since).coerceAtLeast(0.0) }
            DjPlan(songs, mixes, seconds)
        } catch (_: Stopped) {
            null
        }
    }
}

package net.prototux.aare.dj

import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/** At what sort of place a mix hands over. */
enum class Spot { DROP, PHRASE, OUTRO, BAR }

/**
 * One thing the owner said of a mix or a song, or a hint of it: [traits] is what it was like (see [Traits]), [weight]
 * how much it counts, [key] what it is about; of the same key the last word counts. [from] and [to]: that very change.
 */
internal data class Thumb(val key: String, val time: Long, val up: Boolean, val weight: Double, val traits: Map<String, Double>, val from: String? = null, val to: String? = null,
    /** The mix was badly made: that says nothing of the songs, nor of their artists. */
    val bad: Boolean = false) {
    val aboutMix get() = key.startsWith(MIX)
    val aboutSong get() = key.startsWith(SONG)

    companion object {
        const val MIX = "mix:"
        const val SONG = "song:"
        /** "Not this one", said of a change from one song to another. */
        const val PAIR = "pair:"
        /** Nothing was said, only done: a song skipped, a mix cut short, another song chosen. */
        const val HINT = "hint:"
    }
}

/** What a mix is like, in numbers from 0 to 1 with names. No title and no artist: songs are ids, artists a number. */
internal object Traits {
    /** In every mix: how readily the owner gives a thumb up at all, which says nothing about any one kind. */
    const val ANY = "any"
    const val GAP = "gap"
    const val KEYS = "keys"
    const val UP = "up"
    const val DOWN = "down"
    const val VOICES = "voices"
    /** 0..1: how likely it was off the beat. Also tells what was made by the exact finder: before that, nobody knew. */
    const val DOUBT = "doubt"
    fun move(m: Move) = "move:$m"
    fun spot(s: Spot) = "at:$s"
    fun song(id: String) = "song:$id"

    /** Null where the length belongs to the move itself. */
    fun length(m: Move, beats: Int): String? =
        if (m == Move.CUT || m == Move.FADE || m == Move.ECHO_OUT) null else if (beats <= 16) SHORT else if (beats <= 40) MIDDLE else LONG
    const val SHORT = "len:short"
    const val MIDDLE = "len:middle"
    const val LONG = "len:long"

    fun gap(from: Double, to: Double): Double = if (from <= 0 || to <= 0) 0.0 else min(1.0, abs(from * BeatGrid.beatsPerBeat(to, from) / to - 1) / Deck.MAX_CHANGE)
    fun keys(from: Int, to: Int): Double = min(3.0, Keys.distance(from, to)) / 3

    fun of(move: Move, beats: Int, t: Transition? = null, a: SongAnalysis? = null, b: SongAnalysis? = null, next: DjSong? = null, names: DjNames? = null): Map<String, Double> = buildMap {
        put(ANY, 1.0)
        put(move(move), 1.0)
        if (t != null) put(DOUBT, t.doubt)
        length(move, beats)?.let { put(it, 1.0) }
        // A drop swap is always at a drop: it need not be said twice.
        if (t != null && t.spot != Spot.DROP) put(spot(t.spot), 1.0)
        if (t != null && t.voices > 0.05) put(VOICES, t.voices)
        if (a != null && b != null) {
            if (a.sure && b.sure) put(GAP, gap(a.grid!!.bpm, b.grid!!.bpm))
            put(KEYS, keys(a.key, b.key))
            put(UP, ((b.energy - a.energy) / 5.0).coerceIn(0.0, 1.0))
            put(DOWN, ((a.energy - b.energy) / 5.0).coerceIn(0.0, 1.0))
        }
        // A mix is a little about the song it brings, too.
        if (next != null) { put(song(next.id), 0.3); names?.artist(next.artist)?.let { put(it, 0.2) } }
    }
}

/**
 * Other names for artists and songs in the files here. They are mixed with a number drawn once for this install ([file]),
 * so that nobody can find them by trying names.
 */
internal class DjNames(private val file: File) {
    private val salt: String by lazy {
        synchronized(LOCK) {
            runCatching { file.takeIf { it.isFile }?.readText()?.takeIf { it.length == 32 } }.getOrNull()
                ?: ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }.also { s -> runCatching { file.parentFile?.mkdirs(); file.writeText(s) } }
        }
    }
    private val artists = ConcurrentHashMap<String, String>()

    fun artist(name: String?): String? = name?.trim()?.lowercase()?.ifEmpty { null }?.let { n -> artists.getOrPut(n) { "artist:" + hash("artist", n) } }

    /** A file that was changed, its tags for one, has another id. It is still the same song by its place on the phone, or by its title and length where both are known. */
    fun of(s: DjSong): List<String> = listOfNotNull(s.id, "u" + hash("uri", s.uri.toString()),
        if (s.title.isBlank() || s.seconds <= 0) null else "t" + hash("title", s.title.trim().lowercase() + "|" + s.seconds.toInt()))

    private fun hash(kind: String, x: String) = MessageDigest.getInstance("SHA-256").digest("$salt|$kind|$x".toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    private companion object { val LOCK = Any() }
}

/** What the owner said, in one small file of nameless ids that stays on this phone. */
internal class DjThumbs(private val file: File) {
    fun all(): List<Thumb> = runCatching { if (file.isFile) file.readLines() else emptyList() }.getOrDefault(emptyList()).mapNotNull(::parse)

    fun put(t: Thumb) = write(all().filter { it.key != t.key } + t)
    fun remove(key: String) { val l = all(); if (l.any { it.key == key }) write(l.filter { it.key != key }) }
    fun clear() { file.delete() }

    private fun write(l: List<Thumb>) {
        // What was said of songs stays longest; of the rest, the last ones.
        val (lasting, passing) = l.partition { it.aboutSong || it.key.startsWith(Thumb.PAIR) }
        val keep = (lasting.takeLast(LASTING) + passing.takeLast(PASSING)).sortedBy { it.time }
        runCatching {
            file.parentFile?.mkdirs()
            val part = File.createTempFile("new", null, file.parentFile)
            part.writeText(keep.joinToString("") { t -> "${t.key} ${t.time} ${if (t.up) 1 else 0} ${t.weight} ${t.from ?: "-"} ${t.to ?: "-"} ${write(t.traits)}${if (t.bad) " bad" else ""}\n" })
            if (!part.renameTo(file)) part.delete()
        }
    }

    private fun parse(line: String): Thumb? = runCatching {
        line.split(' ').let { Thumb(it[0], it[1].toLong(), it[2] == "1", it[3].toDouble(), traits(it[6]), it[4].takeIf { s -> s != "-" }, it[5].takeIf { s -> s != "-" }, it.getOrNull(7) == "bad") }
    }.getOrNull()

    companion object {
        private const val LASTING = 3000
        private const val PASSING = 600
        fun write(t: Map<String, Double>) = if (t.isEmpty()) "-" else t.entries.joinToString(",") { "${it.key}=${Math.round(it.value * 1000) / 1000.0}" }
        fun traits(s: String): Map<String, Double> = if (s == "-") emptyMap() else s.split(',').associate { it.substringBefore('=') to it.substringAfter('=').toDouble() }
    }
}

/** How much more or less one way to mix costs, by the owner's thumbs; for [TransitionPlanner]. */
class Lean internal constructor(private val of: Map<String, Double>, private val bad: List<Bad> = emptyList()) {
    /** A mix that was badly made, between songs so far apart in speed and key ([Traits.gap], [Traits.keys]). */
    internal class Bad(val move: Move, val gap: Double, val keys: Double, val weight: Double)

    /** More for what was badly made between two songs like these; only ever a cost, so that any other way comes first. */
    fun bad(move: Move, gap: Double, keys: Double): Double =
        min(DjTaste.MOST_BAD, bad.sumOf { b -> if (b.move != move) 0.0 else DjTaste.MOST * b.weight * exp(-((gap - b.gap) / 0.25).pow(2) - ((keys - b.keys) / 0.35).pow(2)) })

    /** Never more than [DjTaste.MOST] either way: less than between a good and a poor place, so that a liking never leads into a clash. */
    fun cost(move: Move, beats: Int, spot: Spot): Double {
        if (of.isEmpty()) return 0.0
        var c = get(Traits.move(move))
        Traits.length(move, beats)?.let { c += get(it) }
        if (spot != Spot.DROP) c += get(Traits.spot(spot))
        return c.coerceIn(-DjTaste.MOST, DjTaste.MOST)
    }

    /** Two voices at once can only be liked less than usual, never more. */
    fun voices(share: Double): Double = share * get(Traits.VOICES).coerceIn(0.0, DjTaste.MOST)

    /** More so where the owner did not like what may have been off the beat. */
    fun doubt(how: Double): Double = how * (0.5 + get(Traits.DOUBT).coerceIn(0.0, 1.5))

    /** Of the kind of move alone. */
    fun move(m: Move): Double = get(Traits.move(m)).coerceIn(-DjTaste.MOST, DjTaste.MOST)

    /** The least [cost] may come to for a move, whatever its length and place. */
    fun least(m: Move): Double = if (of.isEmpty()) 0.0 else -DjTaste.MOST

    private fun get(trait: String) = of[trait] ?: 0.0

    companion object { val NONE = Lean(emptyMap()) }
}

/**
 * What the owner's thumbs mean for the next choices. For each trait of a mix there is one number, how much it adds to
 * the chance of a thumb up, and how sure that is: a logistic regression with a prior of "no opinion", worked out anew
 * from what was said whenever it is needed. So a thumb taken back leaves no trace, and what was said long ago
 * counts less and less. Everything is on this phone.
 */
class DjTaste private constructor(private val pairs: Map<Pair<String, String>, Double>, private val means: Map<String, Double>, private val doubts: Map<String, Double>,
    private val seen: Map<String, Int>, private val thumbs: Int, private val rated: Map<String, Boolean>, private val names: DjNames? = null,
    private val bad: List<Lean.Bad> = emptyList(), private val badMixes: Int = 0) {
    /** What going from one song to the other costs more, or less, by what was said of just that. */
    fun of(from: String, to: String): Double = pairs[from to to] ?: 0.0

    /** For [SetPlanner]: the same, with what was said of the song, its artist, and of changes like it. */
    fun of(a: SongOrder.Song, b: SongOrder.Song): Double {
        if (means.isEmpty() && pairs.isEmpty()) return 0.0
        val like = (get(Traits.GAP) * Traits.gap(a.bpm, b.bpm) + get(Traits.KEYS) * Traits.keys(a.key, b.key) +
            get(Traits.UP) * ((b.energy - a.energy) / 5.0).coerceIn(0.0, 1.0) + get(Traits.DOWN) * ((a.energy - b.energy) / 5.0).coerceIn(0.0, 1.0))
        return of(a.id, b.id) + song(b.id, b.artist) + (-0.5 * like).coerceIn(-0.3, 0.8)
    }

    /** What a song costs more, or less: at most about a clash. */
    fun song(id: String, artist: String?): Double {
        val s = get(Traits.song(id))
        val own = if (s > 0) (-1.6 * s).coerceAtLeast(-1.2) else (-2.6 * s).coerceAtMost(2.8)
        return own + (-0.6 * (names?.artist(artist)?.let(::get) ?: 0.0)).coerceIn(-0.4, 0.4)
    }

    /** The owner wants it more often: it need not wait until all others were heard. */
    fun likes(id: String): Boolean = rated[id] == true

    /** For [TransitionPlanner]. With [tries], it now and then leans another way where little is known yet, to find out. */
    fun lean(tries: Random? = null): Lean {
        if (tries == null) return if (means.isEmpty()) Lean.NONE else Lean(means.filterKeys(::ofMixes).mapValues { -SCALE * it.value }, bad)
        return Lean((KINDS + means.keys.filter(::ofMixes)).associateWith { k -> -SCALE * (get(k) + EXPLORE * (doubts[k] ?: prior(k)) * tries.normal()) }, bad)
    }

    /** In plain sight, for the phone's page. */
    fun learned(): DjLearned {
        val all = Habit.entries.mapNotNull { h -> val m = get(h.trait); if ((seen[h.trait] ?: 0) < SEEN || abs(m) < SURE) null else Learnt(h, (abs(m) / 1.5).coerceAtMost(1.0).toFloat()) to (m > 0) }
        return DjLearned(thumbs, all.filter { it.second }.map { it.first }.sortedByDescending { it.strength }, all.filter { !it.second }.map { it.first }.sortedByDescending { it.strength },
            rated.count { it.value }, rated.count { !it.value }, badMixes)
    }

    private fun get(trait: String) = means[trait] ?: 0.0

    companion object {
        val NONE = DjTaste(emptyMap(), emptyMap(), emptyMap(), emptyMap(), 0, emptyMap())
        /** A change with a thumb down is made only when little else is left; one with a thumb up is a little likelier. */
        private const val DOWN = 6.0
        private const val UP = -1.0
        /** The most a way to mix can win or lose: less than between a good and a poor place for it. */
        const val MOST = 0.6
        /** The most that what was badly made between songs like these adds to that. */
        const val MOST_BAD = 1.2
        private const val SCALE = 0.4
        /** How far it strays from what it knows, to try things: a third of what it is unsure of. */
        private const val EXPLORE = 0.35
        /** What is told as learned was in this many thumbs, and is at least so clear. */
        private const val SEEN = 2
        private const val SURE = 0.2
        private const val DAY = 24.0 * 60 * 60_000
        private val KINDS = Move.entries.map(Traits::move) + listOf(Traits.SHORT, Traits.MIDDLE, Traits.LONG) + Spot.entries.filter { it != Spot.DROP }.map(Traits::spot)
        private fun ofMixes(trait: String) = !trait.startsWith("song:") && !trait.startsWith("artist:")
        private fun Random.normal(): Double = sqrt(-2 * kotlin.math.ln(1 - nextDouble())) * kotlin.math.cos(2 * Math.PI * nextDouble())

        /** How far from "no opinion" a trait may well be. */
        private fun prior(trait: String) = when {
            trait == Traits.ANY -> 0.7
            // How long a mix may be is told quickly.
            trait == Traits.SHORT || trait == Traits.MIDDLE || trait == Traits.LONG -> 2.0
            trait == Traits.DOUBT -> 2.0
            trait.startsWith("song:") -> 1.5
            trait.startsWith("artist:") -> 0.7
            else -> 1.0
        }

        /**
         * A thumb down for a mix that was likely off the beat says that it was done badly, not that such mixes are not
         * liked: it counts against doubtful ones, and against the two songs. Nothing was known of that before the finder
         * was exact, when one beat in three was wrong; what turns on a beat gets the benefit of it.
         */
        private fun fair(t: Thumb): Thumb {
            if (t.up || !t.aboutMix) return t
            val doubt = t.traits[Traits.DOUBT] ?: if (EXACT.any { t.traits.containsKey(it) }) 0.8 else 0.4
            // Said outright that it was badly made: the beats are less to be trusted than thought, the move has its share, the songs none.
            if (t.bad) return t.copy(traits = t.traits.filterKeys(::ofMixes).mapValues { (k, x) -> if (k.startsWith("move:") || k.startsWith("at:")) x * maxOf(0.5, 1 - doubt) else x } + (Traits.DOUBT to maxOf(0.5, doubt)))
            return t.copy(traits = t.traits.mapValues { (k, x) -> if (k.startsWith("move:") || k.startsWith("at:")) x * (1 - doubt) else x } + (Traits.DOUBT to doubt))
        }
        private val EXACT = listOf(Move.DROP, Move.BASS_SWAP, Move.LONG, Move.CUT).map(Traits::move)

        internal fun of(said: List<Thumb>, now: Long = System.currentTimeMillis(), called: DjNames? = null): DjTaste {
            if (said.isEmpty()) return NONE
            val pairs = said.filter { it.from != null && it.to != null && !it.key.startsWith(Thumb.HINT) }.sortedBy { it.time }.associate { (it.from!! to it.to!!) to if (it.up) UP else DOWN }
            val use = said.filter { it.traits.isNotEmpty() }.map(::fair)
            val names = use.flatMap { it.traits.keys }.distinct()
            val index = names.withIndex().associate { it.value to it.index }
            // Half as much after four months; what was said of a song lasts three times as long.
            val weight = DoubleArray(use.size) { i -> use[i].let { it.weight * 0.5.pow((now - it.time).coerceAtLeast(0) / DAY / if (it.aboutSong) 360 else 120) } }
            val by = Array(names.size) { ArrayList<Pair<Int, Double>>() }
            use.forEachIndexed { i, t -> t.traits.forEach { (k, x) -> by[index.getValue(k)] += i to x } }
            val m = DoubleArray(names.size)
            val curve = DoubleArray(names.size)
            val sum = DoubleArray(use.size)
            // The likeliest numbers, one after the other until they stand still.
            for (round in 0 until 60) {
                var moved = 0.0
                for (j in names.indices) {
                    val p = 1 / prior(names[j]).pow(2)
                    var g = -m[j] * p
                    var h = p
                    for ((i, x) in by[j]) { val q = 1 / (1 + exp(-sum[i])); g += weight[i] * x * ((if (use[i].up) 1.0 else 0.0) - q); h += weight[i] * x * x * q * (1 - q) }
                    val step = (g / h).coerceIn(-1.0, 1.0)
                    m[j] += step
                    curve[j] = h
                    for ((i, x) in by[j]) sum[i] += step * x
                    moved = maxOf(moved, abs(step))
                }
                if (moved < 1e-4) break
            }
            val bad = use.withIndex().filter { it.value.bad }.mapNotNull { (i, t) ->
                val move = Move.entries.firstOrNull { t.traits.containsKey(Traits.move(it)) }
                val gap = t.traits[Traits.GAP]
                val keys = t.traits[Traits.KEYS]
                if (move == null || gap == null || keys == null) null else Lean.Bad(move, gap, keys, weight[i])
            }
            val told = use.filter { !it.key.startsWith(Thumb.HINT) }
            return DjTaste(pairs, names.withIndex().associate { it.value to m[it.index] }, names.withIndex().associate { it.value to 1 / sqrt(curve[it.index]) },
                told.flatMap { t -> t.traits.filterValues { it >= 0.3 }.keys }.groupingBy { it }.eachCount(),
                told.size, said.filter { it.aboutSong }.associate { it.key.removePrefix(Thumb.SONG) to it.up }, called, bad, told.count { it.bad })
        }
    }
}

/** What can be liked or not about mixes, each to be said in a few plain words. */
enum class Habit(internal val trait: String) {
    DROP_SWAP(Traits.move(Move.DROP)), BASS_SWAP(Traits.move(Move.BASS_SWAP)), FILTER_BLEND(Traits.move(Move.FILTER)), LONG_BLEND(Traits.move(Move.LONG)),
    ECHO_OUT(Traits.move(Move.ECHO_OUT)), QUICK_CUT(Traits.move(Move.CUT)), FADE(Traits.move(Move.FADE)),
    SHORT_MIXES(Traits.SHORT), MIDDLE_MIXES(Traits.MIDDLE), LONG_MIXES(Traits.LONG),
    AT_PHRASE(Traits.spot(Spot.PHRASE)), AT_OUTRO(Traits.spot(Spot.OUTRO)), AT_BAR(Traits.spot(Spot.BAR)),
    SPEED_JUMPS(Traits.GAP), FAR_KEYS(Traits.KEYS), MORE_ENERGY(Traits.UP), LESS_ENERGY(Traits.DOWN), TWO_VOICES(Traits.VOICES),
}

/** [strength]: 0..1. */
data class Learnt(val habit: Habit, val strength: Float)

/** What Auto DJ has learned from [thumbs] thumbs: the strongest first. [moreOften] and [lessOften]: songs with a thumb.
 * [badMixes]: how many of the thumbs said that a mix was badly made, which is not about its songs. */
data class DjLearned(val thumbs: Int, val likes: List<Learnt>, val dislikes: List<Learnt>, val moreOften: Int, val lessOften: Int, val badMixes: Int = 0)

/**
 * The songs that were on the phone when this was first asked, by nameless ids: they are not new, whether played or not.
 * Any other song came later.
 */
internal class DjLibraryThen(private val file: File, private val names: DjNames) {
    /** Settles what is not new: at first the whole [library]; later so many songs at once that "new" would say nothing of them. [some]: those looked at now. */
    fun settle(some: List<DjSong>, library: () -> List<DjSong>) {
        if (file.isFile) {
            val came = added(some)
            if (came.size <= MANY) return
            val all = library() + some
            if (added(all).size * 4 > all.distinctBy { it.id }.size) add(added(all).let { a -> all.filter { it.id in a } })
        } else add(library() + some)
    }

    /** Those of [songs] that came later; none while nothing is settled. */
    fun added(songs: List<DjSong>): Set<String> {
        val then = synchronized(LOCK) { if (file.isFile) runCatching { file.readLines().toHashSet() }.getOrNull() else null } ?: return emptySet()
        return songs.filter { s -> names.of(s).none { it in then } }.map { it.id }.toSet()
    }

    private fun add(songs: List<DjSong>) { synchronized(LOCK) { runCatching { file.parentFile?.mkdirs(); file.appendText(songs.flatMap(names::of).distinct().joinToString("") { "$it\n" }) } } }

    private companion object {
        val LOCK = Any()
        /** Up to so many songs at once are simply new. */
        const val MANY = 50
    }
}

/** Which songs Auto DJ has ever played, by nameless ids. */
internal class DjHeard(private val file: File, private val names: DjNames, private val history: () -> List<DjMix>) {
    fun all(): Set<String> = synchronized(LOCK) {
        if (file.isFile) runCatching { file.readLines().toHashSet() }.getOrDefault(emptySet()) else history().flatMap { listOf(it.from, it.to) }.toHashSet()
    }

    /** Those of [songs] it never played. */
    fun without(songs: List<DjSong>): List<DjSong> = all().let { had -> songs.filter { s -> names.of(s).none { it in had } } }

    /** Remembers [s]; true when this is its first time. */
    fun first(s: DjSong): Boolean = synchronized(LOCK) {
        val had = all()
        if (!file.isFile) runCatching { file.parentFile?.mkdirs(); file.writeText(had.joinToString("") { "$it\n" }) }
        val by = names.of(s)
        val more = by - had
        if (more.isNotEmpty()) runCatching { file.appendText(more.joinToString("") { "$it\n" }) }
        more.size == by.size
    }

    private companion object { val LOCK = Any() }
}

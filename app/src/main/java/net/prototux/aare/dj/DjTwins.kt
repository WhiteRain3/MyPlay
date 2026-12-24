package net.prototux.aare.dj

import android.content.Context
import java.io.File
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Several files with the same recording in them. [songs]: the one that is played comes first. [only]: the owner said to
 * use just that one, and the others are hidden from Auto DJ (never deleted).
 */
data class DjTwinGroup(val songs: List<DjSong>, val only: String? = null) {
    val hidden: List<DjSong> get() = if (only == null) emptyList() else songs.filter { it.id != only }
}

/** For the phone's page. All of it reads the storage: not on the main thread. */
object DjTwins {
    fun groups(context: Context, songs: List<DjSong> = Dj.library(context.applicationContext)): List<DjTwinGroup> = Dj.store(context).twins.groups(songs)
    /** Auto DJ uses just [song] of [group]; the other files stay on the phone. */
    fun useOnly(context: Context, group: DjTwinGroup, song: DjSong) = Dj.store(context).twins.useOnly(group.songs.map { it.id }, song.id)
    /** All files of [group] are back in the lists; still only one of them is played. */
    fun useAll(context: Context, group: DjTwinGroup) = Dj.store(context).twins.useOnly(group.songs.map { it.id }, null)
}

/** Which songs are one and the same, told by what was heard in them, and by their names where one was not listened to yet. */
internal class TwinFinder(private val store: AnalysisStore, private val file: File) {
    /** What of each song [Which.of] maps to: the id all files of one recording go by. A song alone goes by its own. */
    class Which(private val head: Map<String, String>, val groups: List<List<DjSong>>) {
        fun of(id: String) = head[id] ?: id
        fun same(a: String, b: String) = of(a) == of(b)
        companion object { val NONE = Which(emptyMap(), emptyList()) }
    }

    fun hidden(): Set<String> = synchronized(LOCK) { runCatching { if (file.isFile) file.readLines().toHashSet() else emptySet<String>() }.getOrDefault(emptySet()) }

    fun useOnly(group: List<String>, id: String?) {
        synchronized(LOCK) {
            val all = hidden() - group.toSet() + if (id == null) emptyList() else group - id
            runCatching {
                file.parentFile?.mkdirs()
                val part = File.createTempFile("new", null, file.parentFile)
                part.writeText(all.joinToString("") { "$it\n" })
                if (!part.renameTo(file)) part.delete()
            }
        }
    }

    fun groups(songs: List<DjSong>): List<DjTwinGroup> {
        val hidden = hidden()
        return which(songs).groups.map { g ->
            val shown = g.filter { it.id !in hidden }
            DjTwinGroup(g, if (shown.size == 1) shown[0].id else null)
        }
    }

    /** Sorts [all] into recordings. Reads a few facts of every song, and the drawing of those that may be the same. */
    fun which(all: List<DjSong>): Which {
        val hidden = hidden()
        class One(val at: Int, val song: DjSong) {
            val facts = known(song.id).facts
            val seconds = facts?.duration ?: song.seconds
            val name = plainName(song)
        }
        val ones = all.distinctBy { it.id }.mapIndexed { i, s -> One(i, s) }
        tidy(all)
        val to = IntArray(ones.size) { it }
        fun root(i: Int): Int { var r = i; while (to[r] != r) r = to[r]; return r }
        val sorted = ones.filter { it.seconds > 0 }.sortedBy { it.seconds }
        for ((i, x) in sorted.withIndex()) for (j in i + 1 until sorted.size) {
            val y = sorted[j]
            if (y.seconds - x.seconds > LENGTH) break
            if (root(x.at) == root(y.at)) continue
            val named = x.name != null && x.name == y.name
            val same = if (x.facts == null || y.facts == null) named
                else if (!named && !close(x.facts, y.facts)) false
                else alike(x.song.id, y.song.id) >= if (named) NAMED else UNNAMED
            if (same) to[root(y.at)] = root(x.at)
        }
        val said = store.history.ratedSongs()
        val groups = ones.groupBy { root(it.at) }.values.filter { it.size > 1 }.map { g ->
            // The one that is played: what the owner chose or spoke of, then the one known best, then the best file.
            g.map { it.song }.sortedWith(compareBy({ it.id in hidden }, { store.isBad(it.id) }, { store.fixes.get(it.id) == DjFixes.NONE }, { it.id !in said }, { !store.full(it.id) }, { !store.has(it.id) },
                { -(it.stamp.substringAfter('/').toLongOrNull() ?: 0) }, { it.id }))
        }
        return Which(groups.flatMap { g -> g.map { it.id to g[0].id } }.toMap(), groups)
    }

    private fun close(a: DjFacts, b: DjFacts): Boolean {
        val x = a.bpm
        val y = b.bpm
        return (if (x == null || y == null) x == y else abs(x / y / Math.rint(x / y).coerceAtLeast(0.5) - 1) < 0.005) && Keys.distance(a.key, b.key) <= 1
    }

    /** How alike two songs run, loud and quiet, in all their sound and in the bass: 1 is the same. Up to two seconds of silence more or less at the start don't count. */
    private fun alike(a: String, b: String): Double = LIKE.getOrPut(minOf(a, b) + maxOf(a, b)) {
        val x = known(a).curve ?: return 0.0
        val y = known(b).curve ?: return 0.0
        (-8..8).maxOf { shift -> min(like(x[0], y[0], shift), like(x[1], y[1], shift)) }
    }

    /** What was read of a song once is kept until its file changes: this is asked for whenever Auto DJ, a check or a set begins. */
    private inner class Known(id: String, val stamp: Long) {
        val facts = store.facts(id)
        val curve by lazy { curve(id) }
    }
    private fun known(id: String): Known {
        val stamp = store.stamp(id)
        val key = store.name + "/" + id
        return KNOWN[key]?.takeIf { it.stamp == stamp } as Known? ?: Known(id, stamp).also { KNOWN[key] = it }
    }

    /** Files that were changed or are gone have left something behind. Not at each call: some ask for a part of the library only. */
    private fun tidy(all: List<DjSong>) {
        if (KNOWN.size <= 2 * all.size + SPARE) return
        val here = all.map { store.name + "/" + it.id }.toSet()
        KNOWN.keys.retainAll(here)
        LIKE.clear()
    }

    /** The drawing by quarters of a second. */
    private fun curve(id: String): Array<FloatArray>? {
        val w = store.wave(id) ?: return null
        val step = SongAnalysis.WAVE_RATE / 4
        return Array(2) { v -> FloatArray(w.size / 2 / step) { i -> var s = 0f; for (k in 0 until step) s += (w[2 * (i * step + k) + v].toInt() and 255); sqrt(s) } }
    }

    private fun like(x: FloatArray, y: FloatArray, shift: Int): Double {
        val a = max(0, -shift)
        val b = min(x.size, y.size - shift)
        if (b - a < 40) return 0.0
        var mx = 0.0; var my = 0.0
        for (i in a until b) { mx += x[i]; my += y[i + shift] }
        mx /= b - a; my /= b - a
        var p = 0.0; var xx = 1e-9; var yy = 1e-9
        for (i in a until b) { val u = x[i] - mx; val v = y[i + shift] - my; p += u * v; xx += u * u; yy += v * v }
        return p / sqrt(xx * yy)
    }

    companion object {
        private val LOCK = Any()
        private val LIKE = ConcurrentHashMap<String, Double>()
        private val KNOWN = ConcurrentHashMap<String, TwinFinder.Known>()
        /** So many more than twice the songs are kept. */
        internal const val SPARE = 200
        internal val kept get() = KNOWN.size
        /** Seconds two files of one recording may differ in length. */
        private const val LENGTH = 2.0
        /** How alike they must run, with the same name and without. */
        private const val NAMED = 0.93
        private const val UNNAMED = 0.98

        /** A title and artist without what files add to them: track numbers, "(1)", "(Remastered 2011)", "feat. ...". Null when nothing is left. */
        internal fun plainName(s: DjSong): String? {
            fun plain(x: String) = Normalizer.normalize(x.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            var t = plain(s.title)
            t = t.replace(Regex("\\.(mp3|m4a|flac|ogg|opus|wav|aac)$"), "")
            t = t.replace(Regex("[(\\[][^)\\]]*(remaster|official|lyric|audio|video|explicit|album version|feat|ft\\.)[^)\\]]*[)\\]]"), " ")
            t = t.replace(Regex("\\s-\\s[^-]*remaster[^-]*$"), " ").replace(Regex("\\s(feat\\.?|ft\\.?|featuring)\\s.*$"), " ")
            t = t.replace(Regex("[(\\[]\\d{1,2}[)\\]]\\s*$"), " ").replace(Regex("^\\s*\\d{1,3}\\s*[.\\-_)]+\\s*(?=\\D)"), "")
            val a = plain(s.artist.orEmpty()).replace(Regex("\\s(feat\\.?|ft\\.?|featuring)\\s.*$"), "").split(Regex("[,;&]| x ")).first()
            fun letters(x: String) = x.replace(Regex("[^\\p{L}\\p{N}]+"), "")
            val title = letters(t)
            return if (title.isEmpty()) null else letters(a) + "|" + title
        }
    }
}

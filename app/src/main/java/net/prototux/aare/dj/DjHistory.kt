package net.prototux.aare.dj

import android.content.Context
import java.io.File
import kotlin.math.max

/** One change from a song to the next, as it was made. [from] and [to] are [DjSong.id]s. */
data class DjMix(val id: Long, val time: Long, val from: String, val to: String, val move: Move, val beats: Int, val rating: Rating = Rating.NONE) {
    enum class Rating { UP, DOWN, NONE }
}

/**
 * The last [KEEP] mixes with the owner's thumbs, in one small file of nameless ids. It stays on this phone.
 * Several of these may be open on the same file; any thread, but it reads the storage.
 */
class DjHistory(private val file: File) {
    /** The newest first. */
    fun recent(limit: Int = KEEP): List<DjMix> = synchronized(LOCK) { read() }.takeLast(limit).asReversed()

    fun rate(id: Long, rating: DjMix.Rating) = change { l -> l.map { if (it.id == id) it.copy(rating = rating) else it } }

    fun clear() { synchronized(LOCK) { file.delete() } }

    internal fun add(time: Long, from: String, to: String, move: Move, beats: Int) =
        change { l -> (l + DjMix(max(time, (l.maxOfOrNull { it.id } ?: 0) + 1), time, from, to, move, beats)).takeLast(KEEP) }

    /** What the thumbs add up to. */
    internal fun taste(): DjTaste = DjTaste.of(synchronized(LOCK) { read() })

    private fun change(to: (List<DjMix>) -> List<DjMix>) {
        synchronized(LOCK) {
            runCatching {
                file.parentFile?.mkdirs()
                val part = File.createTempFile("new", null, file.parentFile)
                part.writeText(to(read()).joinToString("") { "${it.id} ${it.time} ${it.from} ${it.to} ${it.move} ${it.beats} ${it.rating}\n" })
                if (!part.renameTo(file)) part.delete()
            }
        }
    }

    private fun read(): List<DjMix> = runCatching { if (file.isFile) file.readLines() else emptyList() }.getOrDefault(emptyList()).mapNotNull { line ->
        runCatching { line.split(' ').let { DjMix(it[0].toLong(), it[1].toLong(), it[2], it[3], Move.valueOf(it[4]), it[5].toInt(), DjMix.Rating.valueOf(it[6])) } }.getOrNull()
    }

    companion object {
        const val KEEP = 500
        private val LOCK = Any()
        fun of(context: Context) = Dj.store(context).history
    }
}

/** What the owner's thumbs mean for the next choices. */
class DjTaste(private val pairs: Map<Pair<String, String>, Double>, val moves: Map<Move, Double>) {
    /** For [SetPlanner]: what going from one song to the other costs more, or less. */
    fun of(from: String, to: String): Double = pairs[from to to] ?: 0.0

    companion object {
        val NONE = DjTaste(emptyMap(), emptyMap())
        /** A change with a thumb down is made only when little else is left; one with a thumb up is a little likelier. */
        private const val DOWN = 6.0
        private const val UP = -1.0
        /** The most a kind of move can win or lose: less than between a good and a poor place for it. */
        const val MOST = 0.6

        internal fun of(mixes: List<DjMix>): DjTaste {
            val rated = mixes.filter { it.rating != DjMix.Rating.NONE }
            if (rated.isEmpty()) return NONE
            // Of the same change the last word counts.
            val pairs = rated.associate { (it.from to it.to) to if (it.rating == DjMix.Rating.DOWN) DOWN else UP }
            val moves = rated.groupBy { it.move }.mapValues { (_, l) ->
                // Slowly: one tap moves it by a fifth of the way.
                MOST * (l.count { it.rating == DjMix.Rating.DOWN } - l.count { it.rating == DjMix.Rating.UP }) / (l.size + 4.0)
            }
            return DjTaste(pairs, moves)
        }
    }
}

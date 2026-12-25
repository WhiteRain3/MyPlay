package net.prototux.aare.dj

import android.content.Context
import java.io.File
import kotlin.math.max

/** One change from a song to the next, as it was made. [from] and [to] are [DjSong.id]s. */
data class DjMix(val id: Long, val time: Long, val from: String, val to: String, val move: Move, val beats: Int, val rating: Rating = Rating.NONE,
    /** What it was like ([Traits]); empty for one made by an older version. */
    internal val traits: Map<String, Double> = emptyMap()) {
    /** [BAD_MIX]: badly made, which is not about its songs; [DOWN]: not liked. */
    enum class Rating { UP, DOWN, NONE, BAD_MIX }
}

/**
 * The last [KEEP] mixes with the owner's thumbs, in one small file of nameless ids. It stays on this phone.
 * Several of these may be open on the same file; any thread, but it reads the storage.
 */
class DjHistory(private val file: File) {
    internal val names = DjNames(File(file.parentFile, "salt"))

    /** What was said, also of mixes gone from the list by now. */
    private val thumbs = DjThumbs(File(file.path + "-thumbs"))

    /** The newest first. */
    fun recent(limit: Int = KEEP): List<DjMix> = synchronized(LOCK) { read() }.takeLast(limit).asReversed()

    /** A thumb for a mix, or [DjMix.Rating.NONE] to take it back. */
    fun rate(id: Long, rating: DjMix.Rating) = synchronized(LOCK) {
        change { l -> l.map { if (it.id == id) it.copy(rating = rating) else it } }
        val m = read().firstOrNull { it.id == id }
        if (rating == DjMix.Rating.NONE || m == null) thumbs.remove(Thumb.MIX + id) else thumbs.put(said(m, System.currentTimeMillis()))
    }

    private fun said(m: DjMix, time: Long) = Thumb(Thumb.MIX + m.id, time, m.rating == DjMix.Rating.UP, 1.0, m.traits.ifEmpty { Traits.of(m.move, m.beats) }, m.from, m.to, m.rating == DjMix.Rating.BAD_MIX)

    /** A thumb for a song: it plays more often, or less. A [new] one counts a bit more. */
    fun rateSong(song: DjSong, rating: DjMix.Rating, new: Boolean = false) = synchronized(LOCK) {
        val key = Thumb.SONG + song.id
        if (rating == DjMix.Rating.NONE) thumbs.remove(key)
        else thumbs.put(Thumb(key, System.currentTimeMillis(), rating == DjMix.Rating.UP, if (new) 1.5 else 1.0, listOfNotNull(Traits.song(song.id) to 1.0, names.artist(song.artist)?.let { it to 1.0 }).toMap()))
    }

    /** What was said of a song so far, for [putBack]. */
    internal fun saidOf(song: DjSong): Thumb? = synchronized(LOCK) { thumbs.all().lastOrNull { it.key == Thumb.SONG + song.id } }

    /** As if nothing had been said of [song] since [saidOf] gave [was]. */
    internal fun putBack(song: DjSong, was: Thumb?) = synchronized(LOCK) { if (was == null) thumbs.remove(Thumb.SONG + song.id) else thumbs.put(was) }

    /** The songs with a thumb, by [DjSong.id]. */
    fun ratedSongs(): Map<String, DjMix.Rating> = synchronized(LOCK) { thumbs.all() }.filter { it.aboutSong }
        .associate { it.key.removePrefix(Thumb.SONG) to if (it.up) DjMix.Rating.UP else DjMix.Rating.DOWN }

    /** Which songs are not new: all there were at first. */
    internal val then = DjLibraryThen(File(file.parentFile, "library"), names)

    /** Those of [songs] that came to the phone since Auto DJ first looked and have no thumb yet, by [DjSong.id]. */
    fun newOnes(songs: List<DjSong>): Set<String> = ratedSongs().let { rated -> then.added(songs) - rated.keys }

    /** "Not this one" after that one: they come together only when little else is left. */
    internal fun notAfter(from: String, to: String) = synchronized(LOCK) { thumbs.put(Thumb("${Thumb.PAIR}$from>$to", System.currentTimeMillis(), false, 1.0, emptyMap(), from, to)) }

    /** Something done that says a little. */
    internal fun hint(up: Boolean, weight: Double, traits: Map<String, Double>) = synchronized(LOCK) {
        val time = System.currentTimeMillis()
        thumbs.put(Thumb("${Thumb.HINT}$time:${traits.hashCode()}", time, up, weight, traits))
    }

    /** All thumbs go too. */
    fun clear() { synchronized(LOCK) { file.delete(); thumbs.clear() } }

    /** What Auto DJ has learned, for the phone's page. */
    fun learned(): DjLearned = taste().learned()

    /** Forgets every thumb and what was learned from them. What was played stays in the list. */
    fun unlearn() = synchronized(LOCK) { thumbs.clear(); change { l -> l.map { it.copy(rating = DjMix.Rating.NONE) } } }

    /** The id it goes by from now on. */
    internal fun add(time: Long, from: String, to: String, move: Move, beats: Int, traits: Map<String, Double> = emptyMap()): Long = synchronized(LOCK) {
        var id = 0L
        change { l -> id = max(time, (l.maxOfOrNull { it.id } ?: 0) + 1); (l + DjMix(id, time, from, to, move, beats, traits = traits)).takeLast(KEEP) }
        id
    }

    /** What the thumbs add up to. */
    internal fun taste(): DjTaste = synchronized(LOCK) {
        val said = thumbs.all()
        val keys = said.map { it.key }.toSet()
        // Thumbs given to mixes before there was anything to learn from.
        DjTaste.of(said + read().filter { it.rating != DjMix.Rating.NONE && Thumb.MIX + it.id !in keys }.map { said(it, it.time) }, called = names)
    }

    private fun change(to: (List<DjMix>) -> List<DjMix>) {
        synchronized(LOCK) {
            runCatching {
                file.parentFile?.mkdirs()
                val part = File.createTempFile("new", null, file.parentFile)
                part.writeText(to(read()).joinToString("") { "${it.id} ${it.time} ${it.from} ${it.to} ${it.move} ${it.beats} ${it.rating} ${DjThumbs.write(it.traits)}\n" })
                if (!part.renameTo(file)) part.delete()
            }
        }
    }

    private fun read(): List<DjMix> = runCatching { if (file.isFile) file.readLines() else emptyList() }.getOrDefault(emptyList()).mapNotNull { line ->
        runCatching { line.split(' ').let { DjMix(it[0].toLong(), it[1].toLong(), it[2], it[3], Move.valueOf(it[4]), it[5].toInt(), DjMix.Rating.valueOf(it[6]), it.getOrNull(7)?.let(DjThumbs::traits).orEmpty()) } }.getOrNull()
    }

    companion object {
        const val KEEP = 500
        private val LOCK = Any()
        fun of(context: Context) = Dj.store(context).history
    }
}

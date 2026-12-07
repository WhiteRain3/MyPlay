package net.prototux.aare.lyrics

import java.io.IOException

/**
 * LY-1: finding the lyrics for the song playing, in the owner's order: the cache; lyrics on the
 * phone (a .lrc file beside the song, or lyrics inside it); LRCLIB's exact lookup with the song's
 * length; LRCLIB's search, the best match by length and names. Synced lyrics win over plain ones;
 * a song LRCLIB marks instrumental says so. Blocking: off the main thread. The network and the
 * phone's files come in as functions, so this is tested without either.
 */
class LyricsLookup(
    private val cache: LyricsCache,
    /** A GET: the body, null for "not found" (HTTP 404), an IOException for anything else. */
    private val http: (url: String) -> String?,
    /** Lyrics on the phone for [Song], or null. */
    private val local: (Song) -> LyricsCache.Entry?,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** What the player says is playing. */
    data class Song(
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        /** The file or media id the player gave, if any (for lyrics on the phone). */
        val uri: String? = null,
    )

    sealed interface Result {
        data class Found(val lyrics: Lrc.Lyrics, val source: String, val offsetMs: Long, val key: String) : Result
        data object Instrumental : Result
        data object NotFound : Result
        /** LRCLIB couldn't be reached (and nothing was kept): try again on the next song. */
        data object Unreachable : Result
    }

    /** [Result] for [song]; [onlineAllowed] false: the cache and the phone's own files only. */
    fun find(song: Song, onlineAllowed: Boolean): Result {
        val clean = SongTitle.clean(song.title, song.artist)
        val key = LyricsCache.key(clean.title, clean.artist, song.durationMs)
        cache.get(key, now())?.let { return result(it, key) }
        runCatching { local(song) }.getOrNull()?.let { e ->
            val kept = e.copy(source = "local", offsetMs = cache.offset(key))
            cache.put(key, kept, now())
            return result(kept, key)
        }
        if (!onlineAllowed) return Result.NotFound
        val durSec = song.durationMs / 1000.0
        var reached = false
        for (q in SongTitle.queries(song.title, song.artist)) {
            val exact = try {
                reached = true
                http(LrcLib.getUrl(q.title, q.artist, song.album, Math.round(durSec)))?.let(LrcLib::parseOne)
            } catch (e: IOException) { reached = false; break }
            if (exact != null && LrcLib.score(exact, q.title, q.artist, durSec) != null && (exact.hasLyrics || exact.instrumental)) {
                return keep(key, exact)
            }
            val many = try {
                http(LrcLib.searchUrl(q.title, q.artist))?.let(LrcLib::parseMany).orEmpty()
            } catch (e: IOException) { reached = false; break }
            LrcLib.best(many, q.title, q.artist, durSec)?.let { return keep(key, it) }
        }
        if (!reached) return Result.Unreachable
        cache.put(key, LyricsCache.Entry(notFoundAt = now(), offsetMs = cache.offset(key)), now())
        return Result.NotFound
    }

    private fun keep(key: String, r: LrcLib.Record): Result {
        val e = LyricsCache.Entry(
            synced = r.synced, plain = r.plain.takeIf { r.synced.isNullOrBlank() }, instrumental = r.instrumental && !r.hasLyrics,
            source = "lrclib", offsetMs = cache.offset(key),
        )
        cache.put(key, e, now())
        return result(e, key)
    }

    private fun result(e: LyricsCache.Entry, key: String): Result = when {
        !e.found -> Result.NotFound
        !e.synced.isNullOrBlank() -> Lrc.parse(e.synced).let { if (it.isEmpty) Result.NotFound else Result.Found(it, e.source, e.offsetMs, key) }
        !e.plain.isNullOrBlank() -> Lrc.plain(e.plain).let { if (it.isEmpty) Result.NotFound else Result.Found(it, e.source, e.offsetMs, key) }
        e.instrumental -> Result.Instrumental
        else -> Result.NotFound
    }

    /** The owner nudged the sync for the song with [key]: kept with its lyrics. */
    fun nudge(key: String, offsetMs: Long) {
        val e = cache.get(key, now()) ?: return
        cache.put(key, e.copy(offsetMs = offsetMs), now())
    }
}

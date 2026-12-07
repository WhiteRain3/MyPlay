package net.prototux.aare.lyrics

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * LY-1: lyrics found before, kept on the phone so a song played again (or on a drive with no
 * signal) needs no lookup: about [MAX] songs, the least recently used going first. A "not found"
 * is kept too, and asked again after [NOT_FOUND_RETRY_MS]. Each entry also keeps the owner's sync
 * nudge for that song. One small file per song in [dir]; any thread.
 */
class LyricsCache(private val dir: File, private val max: Int = MAX) {
    /** What is known about one song. */
    data class Entry(
        val synced: String? = null,
        val plain: String? = null,
        val instrumental: Boolean = false,
        /** Where it came from: "local", "lrclib". */
        val source: String = "",
        /** When it was looked up and nothing was found (ms since 1970); 0: found. */
        val notFoundAt: Long = 0,
        /** The owner's nudge for this song (ms; positive shows lines later). */
        val offsetMs: Long = 0,
    ) {
        val found: Boolean get() = notFoundAt == 0L
    }

    private val lock = Any()

    /** The entry for [key], or null; a "not found" older than [NOT_FOUND_RETRY_MS] counts as none. */
    fun get(key: String, nowMs: Long): Entry? = synchronized(lock) {
        val f = file(key)
        if (!f.isFile) return null
        val e = runCatching { decode(f.readText()) }.getOrNull() ?: return null
        if (!e.found && nowMs - e.notFoundAt > NOT_FOUND_RETRY_MS) return null // ask again
        f.setLastModified(nowMs) // recently used
        e
    }

    /** The owner's nudge for [key] even when the entry is stale; 0 when none. */
    fun offset(key: String): Long = synchronized(lock) {
        runCatching { decode(file(key).readText()).offsetMs }.getOrDefault(0)
    }

    fun put(key: String, e: Entry, nowMs: Long) = synchronized(lock) {
        dir.mkdirs()
        val f = file(key)
        runCatching { f.writeText(encode(e)); f.setLastModified(nowMs) }
        prune()
    }

    /** Keeps the [max] most recently used songs. */
    private fun prune() {
        val files = dir.listFiles { f -> f.name.endsWith(".json") } ?: return
        if (files.size <= max) return
        files.sortedBy { it.lastModified() }.take(files.size - max).forEach { it.delete() }
    }

    private fun file(key: String) = File(dir, hash(key) + ".json")

    companion object {
        const val MAX = 1_000
        const val NOT_FOUND_RETRY_MS = 7L * 24 * 3600 * 1000

        /** One song: its cleaned title and artist, and its length to the nearest 2 s (players round differently). */
        fun key(title: String, artist: String, durationMs: Long): String =
            SongTitle.norm(title) + "|" + SongTitle.norm(artist) + "|" + ((durationMs + 1_000) / 2_000)

        private fun hash(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        fun encode(e: Entry): String = JSONObject().apply {
            e.synced?.let { put("synced", it) }
            e.plain?.let { put("plain", it) }
            put("instrumental", e.instrumental)
            put("source", e.source)
            put("notFoundAt", e.notFoundAt)
            put("offsetMs", e.offsetMs)
        }.toString()

        fun decode(s: String): Entry {
            val o = JSONObject(s)
            return Entry(
                synced = o.optString("synced").takeIf { o.has("synced") && it.isNotEmpty() },
                plain = o.optString("plain").takeIf { o.has("plain") && it.isNotEmpty() },
                instrumental = o.optBoolean("instrumental"),
                source = o.optString("source"),
                notFoundAt = o.optLong("notFoundAt"),
                offsetMs = o.optLong("offsetMs"),
            )
        }
    }
}

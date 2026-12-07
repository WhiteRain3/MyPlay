package net.prototux.aare.lyrics

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * LY-1: LRCLIB (lrclib.net), a free, open lyrics database, through its public API: /api/get for an
 * exact song (title, artist, album, duration), /api/search for the rest. Only what identifies the
 * song is sent. MyPlay's own client; pure except for the request, which the caller makes.
 */
object LrcLib {
    private const val BASE = "https://lrclib.net/api/"

    /** One answer: a song with its synced and/or plain lyrics, or marked instrumental. */
    data class Record(
        val track: String,
        val artist: String,
        val album: String,
        val durationSec: Double,
        val instrumental: Boolean,
        val synced: String?,
        val plain: String?,
    ) {
        val hasLyrics: Boolean get() = !synced.isNullOrBlank() || !plain.isNullOrBlank()
    }

    /** The exact lookup; LRCLIB matches the duration within a couple of seconds itself. */
    fun getUrl(title: String, artist: String, album: String, durationSec: Long): String = buildString {
        append(BASE).append("get?track_name=").append(enc(title)).append("&artist_name=").append(enc(artist))
        if (album.isNotBlank()) append("&album_name=").append(enc(album))
        if (durationSec > 0) append("&duration=").append(durationSec)
    }

    fun searchUrl(title: String, artist: String): String = buildString {
        append(BASE).append("search?track_name=").append(enc(title))
        if (artist.isNotBlank()) append("&artist_name=").append(enc(artist))
    }

    private fun enc(s: String) = URLEncoder.encode(s.trim(), "UTF-8")

    /** One record (/api/get); null for anything else. */
    fun parseOne(json: String): Record? = runCatching { record(JSONObject(json)) }.getOrNull()

    /** The records of a search (/api/search); none for anything else. */
    fun parseMany(json: String): List<Record> {
        val a = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::record) }
    }

    private fun record(o: JSONObject): Record? {
        val track = o.optString("trackName").takeIf { it.isNotBlank() } ?: return null
        return Record(
            track = track,
            artist = o.optString("artistName"),
            album = o.optString("albumName"),
            durationSec = o.optDouble("duration", 0.0).takeIf { !it.isNaN() } ?: 0.0,
            instrumental = o.optBoolean("instrumental", false),
            synced = o.optString("syncedLyrics").takeIf { !o.isNull("syncedLyrics") && it.isNotBlank() },
            plain = o.optString("plainLyrics").takeIf { !o.isNull("plainLyrics") && it.isNotBlank() },
        )
    }

    /** How far the durations may differ for a record to be the song (the owner: ±3 s). */
    const val DURATION_TOLERANCE_SEC = 3.0

    /**
     * How well [r] matches the song (higher is better); null when it can't be it (the duration
     * is known on both sides and off by more than [DURATION_TOLERANCE_SEC], or the title doesn't
     * match at all). Synced lyrics count for more than plain ones.
     */
    fun score(r: Record, title: String, artist: String, durationSec: Double): Double? {
        if (durationSec > 0 && r.durationSec > 0 && kotlin.math.abs(r.durationSec - durationSec) > DURATION_TOLERANCE_SEC) return null
        val t = similarity(r.track, title)
        if (t < 0.5) return null
        val a = if (artist.isBlank()) 0.5 else similarity(r.artist, artist)
        val d = if (durationSec > 0 && r.durationSec > 0) 1.0 - kotlin.math.abs(r.durationSec - durationSec) / DURATION_TOLERANCE_SEC else 0.3
        val lyrics = when { !r.synced.isNullOrBlank() -> 1.0; r.instrumental -> 0.6; !r.plain.isNullOrBlank() -> 0.5; else -> 0.0 }
        return t * 3 + a * 2 + d + lyrics
    }

    /** The best record of a search for the song, by [score]; null when none fits. */
    fun best(records: List<Record>, title: String, artist: String, durationSec: Double): Record? =
        records.mapNotNull { r -> score(r, title, artist, durationSec)?.let { r to it } }
            .filter { (r, _) -> r.hasLyrics || r.instrumental }
            .maxByOrNull { it.second }?.first

    /**
     * 0..1: how alike two names are. Equal once cleaned (case, punctuation, accents kept): 1; one
     * contains the other: 0.85; else the share of words they have in common.
     */
    fun similarity(a: String, b: String): Double {
        val x = SongTitle.norm(SongTitle.stripNoise(a))
        val y = SongTitle.norm(SongTitle.stripNoise(b))
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        if (x.contains(y) || y.contains(x)) return 0.85
        val wa = words(a)
        val wb = words(b)
        if (wa.isEmpty() || wb.isEmpty()) return 0.0
        return (wa intersect wb).size.toDouble() / (wa union wb).size
    }

    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()
}

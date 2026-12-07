package net.prototux.aare.lyrics

/**
 * LY-1: what a player says is playing, made fit to look lyrics up. Video players (YouTube Music
 * playing a video, YouTube) put "Artist - Title (Official Video)" in the title and the channel
 * ("Artist - Topic", "ArtistVEVO") as the artist; local players have clean tags. MyPlay's own; pure.
 */
object SongTitle {
    /** One way to ask for a song: [title] and [artist] as the lookup gets them. */
    data class Query(val title: String, val artist: String)

    /** The cleaned query first, then the raw one if it differs (the second try). */
    fun queries(rawTitle: String, rawArtist: String): List<Query> {
        val cleaned = clean(rawTitle, rawArtist)
        val raw = Query(rawTitle.trim(), rawArtist.trim())
        return listOf(cleaned, raw).filter { it.title.isNotBlank() }.distinct()
    }

    /** The cleaned title and artist. */
    fun clean(rawTitle: String, rawArtist: String): Query {
        var artist = cleanArtist(rawArtist)
        // Upload noise first ("(Official Video)", "- Remastered 2011"), so a dash it held isn't taken
        // for "Artist - Title"; a title that had such noise is an upload, not a clean tag.
        val raw = rawTitle.trim()
        var title = stripNoise(raw)
        val upload = title != raw
        // "Artist - Title" inside the title, when the artist field is a channel ("X - Topic",
        // "XVEVO", a lyrics channel) or empty, or names the same artist: the part after the dash is the song.
        val dash = DASH.find(title)
        if (dash != null) {
            val left = title.substring(0, dash.range.first).trim()
            val right = title.substring(dash.range.last + 1).trim()
            val same = artist.isNotEmpty() && sameName(left, artist)
            if (left.isNotEmpty() && right.isNotEmpty() && (artist.isEmpty() || channelLike(rawArtist) || same || upload)) {
                if (!same) artist = cleanArtist(left)
                title = right
            }
        }
        title = stripNoise(title)
        artist = stripFeat(artist)
        return Query(title.trim(), artist.trim())
    }

    /** The channel name made an artist: "X - Topic", "XVEVO", "X Official" → "X". */
    fun cleanArtist(a: String): String = a.trim()
        .replace(Regex("(?i)\\s*-\\s*topic$"), "")
        .replace(Regex("(?i)vevo$"), "")
        .replace(Regex("(?i)\\s+(official|music|officiel)$"), "")
        .trim()

    private fun channelLike(a: String): Boolean =
        Regex("(?i)(\\s-\\s*topic$|vevo$|\\s(official|music|records)$)").containsMatchIn(a.trim())

    private fun sameName(a: String, b: String) = norm(a) == norm(b)

    /** Bracketed and trailing noise: official video, lyrics, remasters, live, feat. parts. */
    fun stripNoise(t: String): String {
        var s = t
        // Bracketed parts that are about the upload, not the song.
        s = s.replace(Regex("(?i)\\s*[(\\[][^)\\]]*\\b(official|video|audio|lyric|lyrics|visuali[sz]er|remaster(ed)?|hd|hq|4k|mv|m/v|explicit|clean|live|version|edit|mono|stereo|color coded|letra|sub|subtitulado)\\b[^)\\]]*[)\\]]"), "")
        s = stripFeat(s)
        // Trailing " - Remastered 2011", " - Live", " - Radio Edit", " | Official Video".
        s = s.replace(Regex("(?i)\\s+[-|–—]\\s*(remaster(ed)?( \\d{4})?|\\d{4} remaster(ed)?|live( at .*)?|radio edit|single version|official (music )?video|lyrics?( video)?|audio)\\s*$"), "")
        s = s.replace(Regex("\\s*[|｜].*$"), "") // "Song | Channel extras"
        s = s.replace(Regex("\\s{2,}"), " ")
        return s.trim().trim('-', '–', '—', ' ')
    }

    /** "Song (feat. X)", "Song ft. X", "Artist feat. X" → without the guest. */
    fun stripFeat(t: String): String = t
        .replace(Regex("(?i)\\s*[(\\[]\\s*(feat\\.?|ft\\.?|featuring|with)\\s[^)\\]]*[)\\]]"), "")
        .replace(Regex("(?i)\\s+(feat\\.?|ft\\.?|featuring)\\s.*$"), "")
        .trim()

    /** For comparing names: lower case, letters and digits only, accents kept. */
    fun norm(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

    private val DASH = Regex("\\s[-–—]\\s")
}

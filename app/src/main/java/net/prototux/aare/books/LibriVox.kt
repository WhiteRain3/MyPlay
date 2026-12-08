package net.prototux.aare.books

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * AB-1: free public-domain audiobooks from LibriVox (librivox.org), read by volunteers, through its
 * public catalogue API (api/feed/audiobooks). MyPlay's own client: what to ask, and reading the
 * answer. The audio files themselves are on the Internet Archive, linked from each section.
 */
object LibriVox {
    private const val FEED = "https://librivox.org/api/feed/audiobooks/"
    const val PAGE = 50

    /** One reading of a book. [textSource]: where the text is, often a Project Gutenberg page. */
    data class Book(
        val id: String,
        val title: String,
        val authors: List<String>,
        val language: String,
        val genres: List<String>,
        val totalSecs: Long,
        val textSource: String?,
        val description: String,
        val sections: List<Section>,
    ) {
        val author: String get() = authors.joinToString(", ")
    }

    /** One chapter (LibriVox calls them sections), with its MP3. */
    data class Section(val number: Int, val title: String, val url: String, val secs: Long)

    /** What to look for; all empty: the newest books. */
    data class Query(
        val title: String = "", val author: String = "", val genre: String = "", val id: String = "", val offset: Int = 0,
        /** Only books catalogued since this time (Unix seconds); 0: any. */
        val since: Long = 0,
        /** The title starts with [title] ("^" in the API); else the API matches the whole title. */
        val titleStarts: Boolean = false,
    )

    /** The catalogue request for [q], with the chapters ([extended]) and a page of [PAGE]. */
    fun url(q: Query, extended: Boolean = true): String = buildString {
        append(FEED).append("?format=json")
        if (extended) append("&extended=1")
        if (q.id.isNotBlank()) append("&id=").append(enc(q.id.trim()))
        if (q.title.isNotBlank()) append("&title=").append(enc((if (q.titleStarts) "^" else "") + q.title.trim()))
        // The API matches authors on their last name.
        if (q.author.isNotBlank()) append("&author=").append(enc(q.author.trim().substringAfterLast(' ')))
        if (q.genre.isNotBlank()) append("&genre=").append(enc(q.genre.trim()))
        if (q.since > 0) append("&since=").append(q.since)
        append("&limit=").append(PAGE).append("&offset=").append(q.offset.coerceAtLeast(0))
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /**
     * The owner's bug: search found nothing, as the API's title= is a whole-title match. What one
     * search asks, all at once: titles starting with the words typed, the author by the last word
     * (the API matches last names), and for several words the most distinctive one (the longest,
     * not a little word) as an author and as a title start too. Each once. Pure.
     */
    fun searchQueries(typed: String): List<Query> {
        val q = typed.trim().replace(Regex("\\s+"), " ")
        if (q.isEmpty()) return emptyList()
        val words = q.split(' ').map { it.trim { c -> !c.isLetterOrDigit() } }.filter { it.isNotEmpty() }
        val out = LinkedHashSet<Query>()
        out += Query(title = q, titleStarts = true)
        // A title typed without its article ("hobbit" for "The Hobbit") still starts so in the catalogue.
        if (words.firstOrNull()?.lowercase() !in ARTICLES) out += Query(title = "The $q", titleStarts = true)
        words.lastOrNull()?.let { out += Query(author = it) }
        if (words.size > 1) {
            words.filter { it.lowercase() !in LITTLE_WORDS }.maxByOrNull { it.length }?.let { w ->
                out += Query(author = w)
                out += Query(title = w, titleStarts = true)
            }
        }
        return out.toList()
    }

    private val ARTICLES = setOf("the", "a", "an")
    private val LITTLE_WORDS = setOf("the", "a", "an", "of", "and", "in", "on", "to", "for", "with", "by", "at", "from", "de", "la", "le", "les", "der", "die", "das", "und")

    /**
     * The books in a catalogue answer; none for "could not be found" or an unexpected shape.
     * Numbers come as strings or numbers, and any field may be missing: never throws.
     */
    fun parse(json: String): List<Book> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val books = root.optJSONArray("books") ?: return emptyList()
        return (0 until books.length()).mapNotNull { i -> books.optJSONObject(i)?.let(::book) }
    }

    private fun book(o: JSONObject): Book? {
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = o.optString("title").trim().takeIf { it.isNotEmpty() } ?: return null
        val sections = o.optJSONArray("sections").objects().mapNotNull { s ->
            // https only (the Reviewer): http is upgraded; any other scheme (content:, file:) drops the chapter.
            val url = s.optString("listen_url").trim().replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
                .takeIf { it.startsWith("https://", ignoreCase = true) } ?: return@mapNotNull null
            Section(
                number = s.optString("section_number").toIntOrNull() ?: 0,
                title = s.optString("title").trim(),
                url = url,
                secs = s.optString("playtime").toLongOrNull() ?: 0,
            )
        }.sortedBy { it.number }
        return Book(
            id = id,
            title = title,
            authors = o.optJSONArray("authors").objects().map { a ->
                listOf(a.optString("first_name"), a.optString("last_name")).filter { it.isNotBlank() }.joinToString(" ").trim()
            }.filter { it.isNotEmpty() },
            language = o.optString("language").trim(),
            genres = o.optJSONArray("genres").objects().map { it.optString("name").trim() }.filter { it.isNotEmpty() },
            totalSecs = o.optString("totaltimesecs").toLongOrNull() ?: 0,
            textSource = o.optString("url_text_source").trim().takeIf { it.startsWith("http") },
            description = stripTags(o.optString("description")),
            sections = sections,
        )
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /** The catalogue's descriptions are HTML: plain text for a list or a card. */
    fun stripTags(html: String): String =
        html.replace(Regex("<[^>]*>"), " ").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace(Regex("\\s+"), " ").trim()

    /** The languages offered to browse (the catalogue's largest), as the API writes them. */
    val LANGUAGES = listOf("English", "German", "French", "Spanish", "Italian", "Dutch", "Portuguese", "Russian", "Polish", "Chinese", "Japanese", "Greek", "Latin")

    /** The main genres offered to browse, as the API names them. */
    val GENRES = listOf(
        "Action & Adventure Fiction", "Children's Fiction", "Detective Fiction", "Fantastic Fiction", "Historical Fiction",
        "Humorous Fiction", "Literary Fiction", "Romance", "Science Fiction", "Short Stories", "Poetry", "Plays",
        "History", "Biography & Autobiography", "Philosophy", "Religion", "Science", "Travel & Geography",
    )
}

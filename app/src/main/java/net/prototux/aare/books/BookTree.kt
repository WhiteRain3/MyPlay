package net.prototux.aare.books

/**
 * AB-1: the audiobooks' browse tree, as media ids (what the car's media screen and the phone list):
 * - [ROOT]: Continue listening, Languages, Genres, Newest;
 * - a language: its genres; a language's genre, or a genre: its books;
 * - a book: its chapters, each playable; "resume:<book>" plays on where it stopped.
 * Pure.
 */
object BookTree {
    const val ROOT = "books"
    const val CONTINUE = "continue"
    const val LANGUAGES = "languages"
    const val GENRES = "genres"
    const val NEWEST = "newest"

    sealed interface Node {
        data object Root : Node
        data object Continue : Node
        data object Languages : Node
        data object Genres : Node
        data object Newest : Node
        data class Language(val language: String) : Node
        /** [language] null: every language. */
        data class Genre(val genre: String, val language: String?) : Node
        data class Book(val id: String) : Node
        data class Chapter(val bookId: String, val index: Int) : Node
        data class Resume(val bookId: String) : Node
    }

    fun id(n: Node): String = when (n) {
        Node.Root -> ROOT
        Node.Continue -> CONTINUE
        Node.Languages -> LANGUAGES
        Node.Genres -> GENRES
        Node.Newest -> NEWEST
        is Node.Language -> "lang:${n.language}"
        is Node.Genre -> if (n.language == null) "genre:${n.genre}" else "lg:${n.language}|${n.genre}"
        is Node.Book -> "book:${n.id}"
        is Node.Chapter -> "ch:${n.bookId}:${n.index}"
        is Node.Resume -> "resume:${n.bookId}"
    }

    fun parse(id: String): Node? = when {
        id == ROOT -> Node.Root
        id == CONTINUE -> Node.Continue
        id == LANGUAGES -> Node.Languages
        id == GENRES -> Node.Genres
        id == NEWEST -> Node.Newest
        id.startsWith("lang:") -> Node.Language(id.removePrefix("lang:")).takeIf { it.language.isNotEmpty() }
        id.startsWith("genre:") -> Node.Genre(id.removePrefix("genre:"), null).takeIf { it.genre.isNotEmpty() }
        id.startsWith("lg:") -> id.removePrefix("lg:").split('|', limit = 2).takeIf { it.size == 2 && it.all(String::isNotEmpty) }
            ?.let { Node.Genre(it[1], it[0]) }
        id.startsWith("book:") -> Node.Book(id.removePrefix("book:")).takeIf { it.id.isNotEmpty() }
        id.startsWith("ch:") -> id.removePrefix("ch:").split(':').takeIf { it.size == 2 }?.let { (b, i) ->
            i.toIntOrNull()?.takeIf { b.isNotEmpty() && it >= 0 }?.let { Node.Chapter(b, it) }
        }
        id.startsWith("resume:") -> Node.Resume(id.removePrefix("resume:")).takeIf { it.bookId.isNotEmpty() }
        else -> null
    }

    /** Where a book was left: its chapter and the place in it. */
    data class Progress(val bookId: String, val index: Int, val positionMs: Long, val title: String, val author: String, val atMs: Long)

    /** One stored line per book ("id\tindex\tpos\tat\ttitle\tauthor"); tabs and newlines in names become spaces. */
    fun encode(p: Progress): String =
        listOf(p.bookId, p.index.toString(), p.positionMs.toString(), p.atMs.toString(), clean(p.title), clean(p.author)).joinToString("\t")

    fun decode(line: String): Progress? {
        val f = line.split('\t')
        if (f.size < 6) return null
        return Progress(
            bookId = f[0].takeIf { it.isNotEmpty() } ?: return null,
            index = f[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null,
            positionMs = f[2].toLongOrNull()?.coerceAtLeast(0) ?: return null,
            atMs = f[3].toLongOrNull() ?: 0,
            title = f[4], author = f[5],
        )
    }

    private fun clean(s: String) = s.replace(Regex("[\\t\\n\\r]"), " ")

    /** The books to continue, the latest first, at most [max]; a book finished (past its last chapter) drops out. */
    fun continueList(all: List<Progress>, max: Int = 20): List<Progress> = all.sortedByDescending { it.atMs }.take(max)

    /** Where a book starts when played: the chapter asked for from its start, or on where it stopped. */
    fun start(node: Node, saved: Progress?): Pair<Int, Long> = when (node) {
        is Node.Chapter -> if (saved != null && saved.index == node.index) node.index to saved.positionMs else node.index to 0L
        is Node.Resume -> (saved?.index ?: 0) to (saved?.positionMs ?: 0L)
        else -> 0 to 0L
    }

    /** Books in [language] only (the catalogue can't filter by language); null keeps all. */
    fun inLanguage(books: List<LibriVox.Book>, language: String?): List<LibriVox.Book> =
        if (language == null) books else books.filter { it.language.equals(language, ignoreCase = true) }
}

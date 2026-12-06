package net.prototux.aare.books

import net.prototux.aare.books.BookTree.Node
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** AB-1: the audiobooks' browse tree and where each book was left. */
class BookTreeTest {
    @Test fun idsGoBothWays() {
        val nodes = listOf(
            Node.Root, Node.Continue, Node.Languages, Node.Genres, Node.Newest, Node.Language("German"),
            Node.Genre("Children's Fiction", null), Node.Genre("Poetry", "French"), Node.Book("42"), Node.Chapter("42", 3), Node.Resume("42"),
        )
        for (n in nodes) assertEquals(n, BookTree.parse(BookTree.id(n)))
    }

    @Test fun nonsenseIdsAreNothing() {
        for (id in listOf("", "x", "book:", "ch:42", "ch:42:-1", "ch::1", "lg:French", "lang:", "resume:")) assertNull(id, BookTree.parse(id))
    }

    @Test fun progressIsStoredAndRead() {
        val p = BookTree.Progress("42", 2, 61_000, "A\tSample\nVoyage", "Ann Writer", 1_000)
        val back = BookTree.decode(BookTree.encode(p))!!
        assertEquals(p.copy(title = "A Sample Voyage"), back)
        assertNull(BookTree.decode("42\tx\t0\t0\tt\ta"))
    }

    @Test fun whereABookStarts() {
        val saved = BookTree.Progress("42", 2, 61_000, "t", "a", 0)
        assertEquals(2 to 61_000L, BookTree.start(Node.Resume("42"), saved))
        assertEquals(0 to 0L, BookTree.start(Node.Resume("42"), null))
        // The chapter it stopped in goes on; another chapter starts at its beginning.
        assertEquals(2 to 61_000L, BookTree.start(Node.Chapter("42", 2), saved))
        assertEquals(5 to 0L, BookTree.start(Node.Chapter("42", 5), saved))
    }

    @Test fun continueIsLatestFirst() {
        val a = BookTree.Progress("1", 0, 0, "a", "", 10)
        val b = BookTree.Progress("2", 0, 0, "b", "", 30)
        val c = BookTree.Progress("3", 0, 0, "c", "", 20)
        assertEquals(listOf("2", "3"), BookTree.continueList(listOf(a, b, c), max = 2).map { it.bookId })
    }

    @Test fun languageFilter() {
        fun book(id: String, lang: String) = LibriVox.Book(id, "t", emptyList(), lang, emptyList(), 0, null, "", emptyList())
        val all = listOf(book("1", "English"), book("2", "German"))
        assertEquals(listOf("2"), BookTree.inLanguage(all, "german").map { it.id })
        assertEquals(2, BookTree.inLanguage(all, null).size)
    }
}

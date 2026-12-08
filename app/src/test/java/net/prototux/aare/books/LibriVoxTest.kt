package net.prototux.aare.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AB-1: the LibriVox catalogue client (a hand-written answer in the API's documented shape). */
class LibriVoxTest {
    private val answer = """
        {"books":[{"id":"42","title":"A Sample Voyage","description":"<p>A <b>tale</b> &amp; more.</p>",
          "url_text_source":"http://www.gutenberg.org/etext/1234","language":"English","totaltimesecs":3700,
          "authors":[{"id":"7","first_name":"Ann","last_name":"Writer"}],
          "genres":[{"id":"1","name":"Action & Adventure Fiction"}],
          "sections":[
            {"id":"2","section_number":"2","title":"The Storm","listen_url":"http://archive.org/download/x/x_02.mp3","playtime":"1800"},
            {"id":"1","section_number":"1","title":"The Harbour","listen_url":"https://archive.org/download/x/x_01.mp3","playtime":1900},
            {"id":"3","section_number":"3","title":"No file","listen_url":""}
          ]},
          {"id":"","title":"No id"},
          {"id":"43","title":"Bare"}]}
    """.trimIndent()

    @Test fun readsABook() {
        val books = LibriVox.parse(answer)
        assertEquals(listOf("42", "43"), books.map { it.id })
        val b = books[0]
        assertEquals("A Sample Voyage", b.title)
        assertEquals("Ann Writer", b.author)
        assertEquals("English", b.language)
        assertEquals(listOf("Action & Adventure Fiction"), b.genres)
        assertEquals(3700, b.totalSecs)
        assertEquals("A tale & more.", b.description)
        assertEquals(1234, Gutenberg.ebookNumber(b.textSource))
        // In order, https, the one without a file left out; numbers as strings or numbers.
        assertEquals(listOf(1, 2), b.sections.map { it.number })
        assertEquals("https://archive.org/download/x/x_02.mp3", b.sections[1].url)
        assertEquals(listOf(1900L, 1800L), b.sections.map { it.secs })
    }

    @Test fun nothingFoundOrNonsenseIsEmpty() {
        assertEquals(emptyList<LibriVox.Book>(), LibriVox.parse("""{"error":"Audiobooks could not be found"}"""))
        assertEquals(emptyList<LibriVox.Book>(), LibriVox.parse("<html>"))
        assertEquals(emptyList<LibriVox.Book>(), LibriVox.parse(""))
    }

    @Test fun theRequest() {
        val u = LibriVox.url(LibriVox.Query(title = "treasure island", author = "Robert Louis Stevenson", offset = 50))
        assertTrue(u.startsWith("https://librivox.org/api/feed/audiobooks/?format=json&extended=1"))
        assertTrue(u.contains("&title=treasure+island"))
        assertTrue("last name only", u.contains("&author=Stevenson"))
        assertTrue(u.endsWith("&limit=50&offset=50"))
        assertTrue(LibriVox.url(LibriVox.Query(genre = "Children's Fiction")).contains("&genre=Children%27s+Fiction"))
    }

    /** The dispatcher: unknown fields, odd shapes and a book with no chapters are read without trouble. */
    @Test fun oddAnswersAreReadDefensively() {
        val odd = """{"books":[42,"x",null,{"id":7,"title":"T","new_field":{"a":1},"sections":"none","authors":[{"x":1}],
            "genres":[null],"totaltimesecs":"n/a"}],"extra":true}"""
        val b = LibriVox.parse(odd).single()
        assertEquals("7", b.id)
        assertEquals(emptyList<LibriVox.Section>(), b.sections)
        assertEquals("", b.author)
        assertEquals(0L, b.totalSecs)
        assertEquals(emptyList<LibriVox.Book>(), LibriVox.parse("""{"books":"nope"}"""))
    }

    /** The Reviewer: only https chapters; content:, file: and the like are dropped. */
    @Test fun onlyHttpsChapters() {
        val a = """{"books":[{"id":"1","title":"T","sections":[
            {"section_number":"1","listen_url":"content://evil/x"},
            {"section_number":"2","listen_url":"file:///sdcard/x.mp3"},
            {"section_number":"3","listen_url":"HTTP://archive.org/a.mp3"},
            {"section_number":"4","listen_url":"https://archive.org/b.mp3"}]}]}"""
        assertEquals(listOf("https://archive.org/a.mp3", "https://archive.org/b.mp3"), LibriVox.parse(a).single().sections.map { it.url })
    }

    @Test fun answersAreCapped() {
        val small = AudiobookService.readCapped(java.io.ByteArrayInputStream(ByteArray(100)), 1_000)
        assertEquals(100, small.size)
        val big = runCatching { AudiobookService.readCapped(java.io.ByteArrayInputStream(ByteArray(2_000)), 1_000) }
        assertTrue(big.exceptionOrNull() is java.io.IOException)
    }

    /** The owner's bug: a search asks titles starting with the words, the author, and the distinctive word. */
    @Test fun searchAsksStartsAndAuthors() {
        val q = LibriVox.searchQueries("treasure island")
        val urls = q.map { LibriVox.url(it) }
        assertTrue(urls.any { "&title=%5Etreasure+island" in it })
        assertTrue(urls.any { "&title=%5EThe+treasure+island" in it })
        assertTrue("the last word as the author", urls.any { "&author=island" in it })
        assertTrue("the most distinctive word", urls.any { "&author=treasure" in it } && urls.any { "&title=%5Etreasure&" in it })
        assertEquals("each once", q.size, q.distinct().size)
        // A full name: the last name is asked.
        assertTrue(LibriVox.searchQueries("Jane Austen").map { LibriVox.url(it) }.any { "&author=Austen" in it })
        // A title with its article isn't given another.
        assertTrue(LibriVox.searchQueries("The Hobbit").none { it.title.startsWith("The The") })
        assertEquals(emptyList<LibriVox.Query>(), LibriVox.searchQueries("   "))
    }

    /** LibriVox's 404 for "nothing found" reads as no books. */
    @Test fun notFoundAnswerIsNoBooks() {
        assertEquals(emptyList<LibriVox.Book>(), LibriVox.parse("""{"error":"Audiobooks could not be found"}"""))
    }
}

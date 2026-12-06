package net.prototux.aare.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** AB-1: the Gutenberg text, cut to the book and split into chapters (a hand-written sample). */
class GutenbergTest {
    private val filler = "Some words of the story go here, line after line. ".repeat(8)
    private val text = """
        The Project Gutenberg eBook of A Sample Voyage
        Licence words.
        *** START OF THE PROJECT GUTENBERG EBOOK A SAMPLE VOYAGE ***

        CONTENTS
        CHAPTER I. The Harbour
        CHAPTER II. The Storm

        CHAPTER I. The Harbour

        $filler

        CHAPTER II. The Storm

        $filler

        *** END OF THE PROJECT GUTENBERG EBOOK A SAMPLE VOYAGE ***
        More licence words.
    """.trimIndent()

    @Test fun numbersFromLinks() {
        assertEquals(120, Gutenberg.ebookNumber("https://www.gutenberg.org/ebooks/120"))
        assertEquals(120, Gutenberg.ebookNumber("http://www.gutenberg.org/etext/120"))
        assertNull(Gutenberg.ebookNumber("https://archive.org/details/foo"))
        assertNull(Gutenberg.ebookNumber(null))
        assertEquals("https://www.gutenberg.org/cache/epub/120/pg120.txt", Gutenberg.textUrl(120))
    }

    @Test fun theBodyAndItsChapters() {
        val body = Gutenberg.body(text)
        assertEquals(false, body.contains("Licence"))
        val ch = Gutenberg.chapters(body)
        // The contents lines have no text under them: only the two real chapters.
        assertEquals(listOf("CHAPTER I. The Harbour", "CHAPTER II. The Storm"), ch.map { it.heading })
    }

    @Test fun sectionsMatchOnlyWhereTheyLineUp() {
        val ch = listOf(Gutenberg.Chapter("Preface", "p"), Gutenberg.Chapter("I", "a"), Gutenberg.Chapter("II", "b"))
        assertEquals("a", Gutenberg.forSection(ch, 0, 2)?.text) // a preface first
        assertEquals("b", Gutenberg.forSection(ch.drop(1), 1, 2)?.text)
        assertNull(Gutenberg.forSection(ch, 0, 7))
        assertNull(Gutenberg.forSection(ch, 5, 2))
    }

    @Test fun followFraction() {
        assertEquals(0.5f, Gutenberg.followFraction(500, 1000))
        assertEquals(1f, Gutenberg.followFraction(5000, 1000))
        assertEquals(0f, Gutenberg.followFraction(5, 0))
    }
}

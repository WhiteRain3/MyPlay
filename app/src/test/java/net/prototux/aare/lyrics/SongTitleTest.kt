package net.prototux.aare.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

/** LY-1: titles as players give them, made fit for a lyrics lookup. */
class SongTitleTest {
    private fun c(title: String, artist: String) = SongTitle.clean(title, artist).let { it.title to it.artist }

    @Test fun youTubeVideoTitles() {
        assertEquals("Bohemian Rhapsody" to "Queen", c("Queen - Bohemian Rhapsody (Official Video Remastered)", "Queen Official"))
        assertEquals("Blinding Lights" to "The Weeknd", c("The Weeknd - Blinding Lights (Official Audio)", "TheWeekndVEVO".let { "The WeekndVEVO" }))
        assertEquals("Shape of You" to "Ed Sheeran", c("Ed Sheeran - Shape of You [Official Video]", "Ed Sheeran"))
        assertEquals("Levitating" to "Dua Lipa", c("Dua Lipa - Levitating (Lyrics) ft. DaBaby", "7clouds"))
        assertEquals("Hello" to "Adele", c("Adele - Hello (Official Music Video) | HD", ""))
        assertEquals("Lose Yourself" to "Eminem", c("Eminem - Lose Yourself [HD]", "EminemVEVO"))
    }

    @Test fun topicChannelsAndCleanTags() {
        assertEquals("Clocks" to "Coldplay", c("Clocks", "Coldplay - Topic"))
        assertEquals("Wonderwall" to "Oasis", c("Wonderwall - Remastered 2014", "Oasis"))
        assertEquals("Hotel California" to "Eagles", c("Hotel California - Live", "Eagles"))
        assertEquals("Stay" to "The Kid LAROI", c("Stay (feat. Justin Bieber)", "The Kid LAROI feat. Justin Bieber"))
        // A clean local tag stays as it is, dashes in titles included when the artist is a real one.
        assertEquals("Stairway to Heaven" to "Led Zeppelin", c("Stairway to Heaven", "Led Zeppelin"))
        assertEquals("Love - Hate" to "Some Band", c("Love - Hate", "Some Band"))
    }

    @Test fun bracketsAboutTheSongStay() {
        assertEquals("Don't Stop Me Now" to "Queen", c("Don't Stop Me Now (Remastered 2011)", "Queen"))
        assertEquals("Song (Part II)" to "X", c("Song (Part II)", "X"))
    }

    @Test fun theRawTitleIsTheSecondTry() {
        val q = SongTitle.queries("Queen - Bohemian Rhapsody (Official Video)", "Queen Official")
        assertEquals(2, q.size)
        assertEquals("Bohemian Rhapsody", q[0].title)
        assertEquals("Queen - Bohemian Rhapsody (Official Video)", q[1].title)
        assertEquals(1, SongTitle.queries("Clocks", "Coldplay").size)
    }
}

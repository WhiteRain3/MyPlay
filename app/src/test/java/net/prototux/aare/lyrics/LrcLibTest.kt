package net.prototux.aare.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** LY-1: LRCLIB requests, answers and picking the right song. */
class LrcLibTest {
    private fun rec(track: String, artist: String, dur: Double, synced: String? = "[00:01.00]x", plain: String? = null, instrumental: Boolean = false) =
        LrcLib.Record(track, artist, "", dur, instrumental, synced, plain)

    @Test fun requests() {
        assertEquals("https://lrclib.net/api/get?track_name=Don%27t+Stop&artist_name=Queen&album_name=Jazz&duration=211",
            LrcLib.getUrl("Don't Stop", "Queen", "Jazz", 211))
        assertEquals("https://lrclib.net/api/search?track_name=Clocks&artist_name=Coldplay", LrcLib.searchUrl("Clocks", "Coldplay"))
    }

    @Test fun answers() {
        val one = LrcLib.parseOne("""{"id":1,"trackName":"Clocks","artistName":"Coldplay","albumName":"A Rush","duration":307.0,
            "instrumental":false,"plainLyrics":"Lights go out","syncedLyrics":null,"extra":1}""")!!
        assertEquals("Clocks", one.track)
        assertNull(one.synced)
        assertEquals("Lights go out", one.plain)
        assertEquals(1, LrcLib.parseMany("""[{"trackName":"A"},{"x":1},5]""").size)
        assertNull(LrcLib.parseOne("""{"code":404,"message":"Failed"}"""))
        assertEquals(emptyList<LrcLib.Record>(), LrcLib.parseMany("<html>"))
    }

    @Test fun durationWithinThreeSeconds() {
        assertTrue(LrcLib.score(rec("Clocks", "Coldplay", 309.0), "Clocks", "Coldplay", 307.0) != null)
        assertNull(LrcLib.score(rec("Clocks", "Coldplay", 311.0), "Clocks", "Coldplay", 307.0))
    }

    @Test fun theBestOfASearch() {
        val list = listOf(
            rec("Clocks (Live)", "Coldplay", 330.0),                 // too long
            rec("Clocks", "Coldplay", 307.5, synced = null, plain = "p"), // plain
            rec("Clocks", "Coldplay", 306.0),                          // synced, close: the one
            rec("Clocks", "Somebody Else", 307.0),                     // another artist
            rec("Paradise", "Coldplay", 307.0),                        // another song
        )
        val best = LrcLib.best(list, "Clocks", "Coldplay", 307.0)!!
        assertEquals(306.0, best.durationSec, 0.0)
        assertTrue(best.synced != null)
        assertNull(LrcLib.best(listOf(rec("Paradise", "Coldplay", 307.0)), "Clocks", "Coldplay", 307.0))
    }

    @Test fun similarity() {
        assertEquals(1.0, LrcLib.similarity("Don't Stop Me Now", "dont stop me now"), 0.0)
        assertEquals(0.85, LrcLib.similarity("Clocks", "Clocks - 2002 Version"), 0.2)
        assertTrue(LrcLib.similarity("Paradise", "Clocks") < 0.5)
    }
}

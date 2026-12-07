package net.prototux.aare.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/** LY-1: the lookup order, the cache, the "not found" cache and offline. */
class LyricsLookupTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_000_000L
    private val asked = mutableListOf<String>()
    private val song = LyricsLookup.Song("Coldplay - Clocks (Official Video)", "ColdplayVEVO", "", 307_000)
    private val synced = """{"trackName":"Clocks","artistName":"Coldplay","duration":307.0,"instrumental":false,"syncedLyrics":"[00:01.00]Lights go out","plainLyrics":"Lights go out"}"""

    private fun lookup(cache: LyricsCache = LyricsCache(tmp.root), local: (LyricsLookup.Song) -> LyricsCache.Entry? = { null }, http: (String) -> String?) =
        LyricsLookup(cache, { url -> asked += url; http(url) }, local) { now }

    @Test fun exactThenCached() {
        val cache = LyricsCache(tmp.root)
        val l = lookup(cache) { url -> if ("/get?" in url) synced else null }
        val r = l.find(song, onlineAllowed = true) as LyricsLookup.Result.Found
        assertTrue(r.lyrics.synced)
        assertTrue("the cleaned title first", asked.first().contains("track_name=Clocks&artist_name=Coldplay"))
        asked.clear()
        assertTrue(l.find(song, true) is LyricsLookup.Result.Found)
        assertEquals("a replay asks nothing", emptyList<String>(), asked)
    }

    @Test fun searchWhenTheExactLookupMisses() {
        val l = lookup { url -> if ("/search?" in url) "[$synced]" else null }
        assertTrue(l.find(song, true) is LyricsLookup.Result.Found)
    }

    @Test fun notFoundIsKeptForAWeek() {
        val l = lookup { url -> if ("/search?" in url) "[]" else null }
        assertEquals(LyricsLookup.Result.NotFound, l.find(song, true))
        asked.clear()
        assertEquals(LyricsLookup.Result.NotFound, l.find(song, true))
        assertEquals(emptyList<String>(), asked)
        now += LyricsCache.NOT_FOUND_RETRY_MS + 1
        l.find(song, true)
        assertTrue("asked again after a week", asked.isNotEmpty())
    }

    @Test fun offlineIsNotKeptAsNotFound() {
        var down = true
        val l = lookup { url -> if (down) throw IOException("no network") else if ("/get?" in url) synced else null }
        assertEquals(LyricsLookup.Result.Unreachable, l.find(song, true))
        down = false
        assertTrue(l.find(song, true) is LyricsLookup.Result.Found)
    }

    @Test fun localFirstAndLocalOnly() {
        val l = lookup(local = { LyricsCache.Entry(synced = "[00:02.00]mine") }) { error("no network for local lyrics") }
        val r = l.find(song, true) as LyricsLookup.Result.Found
        assertEquals("local", r.source)
        val none = lookup { error("local only asks nothing online") }
        assertEquals(LyricsLookup.Result.NotFound, none.find(song.copy(title = "Other"), onlineAllowed = false))
    }

    @Test fun instrumental() {
        val l = lookup { url -> if ("/get?" in url) """{"trackName":"Clocks","artistName":"Coldplay","duration":307,"instrumental":true,"syncedLyrics":null,"plainLyrics":null}""" else null }
        assertEquals(LyricsLookup.Result.Instrumental, l.find(song, true))
    }

    @Test fun theNudgeIsKeptWithTheSong() {
        val l = lookup { url -> if ("/get?" in url) synced else null }
        val r = l.find(song, true) as LyricsLookup.Result.Found
        l.nudge(r.key, 250)
        assertEquals(250L, (l.find(song, true) as LyricsLookup.Result.Found).offsetMs)
    }

    @Test fun theCacheKeepsTheMostRecent() {
        val cache = LyricsCache(tmp.newFolder("small"), max = 2)
        for (i in 1..3) { now += 1_000; cache.put("k$i", LyricsCache.Entry(plain = "p$i"), now) }
        assertEquals(null, cache.get("k1", now))
        assertEquals("p3", cache.get("k3", now)?.plain)
    }

    /** The owner: the log says how the lookup went, never which song. */
    @Test fun theLogLineNamesNoSong() {
        val l = lookup { url -> if ("/get?" in url) synced else null }
        val line = LyricsEngine.logLine(l.find(song, true), 420)
        assertEquals("found synced (lrclib, 420 ms)", line)
        assertTrue("Clocks" !in line && "Coldplay" !in line)
        assertEquals("not found (5 ms)", LyricsEngine.logLine(LyricsLookup.Result.NotFound, 5))
    }
}

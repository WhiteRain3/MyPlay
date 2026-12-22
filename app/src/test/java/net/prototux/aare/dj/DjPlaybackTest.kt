package net.prototux.aare.dj

import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Auto DJ as a player, with made-up songs, a made-up output that runs faster than time, and no phone. */
@RunWith(RobolectricTestRunner::class)
class DjPlaybackTest {
    @get:Rule val temp = TemporaryFolder()

    private val bpms = mapOf("a" to 122.0, "b" to 126.0, "c" to 124.0, "d" to 120.0)
    private val library = bpms.keys.map { DjSong(Uri.parse("content://test/$it"), it, "artist $it", 40.0, "1") }
    private val sound = bpms.mapValues { (_, bpm) -> MadeUpSongs.clicks(bpm, 80, DjPlayback.RATE, 0.5, true) }
    private var allowed = true
    private val broken = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var full = false

    private inner class Output : DjOutput {
        @Volatile var frames = 0L
        @Volatile var loud = 0L
        /** Audio seconds let through; the thread waits at it. */
        @Volatile var until = 0.0
        @Volatile var dead = false
        override fun open(rate: Int) = !dead
        override fun write(x: FloatArray, frames: Int): Boolean {
            while (!Thread.interrupted() && this.frames >= until * DjPlayback.RATE && !dead) Thread.sleep(1)
            this.frames += frames
            if (x.any { abs(it) > 0.01f }) loud++
            return !dead
        }
        override val waiting = 0
        override fun rest() = Unit
        override fun close() = Unit
    }

    private class Focus : DjFocus {
        var held = false
        var refuse = false
        var lost: (Boolean) -> Unit = {}
        var back: () -> Unit = {}
        override fun take(lost: (Boolean) -> Unit, back: () -> Unit): Boolean { if (refuse) return false; held = true; this.lost = lost; this.back = back; return true }
        override fun leave() { held = false }
    }

    private val songs = object : DjSongs {
        override fun allowed() = allowed
        override fun sources(picked: List<Uri>) = emptyList<DjSource>()
        override fun songs(source: String) = if (source == "none") emptyList() else if (source == "one") library.take(1) else library
        override fun art(song: DjSong): ByteArray? = null
    }
    private val decoder = DjDecoder { s, started, _ ->
        val pcm = MemoryPcm(sound.getValue(s.title).sound)
        when {
            full -> Decoded(null, SongDecoder.Problem.NO_SPACE)
            s.title in broken -> Decoded(null, SongDecoder.Problem.UNREADABLE)
            else -> { started(pcm); Decoded(pcm, null) }
        }
    }
    private val output = Output()
    private val focus = Focus()
    private lateinit var store: AnalysisStore
    private lateinit var dj: DjPlayback

    @Before fun setUp() {
        store = AnalysisStore(File(temp.root, "a"))
        for (s in library) sound.getValue(s.title).let { m ->
            store.put(s.id, SongAnalysis(m.seconds, 0.5, m.beats.last(), BeatGrid.steady(0.5, bpms.getValue(s.title)), 1f, 0, 5, -14f, emptyList(), ByteArray(0)))
        }
        dj = DjPlayback(songs, store, decoder, output, focus, Handler(Looper.getMainLooper()), { SongOrder.Lead.LISTED }, MixStyle.QUICK, random = Random(1))
    }

    @After fun tearDown() = dj.release()

    private fun until(what: String, seconds: Int = 15, ok: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!ok()) {
            assertTrue("never: $what (${dj.state})", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
            Thread.sleep(2)
        }
    }

    private fun begun() { dj.start("all"); until("ready") { dj.state.nextReady } }

    @Test fun `plays song after song, each now once`() {
        val heard = ArrayList<String>()
        dj.changed += { s -> s.now?.song?.title?.let { if (heard.lastOrNull() != it) heard += it } }
        output.until = 1e9
        dj.start("all")
        until("five songs", 40) { heard.size >= 5 }
        assertEquals(listOf("a", "b", "c", "d"), heard.take(4))
        assertNotEquals("d", heard[4])
    }

    @Test fun `mix now, and the last song comes back`() {
        begun()
        assertEquals("b", dj.state.next!!.song.title)
        output.until = 3.0
        until("a few seconds in") { dj.state.position > 2.5 }
        dj.mixNow()
        assertTrue(dj.state.asked)
        output.until = 12.0
        until("b") { dj.state.now?.song?.title == "b" }
        until("mix over, next ready") { !dj.state.mixing && dj.state.nextReady }
        assertFalse(dj.state.asked)
        assertEquals("a", dj.state.last!!.song.title)
        // Past its first seconds "previous" is this song's start.
        output.until = 20.0
        until("well into b") { dj.state.position > 6 }
        dj.previous()
        assertEquals("b", dj.state.now!!.song.title)
        assertEquals(0.0, dj.state.position, 0.01)
        output.until = output.frames / 48_000.0 + 1
        until("at the start") { dj.state.position in 0.2..3.0 }
        dj.previous()
        output.until = 1e9
        until("back to a") { dj.state.now?.song?.title == "a" }
    }

    @Test fun `a call pauses it and gives it back, another player does not`() {
        begun()
        output.until = 1e9
        assertTrue(focus.held)
        focus.lost(true)
        assertFalse(dj.state.playing)
        focus.back()
        assertTrue(dj.state.playing)
        focus.lost(false)
        assertFalse(dj.state.playing)
        assertFalse(focus.held)
        focus.back()
        assertFalse("nothing starts by itself", dj.state.playing)
        dj.resume()
        assertTrue(dj.state.playing)
        dj.pause()
        focus.lost(true)
        focus.back()
        assertFalse("the driver had paused it", dj.state.playing)
        focus.refuse = true
        dj.resume()
        assertFalse(dj.state.playing)
    }

    @Test fun `songs that do not play are passed over and remembered`() {
        broken += setOf("a", "b")
        begun()
        assertEquals("c", dj.state.now!!.song.title)
        assertEquals("d", dj.state.next!!.song.title)
        assertEquals(2, dj.state.cantMix)
        assertTrue(store.isBad(library[0].id))
    }

    @Test fun `says why nothing plays`() {
        fun why(source: String): DjProblem? { dj.start(source); until("stopped") { !dj.state.on }; return dj.state.problem }
        assertEquals(DjProblem.NO_SONGS, why("none"))
        allowed = false
        assertEquals(DjProblem.NO_PERMISSION, why("all"))
        allowed = true
        full = true
        assertEquals(DjProblem.NO_SPACE, why("all"))
        assertFalse("a full phone is not the song's fault", store.isBad(library[0].id))
        full = false
        broken += bpms.keys
        assertEquals(DjProblem.NOTHING_PLAYS, why("all"))
        assertEquals(0L, output.loud)
    }

    @Test fun `no room for the next song, and the one playing plays on`() {
        val first = DjDecoder { s, started, c -> if (s.title == "a") decoder.decode(s, started, c) else Decoded(null, SongDecoder.Problem.NO_SPACE) }
        dj.release()
        dj = DjPlayback(songs, store, first, output, focus, Handler(Looper.getMainLooper()), { SongOrder.Lead.LISTED }, MixStyle.QUICK)
        dj.start("all")
        until("said") { dj.state.problem == DjProblem.NO_SPACE }
        assertTrue(dj.state.on && dj.state.playing)
        assertEquals("a", dj.state.now!!.song.title)
    }

    @Test fun `the only song ends, and play starts it again`() {
        output.until = 1e9
        dj.start("one")
        until("ended", 25) { dj.state.now != null && !dj.state.playing }
        dj.resume()
        until("again") { dj.state.playing && dj.state.position in 0.5..20.0 }
    }

    @Test fun `a dead output stops it`() {
        begun()
        output.dead = true
        until("stopped") { !dj.state.on }
        assertEquals(DjProblem.NO_SOUND, dj.state.problem)
    }

    @Test fun `paused for ten minutes it lets go`() {
        begun()
        dj.pause()
        shadowOf(Looper.getMainLooper()).idleFor(9, TimeUnit.MINUTES)
        assertTrue(dj.state.on)
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.MINUTES)
        assertFalse(dj.state.on)
        assertNull(dj.state.problem)
    }

    @Test fun `the player the session sees`() {
        val p = DjPlayer(dj)
        assertEquals(Player.STATE_IDLE, p.playbackState)
        p.setMediaItem(MediaItem.Builder().setMediaId("dj:play").build())
        p.play()
        until("ready") { dj.state.nextReady }
        assertEquals("a", p.mediaMetadata.title)
        assertEquals("artist a", p.mediaMetadata.artist)
        assertTrue(p.isPlaying && p.hasNextMediaItem() && !p.hasPreviousMediaItem())
        assertTrue(p.duration > 30_000)
        val moves = ArrayList<String>()
        p.addListener(object : Player.Listener { override fun onMediaItemTransition(m: MediaItem?, reason: Int) { moves += m?.mediaMetadata?.title.toString() } })
        output.until = 2.0
        until("in") { p.currentPosition > 1000 }
        p.seekToNext()
        assertEquals("only once it is louder", "a", p.mediaMetadata.title)
        output.until = 9.0
        until("b") { p.mediaMetadata.title == "b" }
        until("over") { !dj.state.mixing && dj.state.nextReady }
        assertEquals(listOf("b"), moves)
        assertTrue("its real speed: ${p.playbackParameters.speed}", p.playbackParameters.speed in 0.96f..0.99f)
        assertTrue(p.hasPreviousMediaItem())
        p.pause()
        assertFalse(dj.state.playing)
        p.release()
        assertFalse(dj.state.on)
    }

    @Test fun `ids that are the DJ's`() {
        assertEquals("", DjPlayer.source("dj:play"))
        assertEquals("folder:/a:b", DjPlayer.source("dj:play:folder:/a:b"))
        assertNull(DjPlayer.source("dj:song:1"))
        assertNull(DjPlayer.source("chapter:1:2"))
        assertEquals(C.INDEX_UNSET, -1)
    }

    @Test fun `names from files, and songs told apart without their names`() {
        assertEquals("Miles" to "So What", PhoneSongs.named("01 - Miles - So What.flac"))
        assertEquals(null to "track", PhoneSongs.named("track.mp3"))
        assertEquals("99" to "Problems", PhoneSongs.named("99 - Problems.mp3").let { (a, t) -> (a ?: "99") to t })
        val s = library[0]
        assertFalse(s.id.contains(s.title + "/") || s.id.contains("test"))
        assertNotEquals(s.id, s.copy(stamp = "2").id)
    }

    @Test fun `looks at the songs ahead of time`() {
        val fresh = AnalysisStore(File(temp.root, "b"))
        broken += "b"
        assertFalse(DjCheck.work(library, fresh, decoder) { fresh.has(library[0].id) })
        assertEquals(DjCheckState(true, 1, 3, 0), DjCheck.state.value)
        assertTrue(DjCheck.work(library, fresh, decoder) { false })
        assertEquals(DjCheckState(true, 3, 0, 1), DjCheck.state.value)
        assertEquals(122.0, fresh.get(library[0].id)!!.grid!!.bpm, 0.1)
    }

    @Test fun `leftovers of a crash are swept`() {
        val d = temp.newFolder("dj")
        File(d, "deck1.pcm").writeText("x")
        File(d, "other").writeText("x")
        DecodedSong.sweep(d)
        assertEquals(listOf("other"), d.list()!!.toList())
        DecodedSong.sweep(File(d, "none"))
    }
}

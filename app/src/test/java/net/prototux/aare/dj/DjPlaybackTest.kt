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
import org.junit.Assert.assertNotNull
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
        /** The audio thread stands at the full output. */
        @Volatile var blocked = false
        override fun open(rate: Int) = !dead
        override fun write(x: FloatArray, frames: Int): Boolean {
            while (!Thread.interrupted() && this.frames >= until * DjPlayback.RATE && !dead) { blocked = true; Thread.sleep(1) }
            blocked = false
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
    /** What [d] decodes, listened to. */
    private fun hears(d: DjDecoder) = DjListener { s, stop ->
        val got = d.decode(s, {}, stop)
        val pcm = got.pcm ?: return@DjListener Listened(null, got.why?.cantMix)
        try { Listened(analyse(pcm, DjPlayback.RATE, stop), null) } catch (_: Throwable) { Listened(null, CantMix.FAILED) }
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

    /** The output drains at last: an audio thread waiting at it would never end, and keep its songs. */
    @After fun tearDown() { dj.release(); output.until = 1e9 }

    /** The output plays on slowly while a test waits, as a real one does. */
    private var trickle = false

    private fun until(what: String, seconds: Int = 15, ok: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!ok()) {
            assertTrue("never: $what (${dj.state})", System.nanoTime() < end)
            if (trickle) output.until = maxOf(output.until, output.frames.toDouble() / DjPlayback.RATE + 0.05)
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

    @Test fun `mixes made are remembered, by nameless ids`() {
        begun()
        output.until = 1e9
        until("three mixes") { store.history.recent().size >= 3 }
        val l = store.history.recent().asReversed()
        assertEquals(library.take(3).map { it.id }, l.take(3).map { it.from })
        assertEquals(library.drop(1).map { it.id }, l.take(3).map { it.to })
        assertTrue(l.all { it.time > 0 && it.rating == DjMix.Rating.NONE })
    }

    private fun thumbs() = store.history.recent().map { it.rating }

    @Test fun `a thumb is for the mix while it runs and a while after, then for the song, and can be taken back`() {
        // The song came to the phone after the first look.
        store.history.then.settle(library.drop(1)) { emptyList() }
        begun()
        assertTrue("never heard before", dj.state.new || run { until("new") { dj.state.new }; true })
        dj.thumb(true)
        assertEquals(Thumbed(up = true, move = null), dj.state.thumbed)
        assertFalse("rated: not new any more", dj.state.new)
        until("kept") { store.history.ratedSongs() == mapOf(library[0].id to DjMix.Rating.UP) }
        dj.thumb(true)
        assertTrue(dj.state.thumbed!!.undone)
        until("taken back") { store.history.ratedSongs().isEmpty() }
        until("gone from the screen") { dj.state.thumbed == null }
        // Into the mix, before the next song has the lead.
        output.until = 1e9
        until("a mix") { dj.state.mixing }
        output.until = output.frames.toDouble() / DjPlayback.RATE
        if (dj.state.next != null) assertTrue(store.history.recent().isEmpty())
        dj.thumb(false)
        assertNotNull(dj.state.thumbed!!.move)
        output.until = 1e9
        until("it is kept with its thumb") { thumbs().lastOrNull() == DjMix.Rating.DOWN }
        assertTrue("the song has none", store.history.ratedSongs().isEmpty())
        val m = store.history.recent().last()
        assertEquals(1.0, m.traits.getValue(Traits.move(m.move)), 0.0)
        assertEquals(DjTaste.of(emptyList()).learned().thumbs + 1, store.history.learned().thumbs)
    }

    /** What is written aside, is. */
    private fun rated() = store.history.ratedSongs()[library[0].id]

    @Test fun `down twice before any mix takes it back, and the song has what it had`() {
        store.history.rateSong(library[0], DjMix.Rating.UP)
        begun()
        dj.thumb(false)
        assertEquals(Thumbed(up = false, move = null), dj.state.thumbed)
        until("down") { rated() == DjMix.Rating.DOWN }
        dj.thumb(false)
        assertTrue("there is no mix to blame", dj.state.thumbed!!.undone && !dj.state.thumbed!!.bad)
        until("liked as before") { rated() == DjMix.Rating.UP }
        // Up takes a thumb down back, too.
        dj.thumb(false)
        until("down") { rated() == DjMix.Rating.DOWN }
        dj.thumb(true)
        assertTrue(dj.state.thumbed!!.undone)
        until("liked as before") { rated() == DjMix.Rating.UP }
        // After the few seconds it is a new thumb, not a second one.
        dj.thumb(false)
        shadowOf(Looper.getMainLooper()).idleFor(DjPlayback.TAKE_BACK_MS, TimeUnit.MILLISECONDS)
        assertNull(dj.state.thumbed)
        dj.thumb(false)
        assertEquals(Thumbed(up = false, move = null), dj.state.thumbed)
        until("down") { rated() == DjMix.Rating.DOWN }
    }

    /** Plays into the first mix, over which the output then stands. */
    private fun intoTheMix() {
        begun()
        output.until = 1e9
        until("a mix") { dj.state.mixing }
        output.until = output.frames.toDouble() / DjPlayback.RATE
    }

    @Test fun `down twice in a mix - it was badly made, up takes it back`() {
        intoTheMix()
        dj.thumb(false)
        assertFalse(dj.state.thumbed!!.bad)
        dj.thumb(false)
        val t = dj.state.thumbed!!
        assertTrue("$t", t.bad && !t.undone && !t.up && t.move != null)
        dj.thumb(false)
        assertEquals("a third press changes nothing", t, dj.state.thumbed)
        output.until = 1e9
        until("kept as its own kind") { thumbs().lastOrNull() == DjMix.Rating.BAD_MIX }
        output.until = output.frames.toDouble() / DjPlayback.RATE
        assertEquals(1, store.history.learned().badMixes)
        assertTrue("no song has a thumb", store.history.ratedSongs().isEmpty())
    }

    @Test fun `down twice long after a mix - the song keeps what it had, the mix is blamed, and up undoes all of it`() {
        intoTheMix()
        output.until = 1e9
        until("over") { !dj.state.mixing && store.history.recent().isNotEmpty() }
        dj.pause()
        until("paused") { !dj.state.playing }
        val song = dj.state.now!!.song
        store.history.rateSong(song, DjMix.Rating.UP)
        val mix = store.history.recent().first().id
        fun ofMix() = store.history.recent().first { it.id == mix }.rating
        shadowOf(Looper.getMainLooper()).idleFor(DjPlayback.SOON_SECONDS + 1L, TimeUnit.SECONDS)
        dj.thumb(false)
        assertNull("for the song", dj.state.thumbed!!.move)
        until("down") { store.history.ratedSongs()[song.id] == DjMix.Rating.DOWN }
        dj.thumb(false)
        assertTrue(dj.state.thumbed!!.bad && dj.state.thumbed!!.move != null)
        until("the mix is blamed") { ofMix() == DjMix.Rating.BAD_MIX }
        until("the song is still liked") { store.history.ratedSongs() == mapOf(song.id to DjMix.Rating.UP) }
        dj.thumb(true)
        assertTrue(dj.state.thumbed!!.undone)
        until("nothing is left of it") { ofMix() == DjMix.Rating.NONE && store.history.ratedSongs() == mapOf(song.id to DjMix.Rating.UP) }
    }

    @Test fun `what was on the phone at first is not new, though never played`() {
        begun()
        until("a is remembered") { library[0].id in store.heard.all() }
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        assertFalse(dj.state.new)
        assertTrue(store.history.newOnes(library).isEmpty())
    }

    @Test fun `next up - others to choose from, not this one, and any song at all`() {
        begun()
        until("offers") { dj.state.upNext.size == 3 }
        assertEquals(listOf("b", "c", "d"), dj.state.upNext.map { it.song.title })
        assertEquals(listOf(true, false, false), dj.state.upNext.map { it.planned })
        assertEquals(124.0, dj.state.upNext[1].bpm!!, 0.1)
        dj.choose(library[2].id)
        until("c is next") { dj.state.next?.song?.title == "c" && dj.state.nextReady }
        until("offers again") { dj.state.upNext.firstOrNull()?.song?.title == "c" }
        dj.notThis(library[2].id)
        until("another is next") { dj.state.nextReady && dj.state.next?.song?.title != "c" }
        until("kept") { store.history.taste().of(library[0].id, library[2].id) > 5 }
        until("offers without it") { dj.state.upNext.isNotEmpty() }
        assertFalse(dj.state.upNext.any { it.song.title == "c" })
        assertTrue(dj.playNext(library[3]))
        until("d is next") { dj.state.next?.song?.title == "d" && dj.state.nextReady }
        assertFalse("it plays already", dj.playNext(library[0]))
        output.until = 1e9
        until("d plays") { dj.state.now?.song?.title == "d" }
    }

    @Test fun `chosen after a push, it is mixed at a good place and not cut`() {
        begun()
        output.until = 3.0
        until("a few seconds in") { dj.state.position > 2.5 }
        dj.mixNow()
        dj.playNext(library[2])
        until("c is ready") { dj.state.nextReady && dj.state.next?.song?.title == "c" }
        until("the countdown") { !dj.state.untilOver.isNaN() }
        assertEquals(MixPlace.PHRASE, dj.state.place)
    }

    private fun titles() = dj.state.now?.song?.title

    @Test fun `next again changes at once, and says nothing of the mix`() {
        begun()
        output.until = 3.0
        until("a few seconds in") { dj.state.position > 2.5 }
        dj.mixNow()
        assertTrue(dj.state.asked && !dj.state.atOnce)
        dj.mixNow()
        assertTrue(dj.state.atOnce)
        output.until = 3.2
        until("b, without waiting") { titles() == "b" }
        assertFalse(dj.state.asked || dj.state.atOnce || dj.state.mixing)
        // Pushed once too often: b was what was meant.
        dj.mixNow()
        until("c is ready") { dj.state.next?.song?.title == "c" && dj.state.nextReady }
        assertFalse(dj.state.asked)
        assertTrue("no mix was made", store.history.recent().isEmpty())
        assertTrue(hints().isEmpty())
        // Later it is for the one after, and skipping b so soon says a little of b.
        shadowOf(Looper.getMainLooper()).idleFor(DjPlayback.MEANT_MS, TimeUnit.MILLISECONDS)
        dj.mixNow()
        assertTrue(dj.state.asked && !dj.state.atOnce)
        until("a hint about b") { hints() == listOf(Traits.song(library[1].id)) }
    }

    /** What was hinted at, by its traits. */
    private fun hints(): List<String> = temp.root.walk().filter { it.name.endsWith("-thumbs") }.flatMap { DjThumbs(it).all() }.filter { it.key.startsWith(Thumb.HINT) }.flatMap { it.traits.keys }.toList()

    @Test fun `next again while the song is still being fetched changes the moment it is there`() {
        val hold = java.util.concurrent.CountDownLatch(1)
        dj.release()
        dj = DjPlayback(songs, store, { s, started, stop -> if (s.title == "b") hold.await(); decoder.decode(s, started, stop) }, output, focus, Handler(Looper.getMainLooper()), { SongOrder.Lead.LISTED }, MixStyle.QUICK, random = Random(1))
        dj.start("all")
        until("b is on its way") { dj.state.next?.song?.title == "b" }
        output.until = 1.0
        dj.mixNow()
        dj.mixNow()
        assertTrue(dj.state.asked && dj.state.atOnce && !dj.state.nextReady)
        assertEquals("a", titles())
        hold.countDown()
        trickle = true // it plays on, as a real one does: a full output would never get to the order
        until("b") { titles() == "b" }
        assertTrue("at once, not at the end of a: ${output.frames.toDouble() / DjPlayback.RATE}", output.frames < 25 * DjPlayback.RATE)
        assertTrue(store.history.recent().isEmpty())
    }

    @Test fun `next in a mix ends it, and once the new song leads it is for the one after`() {
        begun()
        trickle = true // no further than the moment waited for
        until("a mix") { dj.state.mixing }
        trickle = false
        assertNotNull("a still leads", dj.state.next)
        dj.mixNow()
        output.until += 0.2
        until("b by itself") { titles() == "b" && !dj.state.mixing }
        assertTrue(hints().isEmpty())
        until("c is ready") { dj.state.nextReady }
        dj.style(MixStyle.LONG)
        trickle = true // no further than the moment waited for
        until("c leads") { titles() == "c" && dj.state.mixing }
        trickle = false
        shadowOf(Looper.getMainLooper()).idleFor(DjPlayback.MEANT_MS, TimeUnit.MILLISECONDS)
        assertTrue(dj.state.mixing)
        dj.mixNow()
        assertTrue("for d, and the mix goes on", dj.state.asked && !dj.state.atOnce && dj.state.mixing)
        dj.mixNow()
        trickle = true
        until("d at once") { titles() == "d" }
        assertFalse(dj.state.asked)
    }

    @Test fun `next just after the new song took the lead ends the mix and skips nothing`() {
        dj.style(MixStyle.LONG)
        begun()
        trickle = true // no further than the moment waited for
        until("b leads") { titles() == "b" }
        trickle = false
        assertTrue(dj.state.mixing)
        dj.mixNow()
        output.until += 0.3
        until("the mix is over") { !dj.state.mixing }
        assertEquals("b", titles())
        assertFalse(dj.state.asked)
    }

    @Test fun `mix now, and the last song comes back`() {
        begun()
        assertEquals("b", dj.state.next!!.song.title)
        output.until = 3.0
        until("a few seconds in") { dj.state.position > 2.5 }
        dj.mixNow()
        assertTrue(dj.state.asked)
        until("the countdown") { dj.state.untilOver > 3 }
        assertEquals(MixPlace.PHRASE, dj.state.place)
        output.until = 40.0
        until("b") { dj.state.now?.song?.title == "b" }
        until("mix over, next ready") { !dj.state.mixing && dj.state.nextReady }
        assertFalse(dj.state.asked)
        assertEquals("a", dj.state.last!!.song.title)
        // Past its first seconds "previous" is this song's start.
        output.until = output.frames / 48_000.0 + 10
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

    @Test fun `songs marked never are left out`() {
        val b = library[1]
        store.fixes.put(b.id, DjSongFix(weight = DjSongFix.Weight.NEVER))
        val q = DjQueue(library, SongOrder.Lead.LISTED, { store.fixes.get(it.id).weight }) { null }
        q.started(library[0])
        assertEquals(library[2], q.next())
        repeat(40) { assertNotEquals(b, q.any(Random(it))) }
        assertTrue("by hand it can be chosen", q.picks(null, "").any { it.song == b })
        assertEquals("all of them never: then they are all there is", library[0], DjQueue(library, SongOrder.Lead.LISTED, { DjSongFix.Weight.NEVER }) { null }.next())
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

    @Test fun `it goes on with a song where another player was in it`() {
        fun over(id: String, ms: Long, ago: Long, playing: Boolean) { val now = android.os.SystemClock.elapsedRealtime(); Dj.over = Dj.TakeOver("dj:take:7", id, ms, now - ago, playing) }
        val p = DjPlayer(dj)
        fun play(id: String = "dj:take:7") { p.setMediaItem(MediaItem.Builder().setMediaId(id).build()); p.play() }
        over(library[2].id, 12_000, 3_000, playing = true)
        play()
        until("c") { titles() == "c" }
        assertEquals("three seconds on from its last word", 15.0, dj.state.position, 0.5)
        val at = output.frames.toDouble() / DjPlayback.RATE
        output.until = at + 2
        until("it plays from there") { dj.state.position > 16 }
        assertTrue("${dj.state.position}", dj.state.position < 18.5)
        assertNull("used once", Dj.takeOver("dj:take:7"))
        trickle = true
        over(library[2].id, 12_000, 3_000, playing = false)
        play()
        until("paused there") { titles() == "c" && dj.state.position in 11.9..14.0 }
        over(library[2].id, 39_500, 0, playing = true)
        play()
        until("not into its end") { titles() == "c" && dj.state.position in 29.0..32.0 }
        over("content://gone", 12_000, 0, playing = true)
        play()
        until("not a place in another song") { titles() == "a" && dj.state.position < 5 }
        // Its own start never came: another one is not for it, and neither is one long after.
        for (other in listOf("dj:play", "dj:play:all", "dj:take:8")) {
            over(library[2].id, 12_000, 0, playing = true)
            play(other)
            assertNull(other, Dj.over)
            until("the list's own first, after $other") { titles() == "a" && dj.state.position < 5 }
        }
    }

    @Test fun `the song another player plays, only by title, artist and length`() {
        val songs = listOf(library[0].copy(title = "Night Drive", artist = "The Synthwaves", seconds = 200.0), library[1].copy(title = "Night Drive", artist = null, seconds = 0.0))
        fun find(title: String, by: String, s: Double) = Dj.find(songs, title, by, s) { 180.0 }?.let(songs::indexOf)
        assertEquals(0, find("night drive ", "The Synthwaves", 201.4))
        assertEquals(0, find("Night Drive", "The Synthwaves · Neon", 199.0))
        assertNull(find("Night Drive", "The Synthwaves", 204.0))
        assertNull(find("Night Drive", "The Synthwaves Live", 200.0))
        assertNull(find("Night Drive (Live)", "The Synthwaves", 200.0))
        assertEquals("a file without tags, by the length it was decoded to", 1, find("Night Drive", "", 181.0))
        assertNull(find("Night Drive", "Someone", 181.0))
        assertNull(find("", "", 180.0))
        assertNull("its length is not known", find("Night Drive", "The Synthwaves", 0.0))
        assertNull(Dj.find(songs.drop(1), "Night Drive", "", 180.0) { null })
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
        output.until = 40.0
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

    @Test fun `the session offers next in a mix and before there is a next song`() {
        val p = DjPlayer(dj)
        assertFalse("nothing plays", p.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        dj.start("all")
        until("a") { dj.state.now != null }
        assertTrue(p.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        until("ready") { dj.state.nextReady }
        trickle = true // no further than the moment waited for
        until("a mix") { dj.state.mixing }
        trickle = false
        assertEquals("a", p.mediaMetadata.title)
        assertTrue(p.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        p.seekToNext()
        output.until += 0.2
        until("b by itself") { p.mediaMetadata.title == "b" && !dj.state.mixing }
        // Nothing is next in the list for a moment, and it still arrives.
        shadowOf(Looper.getMainLooper()).idleFor(DjPlayback.MEANT_MS, TimeUnit.MILLISECONDS)
        p.seekToNext()
        assertTrue(dj.state.asked)
        p.release()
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
        assertFalse(DjCheck.work(library, fresh, hears(decoder)) { fresh.has(library[0].id) })
        assertEquals(DjCheckState(true, 1, 3, 0, checking = library[0].id), DjCheck.state.value.copy(lastChecked = null, secondsLeft = null))
        assertTrue(DjCheck.work(library, fresh, hears(decoder)) { false })
        assertEquals(DjCheckState(true, 3, 0, 1, checking = library[3].id), DjCheck.state.value.copy(lastChecked = null, secondsLeft = null))
        assertTrue(DjCheck.state.value.lastChecked!! > 0)
        assertEquals(CantMix.UNREADABLE, fresh.why(library[1].id))
        DjCheck.running(false)
        assertNull(DjCheck.state.value.checking)
        assertEquals(122.0, fresh.get(library[0].id)!!.grid!!.bpm, 0.1)
    }

    @Test fun `a song our look breaks off on is not tried again, still plays, and can be tried again by hand`() {
        val fresh = AnalysisStore(File(temp.root, "c"))
        val bad = object : Pcm by MemoryPcm(FloatArray(2 * 48_000)) { override fun read(from: Long, into: FloatArray, at: Int, frames: Int) = error("no") }
        var tried = 0
        val d = DjDecoder { _, _, _ -> tried++; Decoded(bad, null) }
        val one = library.take(1)
        assertTrue(DjCheck.work(one, fresh, hears(d)) { false })
        assertTrue(DjCheck.work(one, fresh, hears(d)) { false })
        assertEquals(1, tried)
        assertEquals(DjCheckState(true, 0, 0, 1, checking = one[0].id), DjCheck.state.value.copy(lastChecked = null, secondsLeft = null))
        assertEquals(CantMix.FAILED, fresh.why(one[0].id))
        assertFalse(fresh.isBad(one[0].id))
        fresh.forget(one[0].id)
        assertTrue(DjCheck.work(one, fresh, hears(decoder)) { false })
        assertTrue(fresh.has(one[0].id))
        DjCheck.running(false)
    }

    @Test fun `the library says where each song stands`() {
        val dir = File(temp.root, "d")
        val fresh = AnalysisStore(dir)
        assertNull(fresh.lastLooked)
        assertTrue(DjCheck.work(library.take(1), fresh, hears(decoder)) { false })
        fresh.markBad(library[1].id, CantMix.PROTECTED)
        val l = DjLibrary.entries(library, fresh, library[2].id)
        assertEquals(listOf(DjEntry.Status.READY, DjEntry.Status.CANT_MIX, DjEntry.Status.CHECKING, DjEntry.Status.TO_CHECK), l.map { it.status })
        assertEquals(122.0, l[0].facts!!.bpm!!, 0.1)
        assertTrue(l[0].facts!!.sure)
        assertEquals(CantMix.PROTECTED, l[1].why)
        // Marked by a version that kept no reasons; found by an older finder; damaged.
        File(dir, "${library[1].id}.bad").writeText("")
        assertEquals(CantMix.UNKNOWN, fresh.why(library[1].id))
        assertTrue(fresh.isBad(library[1].id))
        val f = File(dir, library[0].id)
        f.writeBytes(f.readBytes().also { it[3] = 99 })
        assertFalse(fresh.has(library[0].id))
        f.writeBytes(byteArrayOf(1))
        assertEquals(DjEntry.Status.TO_CHECK, DjLibrary.entries(library, fresh, null)[0].status)
        assertTrue(DjCheck.work(library.take(1), fresh, hears(decoder)) { false })
        assertTrue(fresh.has(library[0].id))
        DjCheck.running(false)
    }

    @Test fun `a check asked for takes over from the one at the charger`() {
        val t = CheckTurns()
        assertTrue(t.join(false))
        t.begin(false)
        assertFalse(t.givesWay(false))
        assertTrue(t.join(true))
        assertTrue(t.givesWay(false))
        assertFalse(t.givesWay(true))
        val asked = Thread { t.begin(true) }.apply { start() }
        Thread.sleep(50)
        assertTrue("waits for the other", asked.isAlive)
        t.end(false)
        asked.join(5000)
        assertFalse(asked.isAlive)
        assertFalse("the charger's one stays away meanwhile", t.join(false))
        t.end(true)
        assertTrue(t.join(false))
        t.end(false)
    }

    @Test fun `check now asks Android for it at once, and stops`() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val jobs = app.getSystemService(android.app.job.JobScheduler::class.java)
        DjCheck.checkNow(app)
        assertEquals(DjCheckNowService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        // Where that may not run, as a job.
        DjCheck.asJob(app)
        val j = jobs.getPendingJob(DjCheck.NOW)!!
        assertFalse(j.isRequireCharging)
        assertEquals(0, j.maxExecutionDelayMillis)
        DjCheck.stopNow(app)
        assertNull(jobs.getPendingJob(DjCheck.NOW))
        // What is left is for a later charge, not the minute after; it outlives a restart of the phone.
        val later = jobs.getPendingJob(DjCheck.NOW - 1)!!
        assertTrue(later.isRequireCharging && later.isPersisted && later.minLatencyMillis > 0)
        DjCheck.pause(app, true)
        assertNull("paused: nothing at the charger", jobs.getPendingJob(DjCheck.NOW - 1))
        DjCheck.schedule(app)
        assertNull(jobs.getPendingJob(DjCheck.NOW - 1))
        assertTrue(DjCheck.state.value.paused)
        DjCheck.pause(app, false)
        assertFalse(DjCheck.state.value.paused)
        assertTrue(jobs.getPendingJob(DjCheck.NOW - 1)!!.minLatencyMillis == 0L)
    }

    @Test fun `the songs wanted first are looked at first, the older finder's last`() {
        val fresh = AnalysisStore(File(temp.root, "e"))
        val day = 24 * 3600_000L
        val now = 2_000_000_000_000
        fun song(t: String, days: Int) = DjSong(Uri.parse("content://test/$t"), t, null, 100.0, "${(now - days * day) / 1000}/5")
        val old = song("old", 400); val new = song("new", 2); val newer = song("newer", 1); val liked = song("liked", 400)
        val never = song("never", 1); val next = song("next", 400); val again = song("again", 1); val done = song("done", 1); val bad = song("bad", 1)
        fresh.fixes.put(liked.id, DjSongFix(weight = DjSongFix.Weight.MORE))
        fresh.fixes.put(never.id, DjSongFix(weight = DjSongFix.Weight.NEVER))
        for (s in listOf(again, done)) fresh.put(s.id, store.get(library[0].id)!!)
        File(temp.root, "e/${again.id}").let { f -> f.writeBytes(f.readBytes().also { it[3] = 1 }) }
        fresh.markBad(bad.id, CantMix.PROTECTED)
        val l = DjCheck.order(listOf(again, never, old, new, bad, liked, newer, done, next), fresh, listOf(next.id), now)
        assertEquals(listOf("next", "newer", "new", "liked", "old", "never", "again"), l.map { it.title })
    }

    @Test fun `a notice left by a run that was killed goes when the app starts, and a failed run is tried again`() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val notices = shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        File(app.noBackupFilesDir, "dj").mkdirs()
        DjCheckNotice(app).show(DjCheckState(known = true, ready = 3, toCheck = 5))
        assertNotNull(notices.getNotification(DjCheckNotice.ID))
        DjCheck.wake(app)
        assertNull(notices.getNotification(DjCheckNotice.ID))
        assertFalse(DjCheck.attempt { error("no") })
        assertFalse("no memory left", DjCheck.attempt { throw OutOfMemoryError() })
        assertTrue(DjCheck.attempt { true })
    }

    @Test fun `two at a time find the same, and stop at once`() {
        val fresh = AnalysisStore(File(temp.root, "f"))
        broken.clear()
        assertTrue(DjCheck.work(library, fresh, hears(decoder), threads = 2) { false })
        assertTrue(library.all { fresh.full(it.id) })
        assertEquals(0, DjCheck.state.value.toCheck)
        val none = AnalysisStore(File(temp.root, "g"))
        val slow = DjListener { _, stop -> while (!stop()) Thread.sleep(5); Listened(null, null) }
        val halt = java.util.concurrent.atomic.AtomicBoolean()
        val t = Thread { assertFalse(DjCheck.work(library, none, slow, threads = 2) { halt.get() }) }.apply { start() }
        Thread.sleep(50)
        halt.set(true)
        t.join(2000)
        assertFalse(t.isAlive)
        assertTrue("nothing is held against them", library.all { none.why(it.id) == null })
        DjCheck.running(false)
    }

    @Test fun `leftovers of a crash are swept`() {
        val d = temp.newFolder("dj")
        File(d, "deck1.pcm").writeText("x")
        File(d, "other").writeText("x")
        DecodedSong.sweep(d)
        assertEquals(listOf("other"), d.list()!!.toList())
        DecodedSong.sweep(File(d, "none"))
    }

    // ---- storage ----

    /** Songs handed out, and which of them are still held. */
    private inner class Counted(val inner: Pcm) : Pcm by inner {
        private var users = 1
        @Synchronized override fun keep() { assertTrue("kept after it was freed", users > 0); users++ }
        @Synchronized override fun close() { assertTrue("closed twice", users > 0); if (--users == 0) held.remove(this) }
        override fun read(at: Long, dst: FloatArray, dstFrame: Int, n: Int) { if (this !in held) late = true; inner.read(at, dst, dstFrame, n) }
    }
    private val held = ConcurrentHashMap.newKeySet<Counted>()
    @Volatile private var made = 0
    @Volatile private var most = 0
    @Volatile private var late = false

    private fun counting(pcm: (DjSong) -> Pcm) {
        dj.release()
        val counted = DjDecoder { s, started, _ ->
            val c = Counted(pcm(s)).also { held += it }
            made++
            most = maxOf(most, held.size)
            started(c)
            Decoded(c, null)
        }
        dj = DjPlayback(songs, store, counted, output, focus, Handler(Looper.getMainLooper()), { SongOrder.Lead.LISTED }, MixStyle.QUICK, random = Random(1))
    }

    @Test fun `a long drive holds three songs at most, and none at the end`() {
        counting { MemoryPcm(sound.getValue(it.title).sound) }
        output.until = 1e9
        dj.start("all")
        until("twelve songs", 60) { made >= 12 }
        assertTrue("held $most at once", most <= 3)
        dj.stop()
        until("all freed") { held.isEmpty() }
        assertFalse("nothing is read once it is freed", late)
    }

    @Test fun `the files of a long drive stay few and small`() {
        val dir = temp.newFolder("songs")
        fun open() = File("/proc/self/fd").listFiles().orEmpty().count { runCatching { java.nio.file.Files.readSymbolicLink(it.toPath()).toString() }.getOrDefault("").startsWith(dir.path) }
        dj.release()
        var n = 0
        val real = DjDecoder { s, started, _ ->
            val x = sound.getValue(s.title).sound
            val d = DecodedSong(dir, x.size / 2L).apply { for (i in 0 until x.size / 2) add(x[2 * i], x[2 * i + 1]); finish() }
            n++
            started(d)
            Decoded(d, null)
        }
        dj = DjPlayback(songs, store, real, output, focus, Handler(Looper.getMainLooper()), { SongOrder.Lead.LISTED }, MixStyle.QUICK, random = Random(1))
        output.until = 1e9
        dj.start("all")
        var worst = 0
        until("ten songs", 60) { worst = maxOf(worst, open()); n >= 10 }
        assertTrue("$worst files at once", worst in 1..3)
        assertEquals(0, dir.list()!!.size)
        dj.stop()
        until("no file left") { open() == 0 }
    }

    @Test fun `songs no longer wanted are freed too`() {
        counting { MemoryPcm(sound.getValue(it.title).sound) }
        // One is playing already, its audio thread at the full output, when the others come.
        dj.start("all")
        until("the output is full") { output.blocked }
        trickle = true // from here it plays on, as a real one does: the thread gets to its orders
        repeat(4) { dj.start("all"); if (it % 2 == 0) shadowOf(Looper.getMainLooper()).idle() }
        until("ready") { dj.state.nextReady }
        until("only this round's") { held.size <= 2 }
        trickle = false
        output.until = 8.0
        until("in") { dj.state.position > 6 }
        // The audio thread waits at the output now, on any machine; then the output drains, as a real one always does.
        until("the output is full") { output.frames >= output.until * DjPlayback.RATE }
        output.until = 1e9
        focus.refuse = true
        dj.start("all") // refused: no sound at all
        until("off") { !dj.state.on }
        until("all freed") { held.isEmpty() }
        assertFalse(late)
    }

    // ---- a song that ran out ----

    private var gate = java.util.concurrent.Semaphore(0)

    /** The first song has ended and the second is still being fetched. */
    private fun ranOut() {
        dj.release()
        val mine = java.util.concurrent.Semaphore(0).also { gate = it }
        val slow = DjDecoder { s, started, c -> if (s.title != "a") mine.acquire(); decoder.decode(s, started, c) }
        dj = DjPlayback(songs, store, slow, output, focus, Handler(Looper.getMainLooper()), { SongOrder.Lead.LISTED }, MixStyle.QUICK, random = Random(1))
        output.until = 1e9
        dj.start("all", library[0].id)
        until("ran out", 25) { dj.state.now != null && !dj.state.playing }
    }

    @Test fun `it ran out, and the next song starts when it comes`() {
        ranOut()
        gate.release(9)
        until("b") { dj.state.playing && dj.state.now?.song?.title == "b" }
    }

    @Test fun `it ran out and was paused - the next song only waits`() {
        for (stop in listOf<() -> Unit>({ dj.pause() }, { focus.lost(false) })) {
            ranOut()
            stop()
            val loud = output.loud
            gate.release(1)
            until("ready") { dj.state.nextReady }
            shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.SECONDS)
            Thread.sleep(100)
            assertFalse(dj.state.playing)
            assertEquals("not a sound", loud, output.loud)
            dj.resume()
            until("b, on play") { dj.state.playing && dj.state.now?.song?.title == "b" }
        }
    }

    @Test fun `it ran out during a call - on after it`() {
        ranOut()
        focus.lost(true)
        gate.release(9)
        until("ready") { dj.state.nextReady }
        assertFalse(dj.state.playing)
        focus.back()
        until("b") { dj.state.playing && dj.state.now?.song?.title == "b" }
    }

    // ---- the two decks ----

    private var parked = true
    private val decks get() = dj.state.decks!!
    private fun byName(t: String) = library.first { it.title == t }

    private fun opened() {
        trickle = true
        begun()
        dj.desk.parked = { parked }
        assertTrue(dj.desk.open())
        until("open") { dj.state.decks?.a?.song != null }
    }

    @Test fun `two decks take over what plays, and only while parked`() {
        begun()
        dj.desk.parked = { false }
        assertFalse(dj.desk.open())
        assertNull(dj.state.decks)
        opened()
        assertEquals("a", decks.a.song!!.title)
        assertEquals("the next song is on the other deck", "b", decks.b.song!!.title)
        assertTrue(decks.a.playing && !decks.b.playing && dj.state.playing)
        assertEquals("a", dj.state.now!!.song.title)
        until("beats known") { decks.a.sure && decks.b.sure }
        // Moving: every control is refused, whatever the screen says.
        parked = false
        dj.desk.fade(4); dj.desk.playPause(Side.B); dj.desk.load(Side.B, byName("c")); dj.desk.pick(Side.B); dj.desk.tempo(Side.A, 3); dj.desk.eq(Side.A, Band.LOW, -5)
        dj.desk.browse(Side.B, "") { throw AssertionError("a list while moving") }
        shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
        Thread.sleep(50)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0.0, decks.fader, 0.0)
        assertFalse(decks.b.playing || decks.b.waiting)
        assertNull(decks.b.loading)
        assertEquals(Side.A, decks.picked)
        assertEquals(1f, decks.a.low, 0f)
    }

    @Test fun `mixing by hand, then driving off in the middle of it`() {
        opened()
        until("beats known") { decks.a.sure && decks.b.sure }
        dj.desk.pick(Side.B)
        dj.desk.playPause(Side.B)
        until("waits for the beat") { decks.b.waiting || decks.b.playing }
        until("both") { decks.a.playing && decks.b.playing && decks.locked }
        dj.desk.fade(8)
        until("faded") { decks.fader == 0.4 }
        assertEquals("a", dj.state.now!!.song.title)
        assertEquals(decks.a.bpm!!, decks.b.bpm!!, 0.4)
        parked = false
        dj.desk.close()
        until("Auto DJ mixes on") { dj.state.decks == null && dj.state.mixing && dj.state.next?.song?.title == "b" }
        assertTrue(dj.state.playing)
        until("b alone, and another song fetched") { dj.state.now!!.song.title == "b" && !dj.state.mixing && dj.state.nextReady }
        assertTrue(dj.state.playing)
        assertEquals("a", dj.state.last!!.song.title)
    }

    @Test fun `a song put on by hand`() {
        opened()
        dj.desk.load(Side.B, byName("d"))
        assertEquals("d", decks.b.loading?.title)
        until("d") { decks.b.song?.title == "d" && decks.b.loading == null && decks.b.sure }
        assertFalse("it waits for play", decks.b.playing)
        broken += "c"
        dj.desk.load(Side.B, byName("c"))
        until("said") { decks.problem == DjProblem.NOTHING_PLAYS }
        assertEquals("what was there stays", "d", decks.b.song!!.title)
        full = true
        dj.desk.load(Side.B, byName("b"))
        until("said") { decks.problem == DjProblem.NO_SPACE }
        // One deck plays: driving off, it plays on, and the other song comes next.
        dj.desk.close()
        until("next is d") { dj.state.nextReady && dj.state.next?.song?.title == "d" }
        assertTrue(dj.state.playing && dj.state.now!!.song.title == "a")
    }

    @Test fun `everything paused by hand stays paused when driving off`() {
        opened()
        dj.desk.playPause(Side.A)
        until("paused") { !dj.state.playing }
        assertFalse("the sound is free for others", focus.held)
        dj.desk.close()
        until("back") { dj.state.decks == null && dj.state.next != null }
        output.until = 1e9
        val loud = output.loud
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        Thread.sleep(100)
        assertFalse(dj.state.playing)
        assertEquals("not a sound", loud, output.loud)
    }

    @Test fun `a call holds both decks, and they go on`() {
        opened()
        focus.lost(true)
        until("held") { !dj.state.playing }
        focus.back()
        until("on") { dj.state.playing && decks.a.playing }
        focus.lost(false)
        until("stopped") { !dj.state.playing }
        focus.back()
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertFalse(dj.state.playing)
        // Play from the phone's notification: the picked deck.
        dj.resume()
        until("plays") { decks.a.playing }
    }

    @Test fun `the list - best match first, and found by name`() {
        opened()
        until("beats known") { decks.a.sure }
        var list: List<DjPick>? = null
        dj.desk.browse(Side.B, "") { list = it }
        until("list") { list != null }
        assertEquals(setOf("b", "c", "d"), list!!.map { it.song.title }.toSet())
        assertTrue(list!!.all { it.match == DjPick.Match.BEST || it.match == DjPick.Match.GOOD })
        list = null
        dj.desk.browse(Side.B, "ARTIST  d") { list = it }
        until("found") { list != null }
        assertEquals(listOf("d"), list!!.map { it.song.title })
        assertEquals("beyonce senor", plain("Beyoncé SEÑOR"))
    }

    @Test fun `songs worked by hand are freed as well`() {
        counting { MemoryPcm(sound.getValue(it.title).sound) }
        opened()
        for (t in listOf("c", "d", "b")) { dj.desk.load(Side.B, byName(t)); until(t) { decks.b.song?.title == t && decks.b.loading == null } }
        until("two decks, two songs") { held.size == 2 }
        dj.desk.load(Side.B, byName("c"))
        dj.desk.close() // on its way: not wanted any more
        until("a and its next") { held.size == 2 && dj.state.nextReady }
        dj.stop()
        until("all freed") { held.isEmpty() }
        assertFalse(late)
    }

    private class NoMedia : net.prototux.aare.media.MediaHub {
        override val apps = kotlinx.coroutines.flow.MutableStateFlow<List<net.prototux.aare.media.MediaApp>>(emptyList())
        override val playback = kotlinx.coroutines.flow.MutableStateFlow<net.prototux.aare.media.PlaybackInfo?>(null)
        override fun select(app: net.prototux.aare.media.MediaApp) {}
        override fun playPause() {}
        override fun next() {}
        override fun previous() {}
        override fun pause() {}
        @androidx.compose.runtime.Composable override fun Screen(app: net.prototux.aare.media.MediaApp, driving: Boolean, modifier: androidx.compose.ui.Modifier) {}
        override fun release() {}
    }

    /** From the car's own word to the decks: moving, unknown, passenger mode, and the car gone. */
    @Test fun `the car's word gates the decks`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val settings = net.prototux.aare.Settings(context)
        fun car() = net.prototux.aare.host.CarRuntime(context, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined + kotlinx.coroutines.Job()), settings, NoMedia(), ownsMedia = false, primary = true)
        val car = car()
        trickle = true
        begun()
        Dj.playback = dj
        dj.desk.parked = { Dj.parked() }
        try {
            assertFalse("no car", dj.desk.open())
            car.start()
            assertFalse("no word from it", dj.desk.open())
            settings.ignoreDriving = true
            car.carDriving(true)
            assertFalse("moving, passenger mode or not", dj.desk.open())
            car.carDriving(false)
            assertTrue(dj.desk.open())
            until("open") { decks.a.song != null }
            car.carDriving(true)
            assertNull("at once", dj.state.decks)
            until("on") { dj.state.playing && dj.state.nextReady }
            car.carDriving(false)
            assertNull("not back by themselves", dj.state.decks)
            assertTrue(dj.desk.open())
            until("open") { decks.a.song != null }
            car.stop()
            assertNull("the car is gone", dj.state.decks)
            until("on") { dj.state.playing && dj.state.nextReady }
        } finally {
            car.stop()
            settings.ignoreDriving = false
            Dj.playback = null
        }
    }

    /** Set on the phone while it plays: the next mix has it, without a new start. */
    @Test fun `a style set on the phone counts from the next mix`() {
        val settings = net.prototux.aare.Settings(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>())
        settings.djStyle = MixStyle.QUICK
        Dj.followStyle(settings, dj)
        try {
            begun()
            output.until = 2.0
            until("planned") { dj.state.position > 1 && dj.state.untilMix > 0 }
            val round = dj.state.now!!.number
            val quick = dj.state.position + dj.state.untilMix
            settings.djStyle = MixStyle.LONG
            System.gc()
            until("told") { dj.state.style == MixStyle.LONG }
            output.until = 3.0
            until("planned anew: a long mix starts earlier") { dj.state.position + dj.state.untilMix < quick - 1 }
            assertEquals("the same song plays on", round, dj.state.now!!.number)
        } finally {
            Dj.close()
        }
        settings.djStyle = MixStyle.SMOOTH
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("let go of", MixStyle.LONG, dj.state.style)
    }
}

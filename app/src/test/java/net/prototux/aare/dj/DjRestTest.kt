package net.prototux.aare.dj

import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs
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

/** What the owner's own hand does: mix points, thumbs, sets, and hearing one mix. */
@RunWith(RobolectricTestRunner::class)
class DjRestTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var store: AnalysisStore
    @Before fun setUp() { store = AnalysisStore(File(temp.root, "dj")) }

    private fun paper(bpm: Double, key: Int = 21, drive: Float = 6f, full: Int = 16): SongAnalysis {
        val parts = listOf(Part.Kind.INTRO to 8, Part.Kind.VERSE to full, Part.Kind.PEAK to 16, Part.Kind.BREAK to 8, Part.Kind.PEAK to 16, Part.Kind.OUTRO to 8)
        val kinds = parts.flatMap { p -> List(p.second) { p.first } }
        val data = ByteArray(kinds.size * Bars.WIDTH) { i ->
            val on = kinds[i / Bars.WIDTH] == Part.Kind.VERSE || kinds[i / Bars.WIDTH] == Part.Kind.PEAK
            (when (i % Bars.WIDTH) { 0 -> if (on) 195 else 150; 1 -> if (on) 186 else 174; 2 -> if (on) 165 else 150; 3 -> if (on) 120 else 40; 4 -> 200; 5 -> 3; else -> 128 }).toByte()
        }
        var at = 0
        val list = parts.map { (k, bars) -> Part(k, at, 4 * bars, if (k == Part.Kind.PEAK) 10 else if (k == Part.Kind.VERSE) 8 else 4).also { at += 4 * bars } }
        val g = BeatGrid.steady(0.1, bpm)
        val end = g.timeAt(4 * kinds.size)
        return SongAnalysis(end + 0.2, 0.1, end, g, 1f, key, drive.toInt(), -13.5f, emptyList(), ByteArray(0), Bars(0, data), list, drive)
    }

    private fun songs(n: Int) = List(n) { DjSong(Uri.parse("content://t/$it"), "$it", "artist $it", 0.0, "1") }.onEachIndexed { i, s ->
        store.put(s.id, paper(118.0 + i % 7, 21, 1f + 9f * i / n))
    }

    @Test fun `mix points by hand are kept, and the mix goes by them`() {
        store.put("a", paper(124.0))
        store.put("b", paper(126.0))
        fun plan(from: Double = 0.0, soon: Soon = Soon.NO) = TransitionPlanner(store.get("a")!!, store.get("b")!!, MixStyle.SMOOTH).plan(from, soon = soon)!!
        val found = plan()
        // Bar 30 of the one and bar 20 of the other, or nearly.
        store.fixes.put("a", DjSongFix(mixOut = store.get("a")!!.grid!!.timeAt(121)))
        store.fixes.put("b", DjSongFix(mixIn = store.get("b")!!.grid!!.timeAt(79)))
        assertNotEquals(120, found.beatA)
        assertEquals(120 to 80, plan().run { beatA to beatB })
        // Past it, or asked for: the best place again, but still in at the point by hand.
        assertTrue(plan(from = 100.0).run { beatA > 120 && beatB == 80 })
        assertTrue(plan(from = 10.0, soon = Soon.GOOD_SPOT).beatA < 80)
        // Also with the speed put right: the same moment of the song.
        store.fixes.put("a", DjSongFix(0.5, mixOut = store.get("a")!!.mixOut))
        store.get("a")!!.let { a -> assertEquals(BeatGrid.steady(0.1, 124.0).timeAt(120), a.grid!!.timeAt(plan().beatA), 1.0) }
        // A point where nothing can be done with it does no harm.
        store.fixes.put("b", DjSongFix(mixIn = 9999.0))
        store.fixes.put("a", DjSongFix(mixOut = 9999.0))
        assertEquals(found.beatA to found.beatB, plan().run { beatA to beatB })
    }

    @Test fun `fixes written before there were mix points are still read`() {
        File(temp.root, "dj/fixes").mkdirs()
        File(temp.root, "dj/fixes/x").writeText("2.0 MORE")
        assertEquals(DjSongFix(2.0, DjSongFix.Weight.MORE), store.fixes.get("x"))
        val all = DjSongFix(0.5, DjSongFix.Weight.NEVER, 12.25, 200.5)
        store.fixes.put("x", all)
        assertEquals(all, store.fixes.get("x"))
        store.fixes.put("x", DjSongFix())
        assertFalse(File(temp.root, "dj/fixes/x").exists())
    }

    @Test fun `history keeps the last ones, the newest first, with their thumbs`() {
        repeat(DjHistory.KEEP + 5) { store.history.add(1000, "a$it", "b", Move.FILTER, 32) }
        val l = store.history.recent()
        assertEquals(DjHistory.KEEP, l.size)
        assertEquals("a${DjHistory.KEEP + 4}", l[0].from)
        assertEquals("each its own", l.size, l.map { it.id }.toSet().size)
        // Rated through another door, seen here.
        AnalysisStore(File(temp.root, "dj")).history.rate(l[1].id, DjMix.Rating.UP)
        assertEquals(DjMix.Rating.UP, store.history.recent(2)[1].rating)
        File(temp.root, "dj/history").appendText("nonsense\n1 2\n")
        assertEquals(DjHistory.KEEP, store.history.recent().size)
        store.history.clear()
        assertTrue(store.history.recent().isEmpty())
    }

    @Test fun `thumbs lean on the choices, and only so far`() {
        val surely = Traits.of(Move.CUT, 1) + (Traits.DOUBT to 0.0)
        val all = songs(12).map { SongOrder.Song(it.id, it.artist, store.get(it.id)!!.grid!!.bpm, 21, 5, store.get(it.id)!!.drive.toDouble()) }
        val first = SetPlanner().next(all.take(1), all.drop(1))!!
        store.history.add(1, all[0].id, first.id, Move.CUT, 1, surely)
        store.history.rate(store.history.recent()[0].id, DjMix.Rating.DOWN)
        val taste = store.history.taste()
        assertNotEquals(first, SetPlanner(liking = taste::of).next(all.take(1), all.drop(1)))
        assertEquals("the other way round is another change", 0.0, taste.of(first.id, all[0].id), 0.0)
        assertEquals("when nothing else is left it comes all the same", first, SetPlanner(liking = taste::of).next(all.take(1), listOf(first)))
        assertTrue(taste.lean().move(Move.CUT) in 0.05..0.2)
        repeat(200) { store.history.add(1, "x", "y", Move.CUT, 1, surely) }
        store.history.recent().forEach { store.history.rate(it.id, DjMix.Rating.DOWN) }
        assertTrue(store.history.taste().lean().cost(Move.CUT, 1, Spot.BAR) in 0.4..DjTaste.MOST)
    }

    @Test fun `a set goes the way its profile says, and lasts about as long as asked`() {
        val l = songs(40)
        fun set(p: DjProfile, minutes: Int, locked: Map<Int, String> = emptyMap()) = DjSets.plan(l, store, MixStyle.SMOOTH, p, minutes, locked)!!
        fun wild(s: DjPlan) = s.songs.map { store.get(it.id)!!.drive }
        for (p in DjProfile.entries) {
            val s = set(p, 30)
            assertEquals("$p", 30.0, s.seconds / 60, 2.5)
            assertEquals(s.songs.size - 1, s.mixes.size)
            assertEquals(s.songs.size, s.songs.toSet().size)
            s.mixes.forEachIndexed { i, m -> assertEquals(s.songs[i].id to s.songs[i + 1].id, m.from to m.to) }
        }
        val up = wild(set(DjProfile.BUILD_UP, 30))
        assertTrue("$up", up.takeLast(4).average() - up.take(4).average() > 4)
        assertTrue(wild(set(DjProfile.PARTY, 30)).average() - wild(set(DjProfile.CHILL, 30)).average() > 3)
    }

    @Test fun `locked songs stay in their places, never is left out, stop stops`() {
        val l = songs(30)
        store.fixes.put(l[3].id, DjSongFix(weight = DjSongFix.Weight.NEVER))
        store.markBad(l[4].id.also { store.forget(it) }, CantMix.UNREADABLE)
        val s = DjSets.plan(l, store, MixStyle.SMOOTH, DjProfile.STEADY, 60, mapOf(0 to l[29].id, 4 to l[0].id, 2 to "gone"))!!
        assertEquals(l[29], s.songs[0])
        assertEquals(l[0], s.songs[4])
        assertEquals(1, s.songs.count { it == l[0] })
        assertFalse(l[3] in s.songs || l[4] in s.songs)
        // The last place locked, in a set too short for it.
        assertEquals(l[7], DjSets.plan(l, store, MixStyle.SMOOTH, DjProfile.STEADY, 3, mapOf(6 to l[7].id))!!.songs[6])
        // More than there are.
        assertEquals(28, DjSets.plan(l, store, MixStyle.SMOOTH, DjProfile.PARTY, 600, emptyMap())!!.songs.size)
        var n = 0
        assertNull(DjSets.plan(l, store, MixStyle.SMOOTH, DjProfile.STEADY, 60, emptyMap()) { ++n > 5 })
        assertEquals(6, n)
        assertNull(DjSets.plan(emptyList(), store, MixStyle.SMOOTH, DjProfile.STEADY, 60, emptyMap()))
    }

    @Test fun `songs without a beat are in it, as fades`() {
        val l = List(6) { DjSong(Uri.parse("content://t/$it"), "$it", null, 180.0, "1") }
        val s = DjSets.plan(l, store, MixStyle.SMOOTH, DjProfile.STEADY, 9, emptyMap())!!
        assertEquals(3, s.songs.size)
        assertTrue(s.mixes.all { it.move == Move.FADE && it.beats == 0 && it.keyFrom == -1 })
    }

    @Test fun `sets are saved, replaced and deleted`() {
        val a = store.sets.put("Friday", "all", listOf("x", "y"), 400.0)!!
        val b = store.sets.put("Ö → 夜", DjSource.PICKED + "content://p", listOf("z"), 100.0)!!
        assertEquals(listOf(b, a), store.sets.all())
        assertNotNull(store.sets.put("Friday 2", "all", listOf("y"), 1.0, a.id))
        assertEquals("Friday 2" to listOf("y"), store.sets.get(a.id)!!.run { name to songs })
        assertNull(store.sets.get("../history"))
        assertTrue(DjSource.free(b.playId, store))
        assertFalse(DjSource.free(a.playId, store))
        store.sets.delete(b.id)
        assertEquals(1, store.sets.all().size)
        File(temp.root, "dj/sets/77").writeText("damaged")
        assertNull(store.sets.get("77"))
    }

    // ---- hearing one mix ----

    private val two by lazy { listOf(124.0, 126.0).mapIndexed { i, bpm -> MadeUpSongs.band(MadeUpSongs.steady(bpm, 32 * 5 + 1), DjPlayback.RATE, parts = intArrayOf(1, 2, 0, 2, 1), seed = i + 1L) } }
    private var closed = 0
    private var frames = 0L
    private var peak = 0f
    @Volatile private var slow = false
    private val output = object : DjOutput {
        override fun open(rate: Int) = true
        override fun write(x: FloatArray, frames: Int): Boolean { if (slow) Thread.sleep(5); this@DjRestTest.frames += frames; peak = maxOf(peak, x.maxOf { abs(it) }); return true }
        override val waiting = 0
        override fun rest() = Unit
        override fun close() { closed++ }
    }
    private var busy = false
    private var lose: (Boolean) -> Unit = {}
    private var held = false
    private var refuse = false
    private val focus = object : DjFocus {
        override fun take(lost: (Boolean) -> Unit, back: () -> Unit): Boolean { if (refuse) return false; lose = lost; held = true; return true }
        override fun leave() { held = false }
    }
    private val said = ArrayList<DjPreviewState>()
    private val pair = songs2()
    private fun songs2() = List(2) { DjSong(Uri.parse("content://p/$it"), "$it", null, 0.0, "1") }
    private var bad = false
    private val used = java.util.concurrent.atomic.AtomicInteger()
    private fun preview() = MixPreview(store, { s, _, _ ->
        if (bad && s == pair[1]) Decoded(null, SongDecoder.Problem.UNREADABLE)
        else { used.incrementAndGet(); val m = MemoryPcm(two[pair.indexOf(s)].sound); Decoded(object : Pcm by m { override fun close() { used.decrementAndGet() } }, null) }
    }, { output }, focus, Handler(Looper.getMainLooper()), { busy }) { said += it }

    private fun until(what: String, ok: () -> Boolean) {
        val end = System.nanoTime() + 60_000_000_000L
        while (!ok()) { assertTrue("never: $what $said", System.nanoTime() < end); shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS); Thread.sleep(2) }
    }
    @After fun quiet() { slow = false }
    private val what get() = said.lastOrNull()?.what

    @Test fun `one mix is heard, from a little before to a little after`() {
        val p = preview()
        p.play(pair[0], pair[1], MixStyle.SMOOTH)
        assertEquals(DjPreviewState.What.PREPARING, what)
        until("over") { what == DjPreviewState.What.OFF }
        val t = TransitionPlanner(store.get(pair[0].id)!!, store.get(pair[1].id)!!, MixStyle.SMOOTH).plan(0.0)!!
        val on = said.first { it.what == DjPreviewState.What.PLAYING }
        assertEquals(t.move to t.beats, on.move to on.beats)
        assertEquals(t.seconds + 16, frames / 48000.0, 1.0)
        assertTrue("$peak", peak in 0.2f..0.981f)
        assertTrue(said.map { it.progress }.max() > 0.9)
        assertEquals(1, closed)
        assertFalse(held)
        assertEquals("both songs let go", 0, used.get())
    }

    @Test fun `it makes way, and says when it can't`() {
        val p = preview()
        busy = true
        p.play(pair[0], pair[1], MixStyle.SMOOTH)
        assertEquals(DjPreviewState.What.BUSY, what)
        busy = false
        bad = true
        p.play(pair[0], pair[1], MixStyle.SMOOTH)
        until("failed") { what == DjPreviewState.What.FAILED }
        assertEquals(0, used.get())
        bad = false
        refuse = true
        said.clear()
        p.play(pair[0], pair[1], MixStyle.SMOOTH)
        until("refused") { what == DjPreviewState.What.FAILED }
        until("let go") { used.get() == 0 }
        assertEquals("not a sound", 0, frames)
        refuse = false
        slow = true
        fun playing() { p.play(pair[0], pair[1], MixStyle.SMOOTH); until("plays") { what == DjPreviewState.What.PLAYING && held } }
        playing()
        lose(true)
        assertEquals(DjPreviewState.What.OFF, what)
        playing()
        busy = true
        until("makes way") { what == DjPreviewState.What.BUSY }
        busy = false
        playing()
        // Another pair at once: the first is let go before the second begins.
        p.play(pair[1], pair[0], MixStyle.SMOOTH)
        until("the other") { what == DjPreviewState.What.PLAYING && said.last().from == pair[1].id }
        p.stop()
        assertEquals(DjPreviewState.What.OFF, what)
        until("let go") { used.get() == 0 }
        assertFalse(held)
    }
}

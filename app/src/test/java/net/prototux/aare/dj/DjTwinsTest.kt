package net.prototux.aare.dj

import android.net.Uri
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** One recording in several files, and songs that were played lately. */
@RunWith(RobolectricTestRunner::class)
class DjTwinsTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var store: AnalysisStore

    @Before fun setUp() { store = AnalysisStore(File(temp.root, "songs")) }

    /** What was compared once is kept for all stores: no test may use another's songs. */
    private fun uri(id: String) = Uri.parse("content://t/${temp.root.name}/$id")
    private fun song(id: String, title: String = id, artist: String = "x", seconds: Double = 0.0) = DjSong(uri(id), title, artist, seconds, "$id/1000")

    /** [seed]: how it runs. [late]: seconds of silence before it; [noise]: what another encoder did to it. */
    private fun heard(s: DjSong, seed: Int, seconds: Double = 200.0, bpm: Double = 124.0, late: Double = 0.0, noise: Int = 0, other: Int = 0, heard: Boolean = true) = s.also {
        val n = (seconds * SongAnalysis.WAVE_RATE).toInt()
        val run = Random(seed).let { r -> List(n / 200 + 2) { r.nextInt(20, 230) } }
        val more = Random(seed + 99)
        val rough = Random(7)
        val wave = ByteArray(2 * n) { i ->
            val k = i / 2 - (late * SongAnalysis.WAVE_RATE).toInt()
            // From there on it is another version of the song.
            val at = if (k < 0) 0 else if (other in 1..k) run[(k / 200 + 7) % run.size] else run[k / 200]
            (at + rough.nextInt(-noise, noise + 1) + more.nextInt(-9, 10)).coerceIn(0, 255).toByte()
        }
        store.put(s.id, SongAnalysis(seconds, late, seconds, BeatGrid.steady(late, bpm), 1f, 21, 6, -12f, emptyList(), wave, heard = heard))
    }

    private fun groups(l: List<DjSong>) = store.twins.which(l).groups.map { g -> g.map { it.uri.lastPathSegment!! }.toSet() }.toSet()

    @Test fun `the same recording is found by its sound, whatever it is called`() {
        val all = listOf(heard(song("a", "Blue"), 1), heard(song("b", "track 07", "unknown"), 1, 200.4, late = 0.4, noise = 4), heard(song("c", "Green"), 2), heard(song("d", "Red"), 3))
        assertEquals(setOf(setOf("a", "b")), groups(all))
        val w = store.twins.which(all)
        assertTrue(w.same(all[0].id, all[1].id) && !w.same(all[0].id, all[2].id))
    }

    @Test fun `another version is another song`() {
        val a = heard(song("a", "Blue"), 1)
        assertEquals("a radio edit", emptySet<Any>(), groups(listOf(a, heard(song("b", "Blue"), 1, 170.0))))
        assertEquals("a remix as long", emptySet<Any>(), groups(listOf(a, heard(song("c", "Blue"), 4))))
        assertEquals("a live one that ends otherwise", emptySet<Any>(), groups(listOf(a, heard(song("d", "Blue"), 1, other = 5000))))
        assertEquals("another tempo", emptySet<Any>(), groups(listOf(a, heard(song("e", "Red"), 1, bpm = 131.0))))
    }

    @Test fun `before they are listened to, the name and the length tell`() {
        val a = song("a", "03 - Blue (Remastered 2011).mp3", "The X feat. Y", 200.0)
        assertEquals(setOf(setOf("a", "b")), groups(listOf(a, song("b", "Blue (1)", "the x", 201.0))))
        assertEquals(emptySet<Any>(), groups(listOf(a, song("c", "Blue (Z Remix)", "the x", 201.0), song("d", "Blue (Live)", "the x", 200.5), song("e", "Blue", "the x", 210.0))))
        assertEquals(emptySet<Any>(), groups(listOf(song("f", "", "", 200.0), song("g", "", "", 200.0))))
    }

    @Test fun `use only this one, and back`() {
        val all = listOf(heard(song("a", "Blue"), 1), heard(song("b", "Blue"), 1), heard(song("c", "Blue"), 1))
        val g = store.twins.groups(all).single()
        assertEquals(null, g.only)
        store.twins.useOnly(g.songs.map { it.id }, all[2].id)
        val one = AnalysisStore(File(temp.root, "songs")).twins.groups(all).single()
        assertEquals(all[2].id, one.only)
        assertEquals(all[2], one.songs[0])
        assertEquals(setOf(all[0], all[1]), one.hidden.toSet())
        store.twins.useOnly(g.songs.map { it.id }, null)
        assertTrue(store.twins.hidden().isEmpty())
        assertTrue("what was found of them stays", all.all { store.has(it.id) })
    }

    private fun queue(all: List<DjSong>, history: List<DjMix> = emptyList(), lead: SongOrder.Lead = SongOrder.Lead.SMART, seed: Int = 1): DjQueue {
        val w = store.twins.which(all)
        return DjQueue(all, lead, twins = w, hidden = store.twins.hidden(), past = DjPast.of(history, w::of), random = Random(seed)) { store.get(it.id) }
    }

    @Test fun `twins are one song to the queue`() {
        val all = List(5) { heard(song("a$it", "Blue"), 1) } + List(12) { heard(song("s$it"), 10 + it, 150.0 + 5 * it) }
        val q = queue(all)
        q.started(all[3])
        val played = ArrayList<DjSong>().apply { add(all[3]) }
        repeat(12) { val s = q.next()!!; q.started(s); played += s }
        assertEquals("each once, one of the twins", 13, played.map { store.twins.which(all).of(it.id) }.distinct().size)
        assertTrue("nor offered as what goes with it", q.picks(all[0], "").none { it.song.title == "Blue" })
        assertTrue("found when looked for", q.picks(all[12], "blue").size == 5)
    }

    @Test fun `a file that does not play gives way to its twin`() {
        val all = List(3) { heard(song("a$it", "Blue"), 1) } + List(3) { heard(song("s$it"), 10 + it, 150.0 + 5 * it) }
        val g = store.twins.which(all).groups.single()
        store.twins.useOnly(listOf(g[2].id), null)
        val q = queue(all)
        q.started(all[3])
        q.failed(g[0])
        val next = List(3) { q.next()!!.also(q::started) }
        assertTrue("$next", g[1] in next && g[0] !in next && g[2] !in next)
        // The owner wants just that one: then none of the others.
        store.twins.useOnly(g.map { it.id }, g[0].id)
        val p = queue(all)
        p.started(all[3])
        p.failed(g[0])
        assertTrue(List(6) { p.next()!!.also(p::started) }.none { it in g })
    }

    @Test fun `files that are gone are forgotten in time`() {
        val here = listOf(heard(song("a", "Blue"), 1), heard(song("b", "Blue"), 1))
        for (n in 0 until 5) store.twins.which(here + List(100) { song("old$n-$it", seconds = 100.0 + 5 * it) })
        store.twins.which(here)
        assertTrue("${TwinFinder.kept}", TwinFinder.kept <= 2 * here.size + TwinFinder.SPARE)
        assertEquals(setOf(setOf("a", "b")), groups(here))
    }

    @Test fun `a large library is sorted quickly, and at once the second time`() {
        val r = Random(5)
        val all = List(1300) { i -> val s = 150.0 + r.nextInt(1200) / 10.0; heard(song("s$i"), i, s, bpm = 118.0 + r.nextInt(12)) }
        fun ms() = System.nanoTime().let { t -> store.twins.which(all); (System.nanoTime() - t) / 1_000_000 }
        val first = ms(); val second = ms()
        println("1300 songs sorted in $first ms, then $second ms")
        assertTrue("$first, $second", second < 1500 && first < 30_000)
    }

    @Test fun `what was played lately rests, on other days too`() {
        val all = List(200) { heard(song("s$it", artist = "x$it"), it, 150.0 + it) }
        val now = System.currentTimeMillis()
        // 70 songs an evening ago, one after the other.
        val history = List(70) { DjMix(it.toLong(), now - 86_400_000 + it * 200_000L, all[it].id, all[it + 1].id, Move.FILTER, 24) }
        val past = DjPast.of(history, { it }, now)
        assertTrue("${past.resting.size}", past.resting.size in 60..62)
        val q = queue(all, history)
        q.started(all[100])
        val rests = past.resting.toSet()
        var again = 0
        repeat(30) { i -> val s = q.next()!!; q.started(s); if (s.id in rests && past.resting.indexOf(s.id) > i + 1) again++ }
        assertEquals(0, again)
        assertTrue("the owner's own hand may choose it", q.picks(all[100], "").any { it.song.id == all[70].id })
        // Two evenings are not the same songs in the same order.
        fun evening(seed: Int) = queue(all, history, seed = seed).let { p -> p.started(all[100]); List(10) { p.next()!!.also(p::started).id } }
        assertNotEquals(evening(1), evening(2))
    }

    @Test fun `three hours of play, if those are more songs`() {
        val now = System.currentTimeMillis()
        val short = List(200) { DjMix(it.toLong(), now - (200 - it) * 90_000L, "s$it", "s${it + 1}", Move.CUT, 1) }
        assertTrue("two songs in three minutes", DjPast.of(short, { it }, now).resting.size in 120..123)
        val few = DjPast.of(short.take(3), { it }, now)
        assertEquals(listOf("s0", "s1", "s2", "s3"), few.resting)
        assertTrue(few.plays.getValue("s1") > 0.9)
    }

    @Test fun `in a tiny library it goes on all the same`() {
        val all = List(4) { heard(song("s$it"), it, 150.0 + 9 * it) }
        val q = queue(all, List(30) { DjMix(it.toLong(), it * 1000L, all[it % 4].id, all[(it + 1) % 4].id, Move.CUT, 1) })
        q.started(all[0])
        var was = all[0]
        repeat(20) { val s = q.next()!!; assertNotEquals(was, s); q.started(s); was = s }
    }

    @Test fun `the ones to be played are improved first, spare files last`() {
        val twins = List(2) { heard(song("a$it", "Blue"), 1, heard = false) }
        val old = List(3) { heard(song("o$it"), 5 + it, 150.0 + 9 * it, heard = false) }
        val fine = heard(song("f"), 20, 180.0)
        val fresh = song("n", seconds = 100.0)
        store.history.rateSong(old[1], DjMix.Rating.UP)
        val l = DjCheck.order(twins + old + fine + fresh, store, listOf(old[2].id)).map { it.uri.lastPathSegment!! }
        assertEquals(listOf("o2", "n", "o1"), l.take(3))
        assertEquals(6, l.size)
        assertEquals(store.twins.which(twins).groups[0][1].uri.lastPathSegment, l.last())
        assertFalse("f" in l)
        DjCheck.count(twins + old + fine, store)
        assertTrue(DjCheck.state.value.run { improving && toImprove == 5 && improved == 1 && ready == 6 })
    }
}

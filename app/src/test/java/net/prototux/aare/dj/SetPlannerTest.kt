package net.prototux.aare.dj

import android.net.Uri
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The order of an evening. */
@RunWith(RobolectricTestRunner::class)
class SetPlannerTest {
    private fun s(id: String, artist: String?, bpm: Double, key: Int, drive: Double) = SongOrder.Song(id, artist, bpm, key, drive.toInt(), drive)

    private fun library(n: Int, artists: Int, seed: Int = 1): List<SongOrder.Song> {
        val r = Random(seed)
        return List(n) { s("$it", "artist ${r.nextInt(artists)}", 85 + 65 * r.nextDouble(), r.nextInt(24), 3 + 6 * r.nextDouble()) }
    }

    private fun jump(a: SongOrder.Song, b: SongOrder.Song) = abs(b.bpm / (a.bpm * BeatGrid.beatsPerBeat(b.bpm, a.bpm)) - 1)

    @Test fun `a whole library, once each, without jumps where that can be`() {
        val all = library(120, 40)
        val set = SetPlanner().plan(emptyList(), all, 500)
        assertEquals(all.map { it.id }.toSet(), set.map { it.id }.toSet())
        assertEquals(120, set.size)
        val jumps = set.take(60).zipWithNext(::jump)
        assertTrue("${jumps.count { it > Deck.MAX_CHANGE }} jumps", jumps.count { it > Deck.MAX_CHANGE } <= 2)
        assertTrue(all.zipWithNext(::jump).count { it > Deck.MAX_CHANGE } > 40)
    }

    @Test fun `no artist again within five songs`() {
        for (seed in 1..4) {
            val set = SetPlanner().plan(emptyList(), library(100, 25, seed), 50)
            for (i in set.indices) for (k in 1..SetPlanner.ARTISTS) if (i >= k) assertTrue("$seed: $i", set[i].artist != set[i - k].artist)
        }
        // With two artists they take turns; songs without one are nobody's.
        val two = SetPlanner().plan(emptyList(), List(10) { s("$it", if (it < 5) "a" else "A ".repeat(1) + "b", 120.0, 0, 5.0) }, 10)
        assertTrue(two.zipWithNext().all { (a, b) -> a.artist != b.artist })
        assertEquals(6, SetPlanner().plan(emptyList(), List(6) { s("$it", null, 120.0, 0, 5.0) }, 6).size)
    }

    @Test fun `warms up, comes in waves, and never more than three peaks running`() {
        for (seed in 1..4) {
            val all = library(150, 60, seed)
            val set = SetPlanner().plan(emptyList(), all, 45)
            val line = all.map { it.drive }.sorted()[(150 * SetPlanner.PEAK).toInt() + 1]
            val peaks = set.map { it.drive >= line }
            assertTrue("$seed: $peaks", peaks.windowed(SetPlanner.PEAKS + 1).none { w -> w.all { it } })
            assertTrue("$seed", peaks.any { it })
            val middle = all.map { it.drive }.average()
            assertTrue("$seed", set.take(3).map { it.drive }.average() < middle)
        }
    }

    @Test fun `what the mixes say counts more than speed and key`() {
        val now = s("now", "x", 120.0, 0, 5.0)
        val left = listOf(s("near", "a", 120.0, 0, 5.0), s("a step", "b", 122.0, 7, 5.0))
        assertEquals("near", SetPlanner().next(listOf(now), left)!!.id)
        val asked = ArrayList<String>()
        val set = SetPlanner { _, b -> asked += b.id; if (b.id != "near") 0.0 else 1.0 }
        assertEquals("a step", set.next(listOf(now), left)!!.id)
        assertEquals("a step", set.next(listOf(now), left)!!.id)
        assertEquals("each pair once", listOf("a step", "near"), asked.sorted())
    }

    @Test fun `the order one asks for`() {
        val now = s("now", "x", 124.0, 0, 6.0)
        val left = listOf(s("fast", "A", 150.0, 0, 6.0), s("wrong key", "C", 124.0, 6, 6.0), s("right key", "D", 128.0, 0, 6.0))
        fun first(l: SongOrder.Lead) = SetPlanner(l).next(listOf(now), left)!!.id
        assertEquals("fast", first(SongOrder.Lead.LISTED))
        assertEquals("wrong key", first(SongOrder.Lead.SPEED))
        assertEquals("right key", first(SongOrder.Lead.KEY))
        assertEquals("right key", first(SongOrder.Lead.SMART))
        assertNull(SetPlanner().next(listOf(now), emptyList()))
        // Nothing known of any of them: as listed.
        assertEquals("1", SetPlanner().next(emptyList(), List(3) { s("${it + 1}", null, 0.0, -1, 0.0) })!!.id)
    }

    @Test fun `five thousand songs are no trouble`() {
        val all = library(5000, 800)
        val t = System.nanoTime()
        SetPlanner().next(all.take(5), all.drop(5))
        assertTrue("${(System.nanoTime() - t) / 1e9} s", System.nanoTime() - t < 8e9)
    }

    @Test fun `songs wanted more often come sooner, and again`() {
        val songs = List(60) { DjSong(Uri.parse("content://t/$it"), "$it", "artist $it", 200.0, "1") }
        val q = DjQueue(songs, SongOrder.Lead.SMART, { if (it.title == "50") DjSongFix.Weight.MORE else DjSongFix.Weight.NORMAL }) { null }
        q.started(songs[0])
        val heard = List(55) { q.next()!!.also(q::started).title }
        val at = heard.indices.filter { heard[it] == "50" }
        assertTrue("$at", at.size in 2..3 && at[0] < 5)
        assertTrue("$at", at.zipWithNext().all { (a, b) -> b - a > 20 })
        assertEquals("the others once", heard.size - at.size, heard.filter { it != "50" }.toSet().size)
    }

    @Test fun `the queue plays every song once before any comes again, and knows who was heard`() {
        val songs = List(12) { DjSong(Uri.parse("content://t/$it"), "$it", "artist ${it % 4}", 200.0, "1") }
        val q = DjQueue(songs, SongOrder.Lead.SMART) { null }
        val heard = ArrayList<DjSong>()
        q.started(songs[0]); heard += songs[0]
        repeat(11) { q.next()!!.let { n -> q.started(n); heard += n } }
        assertEquals(12, heard.toSet().size)
        assertTrue(heard.windowed(3).count { w -> w.map { it.artist }.toSet().size == 3 } >= 9)
        assertTrue(q.next() != null && q.next() != heard.last())
        q.failed(songs[3])
        repeat(20) { val n = q.next()!!; assertTrue(n != songs[3]); q.started(n) }
    }
}

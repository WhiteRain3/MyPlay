package net.prototux.aare.dj

import android.net.Uri
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What Auto DJ learns from thumbs, tried on made-up owners with a taste of their own. */
@RunWith(RobolectricTestRunner::class)
class DjTasteTest {
    @get:Rule val temp = TemporaryFolder()

    private class Way(val move: Move, val beats: Int, val spot: Spot)
    private val ways = listOf(Way(Move.DROP, 16, Spot.DROP), Way(Move.BASS_SWAP, 16, Spot.PHRASE), Way(Move.BASS_SWAP, 32, Spot.OUTRO), Way(Move.BASS_SWAP, 64, Spot.OUTRO),
        Way(Move.FILTER, 24, Spot.PHRASE), Way(Move.FILTER, 48, Spot.OUTRO), Way(Move.LONG, 96, Spot.OUTRO), Way(Move.LONG, 64, Spot.PHRASE), Way(Move.ECHO_OUT, 12, Spot.PHRASE), Way(Move.CUT, 1, Spot.BAR))

    /** An owner: how much they like each way to mix, in the end as a chance of a thumb up. */
    private class Owner(val likes: Map<String, Double>) {
        fun of(w: Way) = (likes[Traits.move(w.move)] ?: 0.0) + (Traits.length(w.move, w.beats)?.let { likes[it] } ?: 0.0) + (likes[Traits.spot(w.spot)] ?: 0.0)
        fun up(w: Way, r: Random) = r.nextDouble() < 1 / (1 + exp(-of(w)))
    }
    private val fan = Owner(mapOf(Traits.move(Move.DROP) to 2.5, Traits.move(Move.BASS_SWAP) to 1.5, Traits.move(Move.ECHO_OUT) to -2.5, Traits.move(Move.LONG) to -1.0, Traits.LONG to -1.5, Traits.SHORT to 1.0))
    private val dreamer = Owner(mapOf(Traits.move(Move.LONG) to 2.5, Traits.LONG to 1.5, Traits.move(Move.CUT) to -2.5, Traits.SHORT to -1.5, Traits.move(Move.DROP) to -1.0))

    private fun traits(w: Way) = buildMap {
        put(Traits.ANY, 1.0); put(Traits.move(w.move), 1.0); Traits.length(w.move, w.beats)?.let { put(it, 1.0) }
        if (w.spot != Spot.DROP) put(Traits.spot(w.spot), 1.0)
        put(Traits.DOUBT, 0.0)
    }

    /**
     * Lets [owner] rate [thumbs] mixes. As in the car, what fits is chance ([poor]: how much worse each way happens to be this time)
     * and the way that costs least is taken. The mean liking of what was played, for each quarter.
     */
    private fun evenings(owner: Owner, thumbs: Int, seed: Int, learns: Boolean = true): Pair<DjTaste, List<Double>> {
        val r = Random(seed)
        val said = ArrayList<Thumb>()
        val got = ArrayList<Double>()
        repeat(thumbs) { n ->
            val lean = if (learns) DjTaste.of(said, now = n * 1000L).lean(r) else Lean.NONE
            val w = ways.minBy { r.nextDouble() * 1.5 + lean.cost(it.move, it.beats, it.spot) }
            got += owner.of(w)
            said += Thumb("mix:$n", n * 1000L, owner.up(w, r), 1.0, traits(w))
        }
        return DjTaste.of(said, now = thumbs * 1000L) to got.chunked(thumbs / 4).map { it.average() }
    }

    @Test fun `forty thumbs are enough to play more of what is liked`() {
        for (owner in listOf(fan, dreamer)) {
            val runs = (1..20).map { evenings(owner, 40, it) }
            val plain = (1..20).map { evenings(owner, 40, it, learns = false).second.last() }.average()
            val first = runs.map { it.second.first() }.average()
            val last = runs.map { it.second.last() }.average()
            println("liking of what was played: first ten $first, last ten $last, without learning $plain")
            assertTrue("$first, $last, $plain", last > first + 0.3 && last > plain + 0.6)
            // The best way really costs less than the worst, in nearly every run.
            val best = ways.maxBy(owner::of)
            val worst = ways.minBy(owner::of)
            assertTrue(runs.count { (t, _) -> t.lean().run { cost(best.move, best.beats, best.spot) < cost(worst.move, worst.beats, worst.spot) } } >= 19)
        }
    }

    @Test fun `never further than the limit, however many thumbs, and voices never sought`() {
        val said = List(500) { Thumb("mix:$it", 0, true, 1.0, traits(ways[8]) + (Traits.VOICES to 1.0)) } + List(500) { Thumb("mix:x$it", 0, false, 1.0, traits(ways[0])) }
        val t = DjTaste.of(said, now = 0)
        for (lean in listOf(t.lean()) + List(50) { t.lean(Random(it)) }) for (w in ways) {
            assertTrue(abs(lean.cost(w.move, w.beats, w.spot)) <= DjTaste.MOST)
            assertTrue(lean.cost(w.move, w.beats, w.spot) >= lean.least(w.move))
            assertTrue(lean.voices(1.0) >= 0)
        }
    }

    @Test fun `it tries things, less and less as it knows`() {
        fun spread(t: DjTaste) = List(300) { t.lean(Random(it)).move(Move.BASS_SWAP) }.let { l -> l.map { abs(it - l.average()) }.average() }
        val none = spread(DjTaste.NONE)
        val many = spread(DjTaste.of(List(80) { Thumb("mix:$it", 0, it % 3 != 0, 1.0, traits(ways[1 + it % 3])) }, now = 0))
        assertTrue("$none, $many", none in 0.03..0.2 && many < 0.7 * none)
        assertEquals("a plan or a sample is not the place to try things", 0.0, DjTaste.NONE.lean().move(Move.CUT), 0.0)
    }

    @Test fun `a mix done badly is not a kind of mix disliked`() {
        fun said(doubt: Double?, up: Boolean = false) = DjTaste.of(List(6) { Thumb("mix:$it", 0, up, 1.0, traits(ways[0]) - Traits.DOUBT + (if (doubt == null) emptyMap() else mapOf(Traits.DOUBT to doubt)), "a$it", "b$it") }, now = 0)
        val meant = said(0.0).lean()
        val badly = said(0.9).lean()
        val before = said(null).lean()
        assertTrue("${meant.move(Move.DROP)}", meant.move(Move.DROP) > 0.1)
        assertTrue("${badly.move(Move.DROP)}", badly.move(Move.DROP) < 0.25 * meant.move(Move.DROP))
        assertTrue("from before the beats were exact ${before.move(Move.DROP)} ${meant.move(Move.DROP)}", before.move(Move.DROP) < 0.4 * meant.move(Move.DROP))
        assertTrue("doubtful ones are taken less ${badly.doubt(1.0)} ${meant.doubt(1.0)}", badly.doubt(1.0) > meant.doubt(1.0) + 0.2)
        assertTrue("the pair is not played again soon", said(0.9).of("a1", "b1") > 5)
        assertEquals("a thumb up means what it says", said(0.0, true).lean().move(Move.DROP), said(null, true).lean().move(Move.DROP), 0.02)
    }

    @Test fun `a bad mix is blamed on the mix, never on the song or its artist`() {
        val h = DjHistory(File(temp.root, "history"))
        val b = song("b", "y")
        val artist = h.names.artist("y")!!
        val how = traits(ways[0]) + mapOf(Traits.GAP to 0.5, Traits.KEYS to 0.33, Traits.song(b.id) to 0.3, artist to 0.2, Traits.DOUBT to 0.1)
        val ids = List(3) { h.add(it.toLong(), "a$it", b.id, Move.DROP, 16, how) }
        ids.forEach { h.rate(it, DjMix.Rating.DOWN) }
        val disliked = h.taste()
        assertTrue("a plain thumb down is a little about the song", disliked.song(b.id, "y") > 0.01)
        assertEquals(0, h.learned().badMixes)
        ids.forEach { h.rate(it, DjMix.Rating.BAD_MIX) }
        val t = h.taste()
        assertEquals(0.0, t.song(b.id, "y"), 0.0)
        assertTrue("that change is not made again soon", t.of("a0", b.id) > 5)
        assertTrue("beats that may be off are trusted less", t.lean().doubt(1.0) > disliked.lean().doubt(1.0) + 0.05)
        val lean = t.lean()
        val same = lean.bad(Move.DROP, 0.5, 0.33)
        assertTrue("$same", same > 0.5 && same <= DjTaste.MOST_BAD)
        assertTrue("songs unlike these", lean.bad(Move.DROP, 0.0, 1.0) < 0.1 * same)
        assertEquals("another move", 0.0, lean.bad(Move.CUT, 0.5, 0.33), 0.0)
        assertEquals("a plain thumb down has none of it", 0.0, disliked.lean().bad(Move.DROP, 0.5, 0.33), 0.0)
        val l = h.learned()
        assertEquals(listOf(3, 3, 0), listOf(l.thumbs, l.badMixes, l.lessOften))
        // The same when read again from the phone's storage; taken back, nothing is left.
        val again = DjHistory(File(temp.root, "history"))
        assertEquals(l, again.learned())
        assertTrue(again.recent().all { it.rating == DjMix.Rating.BAD_MIX })
        ids.forEach { again.rate(it, DjMix.Rating.NONE) }
        assertEquals(0.0, again.taste().lean().bad(Move.DROP, 0.5, 0.33), 0.0)
        assertEquals(0, again.learned().thumbs)
    }

    @Test fun `what was said long ago counts less`() {
        val day = 24 * 60 * 60_000L
        val said = List(10) { Thumb("mix:$it", 0, false, 1.0, traits(ways[9])) }
        fun cut(days: Int) = DjTaste.of(said, now = days * day).lean().move(Move.CUT)
        assertTrue(cut(0) > cut(120) && cut(120) > cut(480) && cut(480) > 0)
    }

    private fun song(t: String, artist: String = "x") = DjSong(Uri.parse("content://t/$t"), t, artist, 200.0, "1/1")

    @Test fun `songs with a thumb come more often or less, and undoing leaves no trace`() {
        val h = DjHistory(File(temp.root, "history"))
        val a = song("a"); val b = song("b", "y"); val c = song("c", "z")
        assertEquals(0.0, h.taste().song(a.id, a.artist), 0.0)
        h.rateSong(a, DjMix.Rating.UP)
        h.rateSong(b, DjMix.Rating.DOWN)
        val t = h.taste()
        assertTrue(t.song(a.id, a.artist) < -0.5 && t.likes(a.id))
        assertTrue(t.song(b.id, b.artist) > 1.2 && !t.likes(b.id))
        assertEquals(0.0, t.song(c.id, c.artist), 1e-9)
        assertTrue("its artist a little", t.song("other", "Y") in 0.05..0.4)
        assertEquals(1 to 1, h.learned().run { moreOften to lessOften })
        // A new song's counts a bit more.
        h.rateSong(b, DjMix.Rating.DOWN, new = true)
        assertTrue(h.taste().song(b.id, b.artist) > t.song(b.id, b.artist))
        h.rateSong(a, DjMix.Rating.NONE); h.rateSong(b, DjMix.Rating.NONE)
        assertEquals(0.0, h.taste().song(b.id, b.artist), 0.0)
        assertTrue(h.ratedSongs().isEmpty())
    }

    @Test fun `it is said in plain sight, and forgotten when asked`() {
        val h = DjHistory(File(temp.root, "history"))
        val how = Traits.of(Move.DROP, 16)
        repeat(4) { h.rate(h.add(it.toLong(), "a$it", "b$it", Move.DROP, 16, how), DjMix.Rating.UP) }
        repeat(4) { h.rate(h.add(it.toLong(), "c$it", "d$it", Move.ECHO_OUT, 12), DjMix.Rating.DOWN) }
        h.notAfter("p", "q")
        val l = h.learned()
        assertEquals(8, l.thumbs)
        assertEquals("they were all short, too", setOf(Habit.DROP_SWAP, Habit.SHORT_MIXES), l.likes.map { it.habit }.toSet())
        assertEquals(listOf(Habit.ECHO_OUT), l.dislikes.map { it.habit })
        assertTrue(l.likes.all { it.strength in 0f..1f })
        assertTrue(h.taste().of("p", "q") > 5)
        // Read again from the phone's storage, the same.
        assertEquals(l, DjHistory(File(temp.root, "history")).learned())
        h.unlearn()
        assertEquals(DjLearned(0, emptyList(), emptyList(), 0, 0), h.learned())
        assertEquals("what was played stays", 8, h.recent().size)
        assertEquals(0.0, h.taste().of("p", "q"), 0.0)
    }

    @Test fun `thumbs from before there was learning count`() {
        File(temp.root, "history").writeText("5 ${System.currentTimeMillis()} a b CUT 1 DOWN\n6 ${System.currentTimeMillis()} b c FILTER 32 NONE\n")
        val h = DjHistory(File(temp.root, "history"))
        assertEquals(1, h.learned().thumbs)
        assertTrue("a little: the beats were not exact then", h.taste().lean().move(Move.CUT) in 0.005..0.05)
        h.rate(5, DjMix.Rating.NONE)
        assertEquals(0, h.learned().thumbs)
    }

    @Test fun `a song is new once`() {
        val h = DjHistory(File(temp.root, "history"))
        val b = song("b"); val c = song("c")
        h.add(1, "a", b.id, Move.CUT, 1)
        fun heard() = DjHeard(File(temp.root, "heard"), h.names) { h.recent() }
        assertFalse("in the history already", heard().first(b))
        assertTrue(heard().first(c))
        assertFalse(heard().first(c))
        assertEquals(listOf("d"), heard().without(listOf(b, c, song("d"))).map { it.title })
    }

    @Test fun `a library of 1,300 songs is not new after an update, what comes later is`() {
        val h = DjHistory(File(temp.root, "dj/history"))
        val old = List(1300) { song("old$it") }
        assertTrue("nothing settled yet", h.newOnes(old).isEmpty())
        // Only a folder is played at first; the rest is no newer for it.
        h.then.settle(old.take(20)) { old }
        assertTrue(h.newOnes(old).isEmpty())
        val came = List(3) { song("new$it") }
        h.then.settle(old + came) { old + came }
        assertEquals(came.map { it.id }.toSet(), h.newOnes(old + came))
        h.rateSong(came[0], DjMix.Rating.UP)
        assertEquals(2, h.newOnes(old + came).size)
        // Still so when opened again.
        assertEquals(2, DjHistory(File(temp.root, "dj/history")).newOnes(old + came).size)
        // An album or two are new; a whole collection at once (or all songs under other names) is not.
        val albums = List(60) { song("album$it") }
        h.then.settle(albums) { old + came + albums }
        assertEquals(62, h.newOnes(old + came + albums).size)
        val collection = List(900) { song("more$it") }
        h.then.settle(collection) { old + came + albums + collection }
        assertTrue(h.newOnes(old + came + albums + collection).isEmpty())
    }

    @Test fun `a file whose tags were changed is no new song`() {
        val h = DjHistory(File(temp.root, "dj/history"))
        val a = song("a")
        h.then.settle(listOf(a)) { emptyList() }
        val heard = DjHeard(File(temp.root, "dj/heard"), h.names) { emptyList() }
        val later = song("later")
        assertTrue(heard.first(later))
        for (s in listOf(a, later)) {
            val renamed = s.copy(title = "Better title", stamp = "2/9")
            // Also when the phone has listed all its music anew.
            val moved = s.copy(uri = Uri.parse("content://t/77${s.title}"), stamp = "2/9")
            assertTrue(renamed.id != s.id && moved.id != s.id)
            if (s == a) assertTrue(h.newOnes(listOf(renamed, moved)).isEmpty()) else assertFalse(heard.first(renamed) || heard.first(moved))
        }
        assertEquals(setOf(later.id), h.newOnes(listOf(a, later)))
    }

    @Test fun `songs without a title or a length are not taken for one another`() {
        val h = DjHistory(File(temp.root, "dj/history"))
        fun s(at: String, title: String, seconds: Double) = DjSong(Uri.parse("content://t/$at"), title, null, seconds, "1/1")
        h.then.settle(listOf(s("1", "Track 01", 0.0), s("2", " ", 200.0), s("3", "Track 01", 200.0))) { emptyList() }
        val heard = DjHeard(File(temp.root, "dj/heard"), h.names) { emptyList() }
        assertTrue(heard.first(s("1", "Track 01", 0.0)) && heard.first(s("2", " ", 200.0)))
        for (other in listOf(s("4", "Track 01", 0.0), s("5", " ", 200.0))) {
            assertEquals(setOf(other.id), h.newOnes(listOf(other)))
            assertTrue(heard.first(other))
        }
        assertTrue("with both it is known", h.newOnes(listOf(s("6", "Track 01", 200.4))).isEmpty())
        assertFalse("at the same place, too", heard.first(s("1", "Track 02", 0.0).copy(stamp = "2/2")))
    }

    @Test fun `artists go by another name on every phone`() {
        fun names(at: String) = DjNames(File(temp.root, "$at/salt"))
        val one = names("one").artist(" Some Band")!!
        assertEquals(one, names("one").artist("some band"))
        assertTrue(one != names("two").artist("Some Band"))
        assertEquals(null, names("one").artist(" "))
        val h = DjHistory(File(temp.root, "one/history"))
        h.rateSong(song("x", "Some Band"), DjMix.Rating.UP)
        assertTrue(File(temp.root, "one/history-thumbs").readText().let { one in it && "band" !in it.lowercase() })
    }

    @Test fun `new songs are worked in now and then`() {
        val all = List(60) { song("s$it", "artist $it") }
        val new = all.takeLast(8).map { it.id }.toSet()
        fun early(fresh: Set<String>, seed: Int): Int {
            val q = DjQueue(all, SongOrder.Lead.SMART, fresh = fresh, random = Random(seed)) { null }
            q.started(all[0])
            return (1..20).count { val s = q.next()!!; q.started(s); s.id in new }
        }
        // Which songs come is luck, too: on average.
        val with = (1..20).map { early(new, it) }
        val without = (1..20).map { early(emptySet(), it) }.average()
        println("new ones in 20 songs: $without without, $with with")
        assertTrue("$without, $with", with.all { it in 2..8 } && with.average() in 3.0..6.0 && with.average() > without + 0.8)
    }
}

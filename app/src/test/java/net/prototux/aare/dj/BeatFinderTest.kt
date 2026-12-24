package net.prototux.aare.dj

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.round
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Where the beats, the bars and the drops are, to the millisecond; and that what is not known is not claimed. */
class BeatFinderTest {
    @get:Rule val temp = TemporaryFolder()
    private val rate = 22_050
    private val parts = intArrayOf(1, 2, 0, 2, 2, 0, 2, 1)
    private val made by lazy { MadeUpSongs.band(MadeUpSongs.steady(126.0, 32 * parts.size + 1), rate, parts = parts, seed = 3) }
    private val song by lazy { MadeUpSongs.analyse(made) }

    @Test fun `every beat of a steady song, from the first to the last`() {
        for (bpm in listOf(70.0, 93.3, 122.0, 127.96, 150.0)) {
            val m = MadeUpSongs.band(MadeUpSongs.steady(bpm, 160), rate)
            val g = MadeUpSongs.analyse(m).grid!!
            assertTrue("$bpm", g.steady)
            // It may count twice as fast; each real beat is one of its beats then, too. What counts is that they all are the same bit off.
            val off = m.beats.map { t -> g.beatAt(t).let { (it - round(it)) * g.period(it) * 1000 } }
            assertTrue("$bpm: ${off.min()}..${off.max()}", off.max() - off.min() < 4 && off.all { abs(it) < 12 })
        }
    }

    @Test fun `a drop is where the bass comes back, or it is not sure`() {
        val sure = song.drops.filter { it.sure }
        val real = parts.indices.filter { it > 0 && parts[it] == 2 && parts[it - 1] != 2 }.map { made.beats[32 * it] }
        for (d in sure) {
            val t = song.grid!!.timeAt(d.beat)
            assertTrue("$t of $real", real.any { abs(it - t) < 0.02 })
        }
    }

    @Test fun `noise is sure of nothing`() {
        for (seed in 1L..3L) {
            val a = MadeUpSongs.analyse(MadeUpSongs.free(60.0, rate, 0.5, seed))
            assertFalse(a.sure)
            assertFalse(a.barsSure)
        }
    }

    @Test fun `all of it is kept`() {
        val a = song.copy(drops = listOf(Drop(64, 32, 0.5, opening = true, sure = false, late = 3.5)), barSure = 0.7f, loose = ByteArray(song.bars.count) { if (it == 5) 30 else 2 })
        val b = SongAnalysis.fromBytes(a.toBytes())!!
        assertEquals(0.7f, b.barSure, 0f)
        assertTrue(b.heard && b.barsSure)
        assertEquals(listOf(64.0, 32.0, 0.5, 3.5), b.drops[0].run { listOf(beat.toDouble(), quiet.toDouble(), strength, late) })
        assertTrue(b.drops[0].opening && !b.drops[0].sure)
        assertTrue(b.tight(b.bars.beat(4)) && !b.tight(b.bars.beat(5)))
        // Counted twice as fast, the same places.
        val twice = b.atTempo(2.0)
        assertEquals(b.grid!!.timeAt(64), twice.grid!!.timeAt(twice.drops[0].beat), 1e-9)
        assertFalse(twice.tight(twice.bars.beat(10)))
    }

    /** What the finder before this one wrote: no word of its own on bars and drops, and here its beats are off. */
    private fun old(a: SongAnalysis, bpm: Double, first: Double): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).run {
            writeInt(2)
            writeDouble(a.duration); writeDouble(a.start); writeDouble(a.end)
            val g = BeatGrid.steady(first, bpm)
            writeInt(g.step); writeByte(g.bar); writeByte(g.phrase); writeInt(g.anchors.size); g.anchors.forEach { writeDouble(it) }
            writeFloat(1f); writeByte(a.key); writeByte(a.energy); writeFloat(a.drive); writeFloat(a.loudness)
            writeByte(0)
            writeInt(a.wave.size); write(a.wave)
            a.bars.write(this)
            writeInt(a.parts.size)
            a.parts.forEach { writeByte(it.kind.ordinal); writeInt(it.beat); writeInt(it.beats); writeByte(it.energy) }
        }
        return out.toByteArray()
    }

    @Test fun `what an older finder left is made better at once, and never trusted with a single beat`() {
        val dir = File(temp.root, "songs").apply { mkdirs() }
        File(dir, "a").writeBytes(old(song, 126.4, 0.45))
        val store = AnalysisStore(dir)
        assertTrue(store.has("a") && !store.full("a"))
        assertTrue(store.facts("a")!!.rough)
        val a = store.get("a")!!
        assertEquals(126.0, a.grid!!.bpm, 0.05)
        assertTrue(made.beats.all { t -> a.grid.beatAt(t).let { abs(it - round(it)) * a.grid.period(it) < 0.025 } })
        assertFalse(a.heard || a.barsSure || a.drops.any { it.sure })
        assertTrue("improved, but not listened to", store.facts("a")!!.rough)
        assertEquals(song.duration, a.duration, 0.0)
        assertTrue("kept so", File(dir, "a").readBytes().let { SongAnalysis.oldTempo(it) == null } && !store.full("a"))
        val t = TransitionPlanner(a, a, MixStyle.SMOOTH).plan(0.0)
        assertNotNull("it still mixes", t)
        assertTrue("${t!!.move}", t.move == Move.FILTER || t.move == Move.ECHO_OUT)
        store.put("a", song)
        assertTrue(store.full("a") && store.get("a")!!.heard && !store.facts("a")!!.rough)
    }

    @Test fun `the owner's word on the tempo means what it meant`() {
        val dir = File(temp.root, "songs").apply { mkdirs() }
        val store = AnalysisStore(dir)
        // Found half as fast then, and put right by hand. Now it is right by itself.
        File(dir, "a").writeBytes(old(song, 63.0, made.beats[0]))
        store.fixes.put("a", DjSongFix(tempoFactor = 2.0))
        assertEquals(126.0, store.get("a")!!.grid!!.bpm, 0.5)
        store.put("a", song)
        assertEquals(126.0, store.get("a")!!.grid!!.bpm, 0.1)
    }

    @Test fun `the tempo by hand is converted once, however often the old file is read`() {
        val dir = File(temp.root, "songs").apply { mkdirs() }
        for ((bpm, factor) in listOf(63.0 to 2.0, 126.0 to 2.0, 126.0 to 0.5, 126.0 to 1.0)) {
            val before = old(song, bpm, made.beats[0])
            File(dir, "a").writeBytes(before)
            AnalysisStore(dir).fixes.put("a", DjSongFix(tempoFactor = factor))
            val meant = AnalysisStore(dir).get("a")!!.grid!!.bpm
            val fix = AnalysisStore(dir).fixes.get("a")
            // As if the app had stopped before the better one was written; and two stores at once.
            repeat(3) {
                File(dir, "a").writeBytes(before)
                List(4) { Thread { AnalysisStore(dir).get("a") }.apply { start() } }.forEach { it.join() }
                assertEquals("$bpm x $factor", fix, AnalysisStore(dir).fixes.get("a"))
                assertEquals("$bpm x $factor", meant, AnalysisStore(dir).get("a")!!.grid!!.bpm, 1e-9)
            }
        }
    }

    @Test fun `damaged files are looked at again`() {
        val b = song.toBytes()
        for (n in listOf(0, 3, 4, 40, b.size / 2, b.size - 3)) assertEquals("$n", null, SongAnalysis.fromBytes(b.copyOf(n)))
    }
}

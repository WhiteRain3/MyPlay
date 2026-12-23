package net.prototux.aare.dj

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The parts of a song, who sings when, and the owner's fixes. */
class SongPartsTest {
    @get:Rule val temp = TemporaryFolder()
    private val rate = 44_100
    private val beats = MadeUpSongs.steady(126.0, 32 * 7 + 1)

    /** A lead over bars [from] until [to] that slides like a voice, or stays on its notes. */
    private fun withLead(m: MadeUpSongs.Made, from: Int, to: Int, slides: Boolean) {
        val a = m.beats[4 * from]
        val b = m.beats[4 * to]
        var phase = 0.0
        for (i in (a * rate).toInt() until (b * rate).toInt()) {
            val t = i.toDouble() / rate - a
            val note = listOf(220.0, 246.9, 261.6, 196.0)[(t / 0.4).toInt() % 4]
            phase += note * (if (slides) 1 + 0.03 * sin(2 * PI * 5.5 * t) else 1.0) / rate
            val v = ((1..12).sumOf { sin(2 * PI * it * phase) / it } * 0.12).toFloat()
            m.sound[2 * i] += v; m.sound[2 * i + 1] += v
        }
    }

    private val song by lazy { MadeUpSongs.analyse(MadeUpSongs.band(beats, rate, parts = intArrayOf(0, 2, 2, 0, 2, 2, 0)).also { withLead(it, 16, 24, slides = true) }) }

    @Test fun `the parts are where the song changes`() {
        val p = song.parts
        assertEquals(Part.Kind.INTRO, p.first().kind)
        assertEquals(Part.Kind.OUTRO, p.last().kind)
        val g = song.grid!!
        val cuts = p.drop(1).map { Math.round((g.timeAt(it.beat) - 0.3) * 126 / 60).toInt() }
        for (at in listOf(32, 96, 128, 192)) assertTrue("$at in $cuts", cuts.any { abs(it - at) <= 1 })
        val rest = p.first { abs((g.timeAt(it.beat) - 0.3) * 126 / 60 - 96) < 2 }
        assertTrue("$rest", rest.kind == Part.Kind.BREAK || rest.kind == Part.Kind.BUILD)
        assertEquals("no gaps", p.dropLast(1).map { it.end }, p.drop(1).map { it.beat })
        assertTrue(p.all { g.startsBar(it.beat) && it.energy in 1..10 })
        assertTrue(rest.energy < p.maxOf { it.energy })
    }

    @Test fun `a lead that moves like a voice counts as singing, one that does not does not`() {
        val s = song.sung()
        val bar = 4 * 60 / 126.0
        assertEquals("$s", 1, s.size)
        assertEquals(0.3 + 16 * bar, s[0].start, 1.1 * bar)
        assertEquals(0.3 + 24 * bar, s[0].endInclusive, 1.1 * bar)
        val still = MadeUpSongs.analyse(MadeUpSongs.band(beats, rate).also { withLead(it, 16, 24, slides = false) })
        assertTrue("${still.sung()}", still.sung().isEmpty())
    }

    @Test fun `counted twice or half as fast it is the same song`() {
        val g = song.grid!!
        for (f in listOf(2.0, 0.5)) {
            val x = song.atTempo(f)
            assertEquals(g.bpm * f, x.grid!!.bpm, 1e-6)
            assertTrue(x.grid.startsBar(x.bars.first))
            assertTrue(x.parts.all { x.grid.startsBar(it.beat) })
            assertEquals(song.parts.map { it.kind }, x.parts.map { it.kind })
            // Everything stays where it was, to the bar.
            song.parts.zip(x.parts).forEach { (p, q) -> assertEquals(g.timeAt(p.beat), x.grid.timeAt(q.beat), 4.1 * 60 / 126) }
            for (k in 8 until song.bars.count - 8) {
                val there = x.bars.at(Math.floor(x.grid.beatAt(g.timeAt(song.bars.beat(k)) + 0.1)).toInt())
                if (song.bars.level(k - 1) == song.bars.level(k) && song.bars.level(k + 1) == song.bars.level(k)) assertEquals("$f $k", song.bars.level(k), x.bars.level(there), 0.7)
            }
            assertEquals(song.sung().size, x.sung().size)
        }
        // Whichever beat the bars begin on.
        for (bar in 0..3) for (first in listOf(bar, bar + 4)) {
            val old = BeatGrid.steady(0.0, 120.0, bar)
            val b = Bars(first, ByteArray(10 * Bars.WIDTH) { (it / Bars.WIDTH).toByte() })
            val n = b.halved(old, old.halved())
            assertTrue("$bar $first", old.halved().startsBar(n.first))
            assertTrue(n.count in 4..5)
        }
        assertTrue(song.atTempo(1.0) === song)
    }

    @Test fun `keys as DJs write them`() {
        assertEquals(listOf("8B", "9B", "7B", "8A", "5A", "1B", "1A"), listOf(0, 7, 5, 21, 12, 11, 20).map { Keys.camelot(it) })
        assertNull(Keys.camelot(-1))
        assertEquals(24, (0..23).map { Keys.camelot(it) }.toSet().size)
        // One step apart in number is one step apart for the mixer.
        for (a in 0..11) for (b in 0..11) {
            val d = Math.floorMod(Keys.camelot(a)!!.dropLast(1).toInt() - Keys.camelot(b)!!.dropLast(1).toInt(), 12)
            assertEquals(minOf(d, 12 - d).toDouble(), Keys.distance(a, b), 0.0)
        }
    }

    @Test fun `the owner's fixes are kept, and in everything read`() {
        val store = AnalysisStore(File(temp.root, "x"))
        assertEquals(DjFixes.NONE, store.fixes.get("a"))
        store.put("a", song)
        store.fixes.put("a", DjSongFix(2.0, DjSongFix.Weight.NEVER))
        assertEquals(DjSongFix(2.0, DjSongFix.Weight.NEVER), DjFixes(File(temp.root, "x/fixes")).get("a"))
        assertEquals(song.grid!!.bpm * 2, store.get("a")!!.grid!!.bpm, 1e-6)
        assertEquals(song.grid!!.bpm * 2, store.facts("a")!!.bpm!!, 1e-6)
        // Looked at again: the fix stays.
        store.forget("a")
        store.put("a", song)
        assertEquals(song.grid!!.bpm * 2, store.get("a")!!.grid!!.bpm, 1e-6)
        store.fixes.put("a", DjFixes.NONE)
        assertEquals(song.grid!!.bpm, store.get("a")!!.grid!!.bpm, 1e-6)
        File(temp.root, "x/fixes").mkdirs()
        File(temp.root, "x/fixes/a").writeText("7 MANY")
        assertEquals(DjFixes.NONE, store.fixes.get("a"))
    }

    @Test fun `what the finder before this one found serves until the song is looked at again`() {
        val store = AnalysisStore(File(temp.root, "y"))
        val b = ByteArrayOutputStream()
        DataOutputStream(b).run {
            writeInt(1); writeDouble(200.0); writeDouble(0.1); writeDouble(199.0)
            writeInt(64); writeByte(1); writeByte(5); writeInt(2); writeDouble(0.5); writeDouble(32.5)
            writeFloat(0.9f); writeByte(21); writeByte(7); writeFloat(-9f)
            writeByte(1); writeByte(0); writeDouble(0.5)
            writeInt(4); write(byteArrayOf(1, 2, 3, 4))
        }
        File(temp.root, "y").mkdirs()
        File(temp.root, "y/a").writeBytes(b.toByteArray())
        val a = store.get("a")!!
        assertEquals(120.0, a.grid!!.bpm, 1e-9)
        assertEquals(7f, a.drive)
        assertEquals(-9f, a.loudness)
        assertEquals(4, a.wave.size)
        assertTrue("nobody can tell from the drawing", a.sung().isEmpty())
        assertEquals(120.0, store.facts("a")!!.bpm!!, 1e-9)
        assertTrue("it is ready to be mixed", store.has("a") && a.bars.count > 0)
        assertFalse("but it is looked at again", store.full("a"))
    }
}

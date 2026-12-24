package net.prototux.aare.dj

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.abs
import kotlin.math.min

/**
 * What the beat finder learned about a song, kept so it is done only once. All times are seconds of
 * the song at its own speed. Holds nothing that names the song.
 */
class SongAnalysis(
    val duration: Double,
    /** Where the sound starts and ends (silence at either end left out). */
    val start: Double,
    val end: Double,
    /** Null when no beat was found at all. */
    val grid: BeatGrid?,
    /** 0..1: how sure the grid is. Under [SURE] the song is faded, never beat-matched. */
    val confidence: Float,
    /** 0..11 C to B major, 12..23 C to B minor, -1 unknown. */
    val key: Int,
    /** 1 (calm) to 10 (wild). */
    val energy: Int,
    /** Loudness, about as LUFS counts it. */
    val loudness: Float,
    /** Moments worth jumping to, at most four, in order: first beat, first full part, break, outro. */
    val cues: List<Cue>,
    /** For drawing: [WAVE_RATE] pairs a second, the peak and then the bass, 0..255 each. */
    val wave: ByteArray,
    /** What goes on bar by bar, and the parts the song falls into. Empty without a grid. */
    val bars: Bars = Bars.NONE,
    val parts: List<Part> = emptyList(),
    /** [energy] before it is rounded: most songs lie close together, and a set needs to tell them apart. */
    val drive: Float = energy.toFloat(),
    /** Where the owner wants it mixed in and out, in seconds. Not part of what was found, and not saved with it. */
    val mixIn: Double? = null,
    val mixOut: Double? = null,
    /** 0..1: how likely [grid]'s bars start where the song's do. What needs that asks for [barsSure]. */
    val barSure: Float = confidence,
    /** Where the song drops, in order. */
    val drops: List<Drop> = Drop.of(bars, parts),
    /** Listened to by this finder; if not, [DrawnBeats] made the best of what an older one left. */
    val heard: Boolean = true,
    /** For each bar, how many ms the hits around it lie off the grid; [UNHEARD] where there are too few to tell. Empty: not known. */
    private val loose: ByteArray = ByteArray(0),
) {
    data class Cue(val kind: Kind, val time: Double) {
        enum class Kind { FIRST_BEAT, FULL, BREAK, OUTRO }
    }

    val sure: Boolean get() = grid != null && confidence >= SURE
    /** Sure enough of the bars to change over on a single beat. */
    val barsSure: Boolean get() = sure && heard && barSure >= BAR_SURE
    /** The song's own hits were heard to lie on the grid around [beat]. */
    fun tight(beat: Int): Boolean = loose.isEmpty() || (loose.getOrNull(bars.at(beat))?.toInt() ?: UNHEARD) <= NEAR
    fun cue(kind: Cue.Kind): Double? = cues.firstOrNull { it.kind == kind }?.time

    internal fun copy(
        grid: BeatGrid? = this.grid, confidence: Float = this.confidence, cues: List<Cue> = this.cues, bars: Bars = this.bars, parts: List<Part> = this.parts,
        mixIn: Double? = this.mixIn, mixOut: Double? = this.mixOut, barSure: Float = this.barSure, drops: List<Drop> = this.drops, heard: Boolean = this.heard, loose: ByteArray = this.loose,
    ) = SongAnalysis(duration, start, end, grid, confidence, key, energy, loudness, cues, wave, bars, parts, drive, mixIn, mixOut, barSure, drops, heard, loose)

    /** With the owner's mix points. */
    fun mixedAt(from: Double?, to: Double?) = if (from == null && to == null) this else copy(mixIn = from, mixOut = to)

    /** Counted twice ([factor] 2) or half (0.5) as fast; the same song in every other way. */
    fun atTempo(factor: Double): SongAnalysis {
        if (grid == null || factor == 1.0) return this
        val twice = factor > 1
        val g = if (twice) grid.doubled() else grid.halved()
        val b = if (twice) bars.doubled() else bars.halved(grid, g)
        val p = parts.mapNotNull { p ->
            if (twice) return@mapNotNull Part(p.kind, 2 * p.beat, 2 * p.beats, p.energy)
            // Cuts between the longer bars move to the nearest one.
            fun to(beat: Int) = b.beat(Math.round((g.beatAt(grid.timeAt(beat)) - b.first) / BeatGrid.BAR_BEATS).toInt().coerceIn(0, b.count))
            Part(p.kind, to(p.beat), to(p.end) - to(p.beat), p.energy).takeIf { it.beats > 0 }
        }
        val d = drops.map { d ->
            if (twice) Drop(2 * d.beat, 2 * d.quiet, d.strength, d.opening, d.sure, d.late)
            else { val at = g.beatAt(grid.timeAt(d.beat)); val on = Math.rint(at).toInt(); Drop(on, d.quiet / 2, d.strength, d.opening, d.sure && abs(at - on) < 0.01, d.late) }
        }
        return copy(grid = g, bars = b, parts = p, drops = d, loose = if (loose.isEmpty()) loose else ByteArray(b.count) { k ->
            loose.getOrElse(bars.at(Math.rint(grid.beatAt(g.timeAt(b.beat(k)))).toInt())) { UNHEARD.toByte() } })
    }

    /** Where somebody seems to sing, or a lead moves like a voice, in seconds; an estimate, bar by bar. */
    fun sung(): List<ClosedFloatingPointRange<Double>> {
        val g = grid ?: return emptyList()
        val out = ArrayList<ClosedFloatingPointRange<Double>>()
        var from = -1
        // A breath of one bar does not end it.
        for (k in 0..bars.count) {
            val on = k < bars.count && (bars.voice(k) >= 0.5 || from >= 0 && k + 1 < bars.count && bars.voice(k + 1) >= 0.5)
            if (on && from < 0) from = k
            if (!on && from >= 0) { out += g.timeAt(bars.beat(from))..g.timeAt(bars.beat(k)); from = -1 }
        }
        return out
    }

    fun toBytes(): ByteArray {
        val bytes = ByteArrayOutputStream(wave.size + 256)
        DataOutputStream(bytes).run {
            writeInt(VERSION); writeBoolean(heard)
            writeDouble(duration); writeDouble(start); writeDouble(end)
            writeInt(grid?.step ?: 0)
            grid?.let { g ->
                writeByte(g.bar); writeByte(g.phrase); writeInt(g.anchors.size)
                g.anchors.forEach { writeDouble(it) }
            }
            writeFloat(confidence); writeByte(key); writeByte(energy); writeFloat(drive); writeFloat(loudness)
            writeByte(cues.size)
            cues.forEach { writeByte(it.kind.ordinal); writeDouble(it.time) }
            writeInt(wave.size); write(wave)
            bars.write(this)
            writeInt(parts.size)
            parts.forEach { writeByte(it.kind.ordinal); writeInt(it.beat); writeInt(it.beats); writeByte(it.energy) }
            writeFloat(barSure)
            writeInt(drops.size)
            drops.forEach { writeInt(it.beat); writeInt(it.quiet); writeDouble(it.strength); writeBoolean(it.opening); writeBoolean(it.sure); writeDouble(it.late) }
            writeInt(loose.size); write(loose)
            flush()
        }
        return bytes.toByteArray()
    }

    companion object {
        const val SURE = 0.5f
        const val BAR_SURE = 0.6f
        internal const val UNHEARD = 127
        /** ms the hits may lie off the grid where a mix changes over on one beat. Two songs may add up to twice this; most are within 3. */
        private const val NEAR = 10
        const val WAVE_RATE = 50

        /** Goes up whenever the finder gets better, so songs are looked at again at the next charge. */
        const val VERSION = 3
        /** Without bars and parts: good enough until then. */
        internal const val PLAIN = 1

        /** Null when the bytes are damaged or from another version: the song is simply analysed again. */
        fun fromBytes(b: ByteArray): SongAnalysis? = try {
            val version = DataInputStream(ByteArrayInputStream(b)).readInt()
            read(DataInputStream(ByteArrayInputStream(b)), b.size.toLong(), whole = true)?.let { if (version == VERSION) it else DrawnBeats.better(it) }
        } catch (_: Exception) {
            null
        }

        /** The tempo an older finder gave; null when these are not an older finder's. */
        internal fun oldTempo(b: ByteArray): Double? = DataInputStream(ByteArrayInputStream(b)).let { i -> if (i.readInt() == VERSION) null else facts(DataInputStream(ByteArrayInputStream(b)), b.size.toLong())?.bpm ?: 0.0 }

        /** Only the drawing, by whichever finder. */
        internal fun wave(b: ByteArray): ByteArray? = read(DataInputStream(ByteArrayInputStream(b)), b.size.toLong(), whole = true)?.wave

        internal fun facts(from: DataInputStream, size: Long): DjFacts? =
            read(from, size, whole = false)?.run { DjFacts(grid?.bpm, sure, key, energy, loudness, duration, !heard) }

        /** Not [whole]: without the wave, which is most of it. */
        private fun read(from: DataInputStream, size: Long, whole: Boolean): SongAnalysis? = from.run {
            val version = readInt()
            if (version !in PLAIN..VERSION) return null
            val heard = version == VERSION && readBoolean()
            val duration = readDouble()
            val start = readDouble()
            val end = readDouble()
            val step = readInt()
            val grid = if (step == 0) null else {
                val bar = readByte().toInt()
                val phrase = readByte().toInt()
                val n = readInt()
                require(n in 2..size / 8)
                BeatGrid(DoubleArray(n) { readDouble() }, step, bar, phrase)
            }
            val confidence = readFloat()
            val key = readByte().toInt()
            val energy = readByte().toInt()
            val drive = if (version == PLAIN) energy.toFloat() else readFloat()
            val loudness = readFloat()
            val cues = List(readByte().toInt()) { Cue(Cue.Kind.entries[readByte().toInt()], readDouble()) }
            val wave = if (!whole) ByteArray(0) else ByteArray(readInt().also { require(it in 0..size) }).also { readFully(it) }
            if (!whole) return SongAnalysis(duration, start, end, grid, confidence, key, energy, loudness, cues, wave, drive = drive, heard = heard)
            if (version == PLAIN) {
                val find = grid?.let { PartFinder(it, start, end, DrawnBars(wave)::bar) }
                return SongAnalysis(duration, start, end, grid, confidence, key, energy, loudness, cues, wave, find?.bars ?: Bars.NONE, find?.parts() ?: emptyList(), drive)
            }
            val bars = Bars.read(this)
            val parts = List(readInt().also { require(it in 0..size) }) { Part(Part.Kind.entries[readByte().toInt()], readInt(), readInt(), readByte().toInt()) }
            val a = SongAnalysis(duration, start, end, grid, confidence, key, energy, loudness, cues, wave, bars, parts, drive)
            if (version != VERSION) return a
            val barSure = readFloat()
            val drops = List(readInt().also { require(it in 0..size) }) { Drop(readInt(), readInt(), readDouble(), readBoolean(), readBoolean(), readDouble()) }
            val loose = ByteArray(readInt().also { require(it in 0..size) }).also { readFully(it) }
            a.copy(barSure = barSure, drops = drops, heard = heard, loose = loose)
        }
    }
}

/** Musical keys, 0..11 major and 12..23 minor from C. */
object Keys {
    private val NAMES = listOf("C", "D♭", "D", "E♭", "E", "F", "G♭", "G", "A♭", "A", "B♭", "B")

    /** "Am"; null when it is not known. */
    fun name(key: Int): String? = if (key in 0..23) NAMES[key % 12] + if (key >= 12) "m" else "" else null

    /** "8A": the same key as DJs write it. Neighbours in number, or the other letter with the same number, go together. */
    fun camelot(key: Int): String? = if (key in 0..23) "${(fifths(key) + 7) % 12 + 1}${if (key >= 12) "A" else "B"}" else null

    /** Place on the circle of fifths, 0..11: a minor key sits with the major key that shares its notes. */
    private fun fifths(key: Int): Int = Math.floorMod((if (key >= 12) key - 12 + 3 else key) * 7, 12)

    /**
     * How far apart two keys sound, 0 (the same) to 6: steps around the circle of fifths, and half a
     * step between a major key and its minor. Unknown keys count as 2: neither good nor bad.
     */
    fun distance(a: Int, b: Int): Double {
        if (a < 0 || b < 0) return 2.0
        val d = abs(fifths(a) - fifths(b))
        return min(d, 12 - d) + if ((a >= 12) != (b >= 12)) 0.5 else 0.0
    }
}

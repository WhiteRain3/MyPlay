package net.prototux.aare.dj

import java.io.DataInputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.ln

/**
 * What was found out about each song, one small file a song, under a name that does not say which.
 * Kept out of backups: it is quickly made again and belongs to this phone's files.
 */
class AnalysisStore(private val dir: File) {
    /** Every analysis read here has the owner's tempo in it already. */
    val fixes = DjFixes(File(dir, "fixes"))
    val history = DjHistory(File(dir, "history"))
    internal val heard = DjHeard(File(dir, "heard"), history.names) { history.recent() }
    val sets = DjSetStore(File(dir, "sets"))
    internal val twins = TwinFinder(this, File(dir, "hidden"))

    private fun <T> top(id: String, read: (DataInputStream) -> T): T? = runCatching { File(dir, id).takeIf { it.isFile }?.let { f -> DataInputStream(f.inputStream()).use(read) } }.getOrNull()

    /** Looked at, by whichever finder: what an older one left out is worked out when it is read. */
    fun has(id: String) = top(id) { it.readInt() } in SongAnalysis.PLAIN..SongAnalysis.VERSION

    /** Looked at by the finder as it is now. The others are looked at again, once all have been looked at once. */
    fun full(id: String) = top(id) { it.readInt() == SongAnalysis.VERSION && it.readBoolean() } == true

    /** An older finder's is made better on the way, and kept so. */
    private fun read(id: String): SongAnalysis? {
        val f = File(dir, id)
        val bytes = runCatching { f.takeIf { it.isFile }?.readBytes() }.getOrNull() ?: return null
        val a = SongAnalysis.fromBytes(bytes) ?: return null
        val old = SongAnalysis.oldTempo(bytes) ?: return a
        synchronized(LOCK) { if (top(id) { it.readInt() } != SongAnalysis.VERSION) { tempo(id, old, a.grid?.bpm); write(id, a) } }
        return a
    }

    /** The owner said "twice as fast" of the tempo once found. When another is found now, what was meant stays the same. */
    private fun tempo(id: String, old: Double?, new: Double?) {
        val fix = fixes.get(id)
        if (fix.tempoFactor == 1.0 || old == null || old <= 0 || new == null) return
        val meant = old * fix.tempoFactor
        fixes.put(id, fix.copy(tempoFactor = doubleArrayOf(0.5, 1.0, 2.0).minBy { abs(ln(new * it / meant)) }))
    }

    fun get(id: String): SongAnalysis? = read(id)
        ?.let { a -> fixes.get(id).let { a.atTempo(it.tempoFactor).mixedAt(it.mixIn, it.mixOut) } }

    fun put(id: String, a: SongAnalysis) {
        runCatching {
            dir.mkdirs()
            synchronized(LOCK) { tempo(id, top(id) { SongAnalysis.facts(it, Long.MAX_VALUE)?.bpm }, a.grid?.bpm); write(id, a) }
            File(dir, "$id.bad").delete()
            looked()
        }
    }

    private fun write(id: String, a: SongAnalysis) {
        runCatching {
            val part = File.createTempFile("new", null, dir)
            part.writeBytes(a.toBytes())
            if (!part.renameTo(File(dir, id))) part.delete()
        }
    }

    /** The few facts a list needs, without reading the whole file. */
    fun facts(id: String): DjFacts? = runCatching { File(dir, id).takeIf { it.isFile }?.let { f -> DataInputStream(f.inputStream().buffered()).use { SongAnalysis.facts(it, f.length()) } } }.getOrNull()
        ?.let { f -> f.copy(bpm = f.bpm?.times(fixes.get(id).tempoFactor)) }

    /** Songs that can't be mixed and why, so they are not tried again and again. */
    fun markBad(id: String, why: CantMix) { runCatching { dir.mkdirs(); File(dir, "$id.bad").writeText(why.name); looked() } }
    fun why(id: String): CantMix? {
        val f = File(dir, "$id.bad")
        if (!f.isFile) return null
        return runCatching { CantMix.valueOf(f.readText()) }.getOrDefault(CantMix.UNKNOWN)
    }

    /** It does not even play. */
    fun isBad(id: String) = why(id).let { it != null && it != CantMix.FAILED }

    fun forget(id: String) { File(dir, id).delete(); File(dir, "$id.bad").delete() }

    private fun looked() { File(dir, LAST).run { createNewFile(); setLastModified(System.currentTimeMillis()) } }
    /** When a song was last looked at, as clock time in ms. */
    val lastLooked: Long? get() = File(dir, LAST).lastModified().takeIf { it > 0 }

    /** The drawing as it is, without making anything better first; what of it changes with the file: [stamp]. */
    internal fun wave(id: String): ByteArray? = runCatching { SongAnalysis.wave(File(dir, id).readBytes()) }.getOrNull()
    internal fun stamp(id: String): Long = File(dir, id).lastModified()
    internal val name: String get() = dir.path

    private companion object {
        const val LAST = "last"
        /** For all stores: each caller makes its own, over the same files. */
        val LOCK = Any()
    }
}

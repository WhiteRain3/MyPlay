package net.prototux.aare.dj

import java.io.DataInputStream
import java.io.File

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

    private fun version(id: String) = runCatching { File(dir, id).takeIf { it.isFile }?.let { f -> DataInputStream(f.inputStream()).use { it.readInt() } } }.getOrNull()

    /** Looked at, by whichever finder: what an older one left out is worked out when it is read. */
    fun has(id: String) = version(id).let { it == SongAnalysis.VERSION || it == SongAnalysis.PLAIN }

    /** Looked at by the finder as it is now. The others are looked at again, once all have been looked at once. */
    fun full(id: String) = version(id) == SongAnalysis.VERSION

    fun get(id: String): SongAnalysis? = runCatching { File(dir, id).takeIf { it.isFile }?.readBytes() }.getOrNull()?.let { SongAnalysis.fromBytes(it) }
        ?.let { a -> fixes.get(id).let { a.atTempo(it.tempoFactor).mixedAt(it.mixIn, it.mixOut) } }

    fun put(id: String, a: SongAnalysis) {
        runCatching {
            dir.mkdirs()
            val part = File.createTempFile("new", null, dir)
            part.writeBytes(a.toBytes())
            if (!part.renameTo(File(dir, id))) part.delete()
            File(dir, "$id.bad").delete()
            looked()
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

    private companion object { const val LAST = "last" }
}

package net.prototux.aare.dj

import java.io.File

/**
 * What was found out about each song, one small file a song, under a name that does not say which.
 * Kept out of backups: it is quickly made again and belongs to this phone's files.
 */
class AnalysisStore(private val dir: File) {
    fun has(id: String) = File(dir, id).isFile

    fun get(id: String): SongAnalysis? = runCatching { File(dir, id).takeIf { it.isFile }?.readBytes() }.getOrNull()?.let { SongAnalysis.fromBytes(it) }

    fun put(id: String, a: SongAnalysis) {
        runCatching {
            dir.mkdirs()
            val part = File.createTempFile("new", null, dir)
            part.writeBytes(a.toBytes())
            if (!part.renameTo(File(dir, id))) part.delete()
        }
    }

    /** Songs the phone could not decode, so they are not tried again and again. */
    fun markBad(id: String) { runCatching { dir.mkdirs(); File(dir, "$id.bad").createNewFile() } }
    fun isBad(id: String) = File(dir, "$id.bad").isFile
}

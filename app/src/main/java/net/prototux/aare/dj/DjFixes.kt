package net.prototux.aare.dj

import android.content.Context
import java.io.File

/** What the owner put right about a song by hand. */
data class DjSongFix(
    /** 0.5, 1 or 2: the finder counted twice as fast, right, or half as fast. */
    val tempoFactor: Double = 1.0,
    val weight: Weight = Weight.NORMAL,
    /** Seconds of the song at which it is to take the lead when mixed in, and to give it up when mixed out; the nearest bar counts. Null: as found. */
    val mixIn: Double? = null,
    val mixOut: Double? = null,
) {
    enum class Weight { NEVER, NORMAL, MORE }
}

/** The owner's fixes, a small file for each song that has one, under the same nameless id. Kept when a song is looked at again. */
class DjFixes(private val dir: File) {
    fun get(id: String): DjSongFix = runCatching {
        val said = File(dir, id).takeIf { it.isFile }!!.readText().split(' ')
        // The two mix points came later: a file without them is as good.
        DjSongFix(said[0].toDouble().also { require(it in FACTORS) }, DjSongFix.Weight.valueOf(said[1]), said.getOrNull(2)?.toDoubleOrNull(), said.getOrNull(3)?.toDoubleOrNull())
    }.getOrDefault(NONE)

    fun put(id: String, fix: DjSongFix) {
        require(fix.tempoFactor in FACTORS)
        runCatching {
            if (fix == NONE) { File(dir, id).delete(); return }
            dir.mkdirs()
            val part = File.createTempFile("new", null, dir)
            part.writeText("${fix.tempoFactor} ${fix.weight} ${fix.mixIn ?: "-"} ${fix.mixOut ?: "-"}")
            if (!part.renameTo(File(dir, id))) part.delete()
        }
    }

    companion object {
        val NONE = DjSongFix()
        private val FACTORS = listOf(0.5, 1.0, 2.0)
        fun of(context: Context) = Dj.store(context).fixes
    }
}

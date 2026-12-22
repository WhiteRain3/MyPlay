package net.prototux.aare.dj

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.nio.channels.FileChannel
import kotlin.math.min

/**
 * A decoded song in the app's own cache folder (never on shared storage), mapped into memory: any place can be read at once, for cues
 * and loops, while the memory stays the system's to manage (a five-minute song is about 58 MB).
 *
 * The file is deleted the moment it is opened, so the system frees its space when it is [close]d or
 * when the app goes, however it goes. One thread writes, any may read what is [ready].
 */
class DecodedSong(dir: File, estimate: Long) : Pcm, Closeable {
    private val file = File.createTempFile("deck", ".pcm", dir.apply { mkdirs() })
    private val store = RandomAccessFile(file, "rw")
    /** Pieces of [PIECE] frames, added as they are needed. Replaced whole, so a reader sees all or none. */
    @Volatile private var pieces = emptyArray<ShortBuffer>()
    @Volatile private var whole = false

    @Volatile override var ready = 0L
        private set
    @Volatile override var frames = estimate
        private set

    init { file.delete() }

    /** One more stereo frame. Only the decoder calls this; [publish] lets others see it. */
    private var writing = 0L
    private var out: ShortBuffer? = null

    fun add(left: Float, right: Float) {
        val at = (writing % PIECE).toInt()
        if (at == 0) {
            val map = store.channel.map(FileChannel.MapMode.READ_WRITE, writing * 4, PIECE * 4L)
            pieces += map.order(ByteOrder.nativeOrder()).asShortBuffer().also { out = it }
        }
        out!!.put(2 * at, short(left)).put(2 * at + 1, short(right))
        writing++
    }

    fun publish() { ready = writing; if (writing > frames) frames = writing }

    /** All of it is here: the length is known now. */
    fun finish() { whole = true; frames = writing; ready = writing }

    val finished: Boolean get() = whole

    private fun short(v: Float) = Math.round(v * 32767).coerceIn(-32768, 32767).toShort()

    override fun read(at: Long, dst: FloatArray, dstFrame: Int, n: Int) {
        val all = pieces
        var from = at
        var to = 2 * dstFrame
        var left = n
        while (left > 0) {
            val piece = all[(from / PIECE).toInt()]
            val i = (from % PIECE).toInt()
            val k = min(left, PIECE - i)
            for (s in 2 * i until 2 * (i + k)) dst[to++] = piece.get(s) * (1f / 32767)
            from += k
            left -= k
        }
    }

    /** Call only once no deck plays it any more. The memory itself goes with the last reference. */
    override fun close() { store.close() }

    companion object {
        /**
         * Removes what a crash may have left. A song's file is deleted as soon as it is opened, so this
         * finds one only if the app was killed in that very moment.
         */
        fun sweep(dir: File) {
            dir.listFiles { f -> f.name.startsWith("deck") && f.name.endsWith(".pcm") }?.forEach { it.delete() }
        }

        /** About 22 seconds. */
        const val PIECE = 1 shl 20
    }
}

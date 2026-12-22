package net.prototux.aare.dj

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.nio.channels.FileChannel
import kotlin.math.min

/**
 * A decoded song in the app's own cache folder (never on shared storage), mapped into memory: any place can be read at once, for cues
 * and loops, while the memory stays the system's to manage (a five-minute song is about 58 MB).
 *
 * The file is deleted the moment it is opened, so its space is free again when the last user has [close]d it, or
 * when the app goes, however it goes. Whoever makes it is its first user. One thread writes, any may read what is [ready].
 */
class DecodedSong(dir: File, estimate: Long, private val free: () -> Long = { dir.usableSpace }) : Pcm, Closeable {
    /** The storage is nearly full. */
    class NoSpace : IOException()

    private val file = File.createTempFile("deck", ".pcm", dir.apply { mkdirs() })
    private val store = RandomAccessFile(file, "rw")
    /** Pieces of [PIECE] frames, added as they are needed. Replaced whole, so a reader sees all or none. */
    @Volatile private var pieces = emptyArray<ShortBuffer>()
    @Volatile private var whole = false
    private var users = 1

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
            // Each time anew: a file need not say how long it is, and writing to a full storage this way kills the app.
            if (free() < SPARE_BYTES + PIECE * 4L) throw NoSpace()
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

    @Synchronized override fun keep() { check(users > 0) { "closed already" }; users++ }

    /**
     * The last user's close empties the file: its mappings live on until the garbage collector finds them, and would
     * hold its blocks as long. Nobody may read or write any more then, as every user has said it is done.
     */
    @Synchronized override fun close() {
        if (users == 0 || --users > 0) return
        pieces = emptyArray()
        out = null
        runCatching { store.setLength(0) }
        store.close()
    }

    /** For the tests. */
    internal val descriptor get() = store.fd

    companion object {
        /**
         * Removes what a crash may have left. A song's file is deleted as soon as it is opened, so this
         * finds one only if the app was killed in that very moment.
         */
        fun sweep(dir: File) {
            dir.listFiles { f -> f.name.startsWith("deck") && f.name.endsWith(".pcm") }?.forEach { it.delete() }
        }

        /** Always left free for the rest of the phone. */
        const val SPARE_BYTES = 200L shl 20

        /** About 22 seconds. */
        const val PIECE = 1 shl 20
    }
}

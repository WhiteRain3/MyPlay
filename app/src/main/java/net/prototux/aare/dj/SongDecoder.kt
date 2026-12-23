package net.prototux.aare.dj

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decodes a music file with the phone's own decoders. Blocks; call it from a worker thread. */
class SongDecoder(private val context: Context, private val dir: File, private val rate: Int, private val free: () -> Long = { dir.usableSpace }) {
    enum class Problem {
        /** No sound in it, a kind the phone cannot decode, or a damaged file. */
        UNREADABLE,
        /** Copy-protected: left alone. */
        PROTECTED,
        /** Longer than [MAX_SECONDS]: it would fill the storage. */
        TOO_LONG,
        NO_SPACE,
        CANCELLED;

        /** What is held against the song; null when it is not the song's fault. */
        val cantMix: CantMix? get() = when (this) {
            UNREADABLE -> CantMix.UNREADABLE
            PROTECTED -> CantMix.PROTECTED
            TOO_LONG -> CantMix.TOO_LONG
            NO_SPACE, CANCELLED -> null
        }
    }

    sealed interface Result {
        class Done(val song: DecodedSong) : Result
        class Failed(val why: Problem) : Result
    }

    /**
     * [started] gets the song as soon as it can be played from, while the rest is still coming in.
     * If it fails after that, the song handed over simply ends early. To use it after this returns, [started] must
     * [Pcm.keep] it; the one in [Result.Done] is the caller's to close.
     */
    fun decode(uri: Uri, started: (DecodedSong) -> Unit = {}, cancelled: () -> Boolean = { false }): Result {
        val from = MediaExtractor()
        var codec: MediaCodec? = null
        var song: DecodedSong? = null
        var handed = false
        fun failed(why: Problem): Result {
            // One already playing ends where the decoding did, rather than wait for ever.
            if (handed) song?.finish()
            song?.close()
            return Result.Failed(why)
        }
        try {
            from.setDataSource(context, uri, null)
            val track = (0 until from.trackCount).firstOrNull {
                from.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return failed(Problem.UNREADABLE)
            val format = from.getTrackFormat(track)
            val seconds = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1e6 else 0.0
            if (seconds > MAX_SECONDS) return failed(Problem.TOO_LONG)
            dir.mkdirs()
            if (free() < (seconds.coerceAtLeast(300.0) * rate * 4).toLong() + DecodedSong.SPARE_BYTES) return failed(Problem.NO_SPACE)
            from.selectTrack(track)
            if (from.drmInitData != null || locked(from.sampleFlags)) return failed(Problem.PROTECTED)
            val made = DecodedSong(dir, (seconds * rate).toLong(), free).also { song = it }
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(format, null, null, 0)
            c.start()
            val sound = Sound(made, format)
            val info = MediaCodec.BufferInfo()
            var allIn = false
            var idle = 0
            while (true) {
                if (cancelled()) return failed(Problem.CANCELLED)
                if (!allIn) {
                    val i = c.dequeueInputBuffer(WAIT_US)
                    if (i >= 0) {
                        val n = from.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            allIn = true
                        } else {
                            c.queueInputBuffer(i, 0, n, from.sampleTime, 0)
                            from.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, WAIT_US)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) sound.format(c.outputFormat)
                if (o < 0) {
                    // A decoder that was given everything and says nothing more has stopped working.
                    if (allIn && ++idle > MAX_IDLE) return failed(Problem.UNREADABLE)
                    continue
                }
                idle = 0
                if (info.size > 0) sound.add(c.getOutputBuffer(o)!!, info.offset, info.size)
                c.releaseOutputBuffer(o, false)
                made.publish()
                if (made.ready > (MAX_SECONDS + 60L) * rate) return failed(Problem.TOO_LONG)
                if (!handed && made.ready > START_SECONDS * rate) { handed = true; started(made) }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            sound.finish()
            made.finish()
            if (made.frames == 0L) return failed(Problem.UNREADABLE)
            if (!handed) { handed = true; started(made) }
            return Result.Done(made)
        } catch (_: DecodedSong.NoSpace) {
            return failed(Problem.NO_SPACE)
        } catch (_: Exception) {
            // Whatever the phone's decoder makes of a bad file. The message could hold its name: not logged.
            return failed(Problem.UNREADABLE)
        } finally {
            runCatching { codec?.release() }
            runCatching { from.release() }
        }
    }

    /** Turns what the decoder gives (any rate, any number of channels, 16 bit or float) into the mixer's. */
    private inner class Sound(private val to: DecodedSong, first: MediaFormat) {
        private var channels = 0
        private var inRate = 0
        private var float = false
        private var change: Resampler? = null
        private var x = FloatArray(0)

        init { format(first) }

        fun format(f: MediaFormat) {
            val c = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val r = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
            channels = c
            if (r == inRate) return
            finish()
            inRate = r
            change = Resampler(r, rate, 2)
        }

        fun add(b: ByteBuffer, offset: Int, size: Int) {
            b.order(ByteOrder.nativeOrder())
            val bytes = if (float) 4 else 2
            val n = size / bytes / channels
            if (x.size < 2 * n) x = FloatArray(2 * n)
            for (i in 0 until n) for (ch in 0..1) {
                // One channel goes to both sides; of more than two, the front pair is used.
                val at = offset + (i * channels + if (channels > 1) ch else 0) * bytes
                x[2 * i + ch] = if (float) b.getFloat(at) else b.getShort(at) / 32768f
            }
            change?.run(x, 0, n) { to.add(it[0], it[1]) }
        }

        fun finish() { change?.finish { to.add(it[0], it[1]) } }
    }

    companion object {
        /** The flags of a sample say it is encrypted; -1 when there is none. */
        internal fun locked(flags: Int) = flags > 0 && flags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0

        const val MAX_SECONDS = 20 * 60
        private const val START_SECONDS = 5
        private const val WAIT_US = 5_000L
        private const val MAX_IDLE = 400
    }
}

/** Reads a decoded song through once and finds its beats. Takes a second or more. */
fun analyse(song: Pcm, rate: Int, cancelled: () -> Boolean = { false }): SongAnalysis? {
    val finder = SongAnalyzer(rate, 2)
    val x = FloatArray(2 * 4096)
    var at = 0L
    while (at < song.frames) {
        if (cancelled()) return null
        val n = minOf(4096L, song.frames - at).toInt()
        song.read(at, x, 0, n)
        finder.feed(x, n)
        at += n
    }
    return finder.finish()
}

/** Finds out about [s] and keeps it, or keeps that it did not work. Null then, and when [cancelled]. */
internal fun look(s: DjSong, pcm: Pcm, rate: Int, store: AnalysisStore, cancelled: () -> Boolean): SongAnalysis? {
    val a = try {
        analyse(pcm, rate, cancelled)
    } catch (_: Throwable) {
        // Not enough memory counts too. The message is not logged.
        if (!cancelled()) store.markBad(s.id, CantMix.FAILED)
        return null
    }
    return a?.also { store.put(s.id, it) }
}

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
        val to = Storing(started)
        val why = try { through(uri, to, cancelled) } catch (_: DecodedSong.NoSpace) { Problem.NO_SPACE }
        return if (why == null) Result.Done(to.song!!) else { to.fail(); Result.Failed(why) }
    }

    /**
     * Finds out about a song straight from the phone's decoder: nothing is stored, and its sample rate is changed once
     * instead of twice.
     */
    fun listen(uri: Uri, cancelled: () -> Boolean): Listened {
        val to = Listening()
        val why = through(uri, to, cancelled)
        if (why != null) return Listened(null, why.cantMix)
        return try { Listened(to.finish(), null) } catch (_: Throwable) { Listened(null, CantMix.FAILED) }
    }

    /** Where a song's sound goes. */
    private interface Out {
        /** Before anything is decoded; a problem ends it. */
        fun begin(seconds: Double): Problem? = null
        fun format(rate: Int)
        /** [n] frames, stereo. */
        fun add(x: FloatArray, n: Int)
        /** After each piece. */
        fun next() {}
        /** All of it came; the frames there are, at [rate]. */
        fun end()
        val frames: Long
        val rate: Int
    }

    private inner class Storing(private val started: (DecodedSong) -> Unit) : Out {
        var song: DecodedSong? = null
        private var handed = false
        private var from = 0
        private var change: Resampler? = null
        override val rate get() = this@SongDecoder.rate
        override val frames get() = song?.ready ?: 0

        override fun begin(seconds: Double): Problem? {
            dir.mkdirs()
            if (free() < (seconds.coerceAtLeast(300.0) * rate * 4).toLong() + DecodedSong.SPARE_BYTES) return Problem.NO_SPACE
            song = DecodedSong(dir, (seconds * rate).toLong(), free)
            return null
        }

        override fun format(rate: Int) {
            if (rate == from) return
            finish()
            from = rate
            change = Resampler(rate, this.rate, 2)
        }

        override fun add(x: FloatArray, n: Int) { change?.run(x, 0, n) { song!!.add(it[0], it[1]) } }
        private fun finish() { change?.finish { song!!.add(it[0], it[1]) } }
        override fun next() { song!!.publish(); if (!handed && frames > START_SECONDS * rate) hand() }
        override fun end() { finish(); song!!.finish(); if (!handed && frames > 0) hand() }
        private fun hand() { handed = true; started(song!!) }

        fun fail() {
            // One already playing ends where the decoding did, rather than wait for ever.
            if (handed) song?.finish()
            song?.close()
        }
    }

    private class Listening : Out {
        private var finder: SongAnalyzer? = null
        private var change: Resampler? = null
        private val one = FloatArray(2)
        /** Not the file's fault: told apart from a file that can't be read. */
        private var broke: Throwable? = null
        override var rate = 1
        override var frames = 0L

        // Some decoders only find the true rate on the way: the finder keeps the one it began with.
        override fun format(rate: Int) {
            if (frames == 0L) { this.rate = rate; finder = null } else change = if (rate == this.rate) null else Resampler(rate, this.rate, 2)
        }

        override fun add(x: FloatArray, n: Int) {
            if (broke != null) return
            try {
                val f = finder ?: SongAnalyzer(rate, 2).also { finder = it }
                val c = change
                if (c == null) { f.feed(x, n); frames += n } else c.run(x, 0, n) { one[0] = it[0]; one[1] = it[1]; f.feed(one, 1); frames++ }
            } catch (e: Throwable) { broke = e; finder = null }
        }

        override fun end() {}
        fun finish(): SongAnalysis { broke?.let { throw it }; return finder!!.finish() }
    }

    /** Decodes all of [uri] into [to]; what went wrong, or null. */
    private fun through(uri: Uri, to: Out, cancelled: () -> Boolean): Problem? {
        val from = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            from.setDataSource(context, uri, null)
            val track = (0 until from.trackCount).firstOrNull {
                from.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return Problem.UNREADABLE
            val format = from.getTrackFormat(track)
            val seconds = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1e6 else 0.0
            if (seconds > MAX_SECONDS) return Problem.TOO_LONG
            from.selectTrack(track)
            if (from.drmInitData != null || locked(from.sampleFlags)) return Problem.PROTECTED
            to.begin(seconds)?.let { return it }
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(format, null, null, 0)
            c.start()
            val sound = Sound(to, format)
            val info = MediaCodec.BufferInfo()
            var allIn = false
            var idle = 0
            while (true) {
                if (cancelled()) return Problem.CANCELLED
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
                    if (allIn && ++idle > MAX_IDLE) return Problem.UNREADABLE
                    continue
                }
                idle = 0
                if (info.size > 0) sound.add(c.getOutputBuffer(o)!!, info.offset, info.size)
                c.releaseOutputBuffer(o, false)
                to.next()
                if (to.frames > (MAX_SECONDS + 60L) * to.rate) return Problem.TOO_LONG
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            to.end()
            return if (to.frames == 0L) Problem.UNREADABLE else null
        } catch (e: DecodedSong.NoSpace) {
            throw e
        } catch (_: Exception) {
            // Whatever the phone's decoder makes of a bad file. The message could hold its name: not logged.
            return Problem.UNREADABLE
        } finally {
            runCatching { codec?.release() }
            runCatching { from.release() }
        }
    }

    /** Turns what the decoder gives (any number of channels, 16 bit or float) into two channels of floats. */
    private class Sound(private val to: Out, first: MediaFormat) {
        private var channels = 0
        private var float = false
        private var x = FloatArray(0)

        init { format(first) }

        fun format(f: MediaFormat) {
            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
            to.format(f.getInteger(MediaFormat.KEY_SAMPLE_RATE))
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
            to.add(x, n)
        }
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

/** What came of listening to a song. Neither: it was broken off, or it is not the song's fault. */
class Listened(val analysis: SongAnalysis?, val why: CantMix?)

/** Finds out about one song; a stand-in for [SongDecoder.listen] in the tests. */
fun interface DjListener {
    fun listen(song: DjSong, cancelled: () -> Boolean): Listened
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
    return a?.let { store.put(s.id, it); store.get(s.id) ?: it }
}

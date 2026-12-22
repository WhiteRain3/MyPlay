package net.prototux.aare.dj

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/** Where the mixer's sound goes. Used from the DJ's audio thread only. */
interface DjOutput {
    /** False when the phone gives no output. */
    fun open(rate: Int): Boolean
    /** Waits until there is room. False when the output has died. */
    fun write(x: FloatArray, frames: Int): Boolean
    /** Frames written but not yet played. */
    val waiting: Int
    /** Stops after what is written, and keeps the output for later. */
    fun rest()
    fun close()
}

/** One [AudioTrack], as music, like any player's: so it takes the way to the car that music takes. */
class PhoneOutput : DjOutput {
    private var track: AudioTrack? = null
    private var written = 0L

    override fun open(rate: Int): Boolean {
        track?.let { return true }
        track = runCatching {
            val format = AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build()
            val least = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            AudioTrack.Builder().setAudioAttributes(ATTRIBUTES).setAudioFormat(format).setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(least * 2, rate / 1000 * BUFFER_MS * 8)).build()
                .takeIf { it.state == AudioTrack.STATE_INITIALIZED }
        }.getOrNull()
        written = 0
        return track != null
    }

    override fun write(x: FloatArray, frames: Int): Boolean {
        val t = track ?: return false
        if (t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
        var at = 0
        while (at < 2 * frames) {
            val n = t.write(x, at, 2 * frames - at, AudioTrack.WRITE_BLOCKING)
            if (n <= 0) { close(); return false }
            at += n
        }
        written += frames
        return true
    }

    override val waiting: Int
        get() = track?.let { ((written.toInt() - it.playbackHeadPosition).coerceAtLeast(0)) } ?: 0

    override fun rest() { track?.let { runCatching { it.stop() } }; written = 0 }

    override fun close() { track?.let { runCatching { it.release() } }; track = null; written = 0 }

    companion object {
        const val BUFFER_MS = 100
        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }
}

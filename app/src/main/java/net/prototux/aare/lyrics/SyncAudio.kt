package net.prototux.aare.lyrics

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaRecorder

/**
 * LS-1 part 2: the phone's mic for [SyncMeasure]: 16 kHz mono, no processing asked for (voice recognition:
 * no automatic gain); what it reads goes only into the caller's buffer.
 */
class PhoneMic : SyncMeasure.Mic {
    private var rec: AudioRecord? = null
    private var shorts = ShortArray(0)
    /** A capture timestamp: (frame, System.nanoTime's clock). */
    private var stamp: Pair<Long, Long>? = null

    @SuppressLint("MissingPermission") // the caller checked RECORD_AUDIO (LyricsEngine.measure)
    override fun start(): Boolean {
        val rate = SyncChirp.RATE
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate * 2 / 5))
        }.getOrNull() ?: return false
        rec = r
        if (r.state != AudioRecord.STATE_INITIALIZED) return false
        r.startRecording()
        return r.recordingState == AudioRecord.RECORDSTATE_RECORDING
    }

    override fun read(buf: FloatArray): Int {
        val r = rec ?: return -1
        if (shorts.size != buf.size) shorts = ShortArray(buf.size)
        val n = r.read(shorts, 0, shorts.size)
        if (n < 0) return n
        for (i in 0 until n) buf[i] = shorts[i] / 32768f
        val t = AudioTimestamp()
        if (r.getTimestamp(t, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) stamp = t.framePosition to t.nanoTime
        return n
    }

    override fun capturedNanos(frame: Long): Long? =
        stamp?.let { (f, ns) -> ns + (frame - f) * 1_000_000_000L / SyncChirp.RATE }

    override fun release() {
        rec?.let { runCatching { it.stop() }; it.release() }
        rec = null
        shorts = ShortArray(0)
    }
}

/**
 * LS-1 part 2: plays the chirp as music (so it takes the music's path: captured for the car, or Bluetooth, or
 * the phone's speaker), and notes when its frames are presented.
 */
class MusicPathSpeaker : SyncMeasure.Speaker {
    override val rate = 48_000
    private var track: AudioTrack? = null
    private var stamp: Pair<Long, Long>? = null

    override fun play(pcm: FloatArray): Boolean {
        release()
        val shorts = ShortArray(pcm.size) { (pcm[it] * VOLUME * 32767f).toInt().toShort() }
        val t = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(shorts.size * 2).build()
        }.getOrNull() ?: return false
        track = t
        if (t.write(shorts, 0, shorts.size) != shorts.size) return false
        t.play()
        return t.playState == AudioTrack.PLAYSTATE_PLAYING
    }

    override fun tick() {
        val t = track ?: return
        val ts = AudioTimestamp()
        if (t.getTimestamp(ts) && ts.framePosition > 0) stamp = ts.framePosition to ts.nanoTime
    }

    override fun presentedNanos(frame: Long): Long? =
        stamp?.let { (f, ns) -> ns + (frame - f) * 1_000_000_000L / rate }

    override fun release() {
        track?.let { runCatching { it.stop() }; it.release() }
        track = null
        stamp = null
    }

    private companion object { const val VOLUME = 0.5f }
}

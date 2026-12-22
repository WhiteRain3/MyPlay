package net.prototux.aare.lyrics

/**
 * LS-1 part 2: measures how late the music is heard on the current route, with the phone's mic.
 *
 * [ATTEMPTS] times: a chirp ([SyncChirp]) is played through the music's own path ([Speaker]); the mic ([Mic])
 * listens meanwhile; the delay is when the mic heard it minus when the phone played it, both on the same clock
 * (the audio timestamps). The attempts must agree ([SyncChirp.agree]).
 *
 * Privacy (the dispatcher's conditions): the mic is opened only here, for these few seconds; what it hears stays
 * in memory, in this object, and is dropped at the end; the mic is released on every way out: done, not heard,
 * an error, or [cancel] (Back, driving off, the car gone). Nothing about it is logged but the result in ms.
 */
class SyncMeasure(private val mic: Mic, private val speaker: Speaker) {
    /** The phone's microphone, [SyncChirp.RATE] mono. */
    interface Mic {
        fun start(): Boolean
        /** Fills [buf] (−1..1); the count read, or < 0 on an error. */
        fun read(buf: FloatArray): Int
        /** When frame [frame] (counted from [start]) was captured, System.nanoTime's clock; null until known. */
        fun capturedNanos(frame: Long): Long?
        fun release()
    }

    /** Plays the chirp through the music's path. */
    interface Speaker {
        val rate: Int
        /** Starts playing [pcm] (−1..1); false if it can't. */
        fun play(pcm: FloatArray): Boolean
        /** When frame [frame] of what was played is presented on the phone, System.nanoTime's clock; null until known. */
        fun presentedNanos(frame: Long): Long?
        /** Called as the mic reads (every 20 ms) while it plays: a moment to note the audio timestamp. */
        fun tick() {}
        fun release()
    }

    sealed interface Result {
        /** Heard [ms] after the phone played it. */
        data class Measured(val ms: Long) : Result
        /** Not heard clearly, or the attempts didn't agree. */
        data object NotHeard : Result
        data object Failed : Result
        data object Cancelled : Result
        /** The phone's mic isn't allowed (the car says where to allow it; nothing was opened). */
        data object NoMic : Result
    }

    @Volatile private var cancelled = false

    /** Stops as soon as it can (any thread); [run] then returns [Result.Cancelled] with the mic released. */
    fun cancel() { cancelled = true }

    /** Blocking (a worker thread). */
    fun run(): Result {
        try {
            if (!mic.start()) return Result.Failed
            val found = ArrayList<Long>()
            repeat(ATTEMPTS) {
                if (cancelled) return Result.Cancelled
                val ms = attempt() ?: return if (cancelled) Result.Cancelled else Result.Failed
                if (ms >= 0) found += ms
            }
            if (cancelled) return Result.Cancelled
            return SyncChirp.agree(found)?.let { Result.Measured(it) } ?: Result.NotHeard
        } catch (e: Exception) {
            return if (cancelled) Result.Cancelled else Result.Failed
        } finally {
            runCatching { speaker.release() }
            runCatching { mic.release() }
        }
    }

    private var micFrames = 0L

    /** One chirp: its delay in ms, −1 if not heard, null on an error or cancel. */
    private fun attempt(): Long? {
        val lead = speaker.rate * LEAD_MS / 1000
        val chirp = SyncChirp.samples(speaker.rate)
        val pcm = FloatArray(lead + chirp.size + speaker.rate * TAIL_MS / 1000).also { chirp.copyInto(it, lead) }
        val from = micFrames
        val rec = FloatArray(SyncChirp.RATE * LISTEN_MS / 1000)
        if (!speaker.play(pcm)) return null
        val buf = FloatArray(SyncChirp.RATE / 50) // 20 ms
        var at = 0
        while (at < rec.size) {
            if (cancelled) return null
            val n = mic.read(buf)
            if (n < 0) return null
            speaker.tick()
            val k = minOf(n, rec.size - at)
            buf.copyInto(rec, at, 0, k)
            at += k
            micFrames += n
        }
        val k = SyncChirp.find(rec) ?: return -1L
        val heard = mic.capturedNanos(from + k) ?: return -1L
        val played = speaker.presentedNanos(lead.toLong()) ?: return -1L
        val ms = (heard - played) / 1_000_000
        return if (ms in 0..MAX_MS) ms else -1L
    }

    companion object {
        const val ATTEMPTS = 3
        /** Silence before the chirp (the paused song's tail, the path waking up). */
        const val LEAD_MS = 300
        const val TAIL_MS = 100
        /** How long the mic listens per chirp: the lead, the chirp and up to about a second of delay. */
        const val LISTEN_MS = 1_800
        const val MAX_MS = 1_400L
    }
}

package net.prototux.aare.dj

import android.os.Process
import android.os.SystemClock
import java.util.concurrent.ConcurrentLinkedQueue

/** The audio thread: turns [AutoDj] into sound, block by block, and takes orders between blocks. */
internal class DjAudio(private val output: DjOutput, private val rate: Int, drop: (Pcm) -> Unit = { it.close() }, private val died: () -> Unit) : Thread("myplay-dj") {
    /** How things stood a moment ago. */
    class Now(val position: Double, val speed: Double, val untilMix: Double, val mixing: Boolean, val progress: Double, val mixLeft: Double, val at: Long)

    private val dj = AutoDj(Mixer(rate)).apply { onDrop = drop }
    private val orders = ConcurrentLinkedQueue<(AutoDj) -> Unit>()
    private val lock = Object()
    @Volatile private var over = false
    @Volatile var now = Now(0.0, 1.0, Double.NaN, false, 0.0, 0.0, 0)
        private set

    /** Runs [order] on the audio thread before the next block. */
    fun tell(order: (AutoDj) -> Unit) {
        orders += order
        synchronized(lock) { lock.notifyAll() }
    }

    fun quit() {
        over = true
        synchronized(lock) { lock.notifyAll() }
    }

    override fun run() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        val block = FloatArray(2 * Mixer.BLOCK)
        var tail = 0
        var count = 0
        while (!over) {
            while (true) (orders.poll() ?: break)(dj)
            if (dj.playing) tail = TAIL
            if (tail == 0) {
                look()
                synchronized(lock) { if (orders.isEmpty() && !over) lock.wait(1000) }
                continue
            }
            // A few blocks more after a pause: the fade out, and what the limiter still holds.
            if (!dj.playing && --tail == 0) { output.rest(); continue }
            dj.render(block, Mixer.BLOCK)
            if (!output.open(rate) || !output.write(block, Mixer.BLOCK)) {
                // Once more with a new output (a route can take the old one away); then give up.
                if (!output.open(rate) || !output.write(block, Mixer.BLOCK)) { dj.pause(); tail = 0; died() }
            }
            if (count++ % 5 == 0) look()
        }
        output.close()
        // Songs handed over in the last moment are dropped too.
        while (true) (orders.poll() ?: break)(dj)
        dj.stop()
    }

    private fun look() {
        val late = output.waiting.toDouble() / rate
        now = Now((dj.position - late * dj.speed).coerceAtLeast(0.0), dj.speed, dj.untilMix, dj.mixing, dj.progress, dj.mixLeft, SystemClock.elapsedRealtime())
    }

    private companion object { const val TAIL = 4 }
}

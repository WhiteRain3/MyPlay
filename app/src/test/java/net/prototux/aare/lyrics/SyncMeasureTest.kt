package net.prototux.aare.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * LS-1 part 2: the measurement in a simulated cabin: the phone plays, the car's speakers play [delayMs] later,
 * the mic hears it. And the dispatcher's condition: the mic is released on every way out.
 */
class SyncMeasureTest {
    private val micRate = SyncChirp.RATE
    private val nanosPerFrame = 1_000_000_000L / micRate

    private inner class Cabin(val delayMs: Long, val gain: Float = 0.3f, val onRead: (Int) -> Unit = {}) {
        var frame = 0L
        val chirpsAt = ArrayList<Long>() // mic frames where a chirp starts being heard
        var reads = 0
        var micReleased = 0
        var speakerReleased = 0
        var micStarted = false
        var failReadAt = -1
        var throwAt = -1
        private val chirp = SyncChirp.samples(micRate)
        private val noise = Random(3)

        val mic = object : SyncMeasure.Mic {
            override fun start(): Boolean { micStarted = true; return true }
            override fun read(buf: FloatArray): Int {
                reads++
                onRead(reads)
                if (reads == failReadAt) return -1
                if (reads == throwAt) throw IllegalStateException("mic gone")
                for (i in buf.indices) {
                    val f = frame + i
                    var v = (noise.nextFloat() * 2 - 1) * 0.02f
                    for (c in chirpsAt) { val j = f - c; if (j in chirp.indices) v += chirp[j.toInt()] * gain }
                    buf[i] = v
                }
                frame += buf.size
                return buf.size
            }
            override fun capturedNanos(frame: Long): Long = 1_000_000_000L + frame * nanosPerFrame
            override fun release() { micReleased++ }
        }

        /** The phone presents its first frame 5 ms after play() (the mic's frame then). */
        private var playStartNanos = 0L
        val speaker = object : SyncMeasure.Speaker {
            override val rate = 48_000
            override fun play(pcm: FloatArray): Boolean {
                playStartNanos = mic.capturedNanos(frame)!! + 5_000_000
                val leadNanos = SyncMeasure.LEAD_MS * 1_000_000L
                chirpsAt += (playStartNanos + leadNanos + delayMs * 1_000_000 - 1_000_000_000L) / nanosPerFrame
                return true
            }
            override fun presentedNanos(frame: Long): Long = playStartNanos + frame * 1_000_000_000L / rate
            override fun release() { speakerReleased++ }
        }
    }

    @Test fun itMeasuresTheDelay() {
        for (d in listOf(0L, 180L, 650L)) {
            val cabin = Cabin(d)
            val r = SyncMeasure(cabin.mic, cabin.speaker).run()
            assertTrue("$d: $r", r is SyncMeasure.Result.Measured && abs(r.ms - d) <= 1)
            assertEquals(1, cabin.micReleased)
        }
    }

    @Test fun notHeardKeepsNothing() {
        val cabin = Cabin(200, gain = 0f)
        assertEquals(SyncMeasure.Result.NotHeard, SyncMeasure(cabin.mic, cabin.speaker).run())
        assertEquals(1, cabin.micReleased)
        assertEquals(1, cabin.speakerReleased)
    }

    @Test fun aDelayBeyondTheListeningIsNotHeard() {
        val cabin = Cabin(1_600)
        assertEquals(SyncMeasure.Result.NotHeard, SyncMeasure(cabin.mic, cabin.speaker).run())
        assertEquals(1, cabin.micReleased)
    }

    /** Back, driving off or the car gone while it listens: it stops, and the mic is released. */
    @Test fun cancellingReleasesTheMic() {
        for (at in listOf(1, 40, 95, 200)) {
            lateinit var m: SyncMeasure
            val cabin = Cabin(200, onRead = { if (it == at) m.cancel() })
            m = SyncMeasure(cabin.mic, cabin.speaker)
            assertEquals("cancel at read $at", SyncMeasure.Result.Cancelled, m.run())
            assertEquals(1, cabin.micReleased)
            assertEquals(1, cabin.speakerReleased)
            assertTrue("stopped at once, not after the whole listen", cabin.reads <= at + 1)
        }
    }

    @Test fun cancelledBeforeItStartsStillReleases() {
        val cabin = Cabin(200)
        val m = SyncMeasure(cabin.mic, cabin.speaker)
        m.cancel()
        assertEquals(SyncMeasure.Result.Cancelled, m.run())
        assertEquals(0, cabin.reads)
        assertEquals(1, cabin.micReleased)
    }

    @Test fun aMicErrorReleasesTheMic() {
        val cabin = Cabin(200).apply { failReadAt = 30 }
        assertEquals(SyncMeasure.Result.Failed, SyncMeasure(cabin.mic, cabin.speaker).run())
        assertEquals(1, cabin.micReleased)
        val thrown = Cabin(200).apply { throwAt = 30 }
        assertEquals(SyncMeasure.Result.Failed, SyncMeasure(thrown.mic, thrown.speaker).run())
        assertEquals(1, thrown.micReleased)
        assertEquals(1, thrown.speakerReleased)
    }

    @Test fun aMicThatWontStartIsReleasedToo() {
        val cabin = Cabin(200)
        val mic = object : SyncMeasure.Mic by cabin.mic { override fun start() = false }
        assertEquals(SyncMeasure.Result.Failed, SyncMeasure(mic, cabin.speaker).run())
        assertEquals(1, cabin.micReleased)
    }
}

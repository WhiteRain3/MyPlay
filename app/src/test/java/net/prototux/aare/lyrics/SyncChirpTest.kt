package net.prototux.aare.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/** LS-1 part 2: finding the chirp in a recording, and the agreement rule. */
class SyncChirpTest {
    private val rate = SyncChirp.RATE
    private val chirp = SyncChirp.samples()

    /** 2 s of a cabin: noise, a "song" (a few tones), and the chirp at [at] samples, quieter, with an echo. */
    private fun cabin(at: Int?, chirpLevel: Float = 0.2f, noise: Float = 0.05f, music: Float = 0.1f, seed: Int = 1): FloatArray {
        val r = Random(seed)
        val rec = FloatArray(rate * 2) { i ->
            val t = i.toDouble() / rate
            (r.nextFloat() * 2 - 1) * noise + music * (sin(2 * PI * 220 * t) + 0.5 * sin(2 * PI * 330 * t) + 0.3 * sin(2 * PI * 1_760 * t)).toFloat()
        }
        if (at != null) for (j in chirp.indices) {
            rec[at + j] += chirp[j] * chirpLevel
            val echo = at + j + rate * 12 / 1000 // a reflection 12 ms later, weaker
            if (echo < rec.size) rec[echo] += chirp[j] * chirpLevel * 0.4f
        }
        return rec
    }

    @Test fun theChirpIsFoundToTheSample() {
        for (at in listOf(1_000, 7_777, 20_000)) assertEquals(at, SyncChirp.find(cabin(at)))
    }

    @Test fun itIsFoundUnderMusicAndNoise() {
        val at = 9_600 // 600 ms
        val found = SyncChirp.find(cabin(at, chirpLevel = 0.05f, noise = 0.08f, music = 0.3f))
        assertNotNull(found)
        assertTrue("within 1 ms", abs(found!! - at) <= rate / 1000)
    }

    @Test fun nothingIsFoundWithoutIt() {
        for (seed in 1..3) assertNull(SyncChirp.find(cabin(null, seed = seed)))
    }

    @Test fun silenceIsNotAMatch() {
        assertNull(SyncChirp.find(FloatArray(rate)))
    }

    @Test fun tooShortARecordingIsNotAMatch() {
        assertNull(SyncChirp.find(FloatArray(chirp.size - 1)))
    }

    @Test fun measurementsMustAgree() {
        assertEquals(120L, SyncChirp.agree(listOf(118, 120, 131)))
        assertEquals(121L, SyncChirp.agree(listOf(119, 121, 450))) // one echo out: the two that agree
        assertNull(SyncChirp.agree(listOf(100, 200, 300)))
        assertNull(SyncChirp.agree(listOf(120)))
        assertNull(SyncChirp.agree(emptyList()))
    }
}

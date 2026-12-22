package net.prototux.aare.dj

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DspTest {
    private val rate = 48_000
    private fun tone(hz: Double, seconds: Double = 1.0, level: Double = 0.5) =
        FloatArray(2 * (rate * seconds).toInt()) { (level * sin(2 * PI * hz * (it / 2) / rate)).toFloat() }

    private fun blocks(x: FloatArray, n: Int = 480, f: (FloatArray) -> Unit): FloatArray {
        val out = FloatArray(x.size)
        val t = FloatArray(2 * n)
        for (k in 0 until x.size / (2 * n)) {
            System.arraycopy(x, k * 2 * n, t, 0, 2 * n)
            f(t)
            System.arraycopy(t, 0, out, k * 2 * n, 2 * n)
        }
        return out
    }

    /** Level out over level in, in dB, once settled. */
    private fun change(hz: Double, f: (FloatArray) -> Unit): Double {
        val x = tone(hz)
        val y = blocks(x, f = f)
        return gainToDb(rms(y, rate, y.size - 2000) / rms(x, rate, y.size - 2000))
    }

    @Test fun `the bass kill takes the bass and nothing else`() {
        fun kill(hz: Double) = ThreeBands(rate).let { b -> change(hz) { x -> b.run(x, 480, 0f, 1f, 1f) } }
        assertTrue(kill(50.0) < -40)
        assertTrue(kill(90.0) < -25)
        assertEquals(0.0, kill(600.0), 0.5)
        assertEquals(0.0, kill(6000.0), 0.5)
    }

    @Test fun `split and put together again it is as loud as before`() {
        for (hz in listOf(40.0, 120.0, 200.0, 350.0, 1000.0, 2500.0, 4000.0, 12_000.0)) {
            val b = ThreeBands(rate)
            // One gain a hair off, so that it does run split.
            assertEquals("$hz", 0.0, change(hz) { x -> b.run(x, 480, 1f, 1f, 0.999f) }, 0.05)
        }
    }

    @Test fun `all open is the untouched sound`() {
        val x = tone(440.0)
        val b = ThreeBands(rate)
        val s = SweepFilter(rate)
        assertArrayEquals(x, blocks(x) { b.run(it, 480, 1f, 1f, 1f); s.run(it, 480, 0f) }, 0f)
    }

    /** The biggest step between two samples: a click shows as one far over the tone's own. */
    private fun step(y: FloatArray) = (2 until y.size).maxOf { abs(y[it] - y[it - 2]) }

    @Test fun `turning things does not click`() {
        val x = tone(100.0)
        val own = step(x)
        val b = ThreeBands(rate)
        var k = 0
        assertEquals("bass", own, step(blocks(x) { b.run(it, 480, if (k++ / 10 % 2 == 0) 1f else 0f, 1f, 1f) }), own)
        val s = SweepFilter(rate)
        k = 0
        assertEquals("filter", own, step(blocks(x) { s.run(it, 480, sin(k++ / 15.0).toFloat()) }), own)
    }

    @Test fun `the filter takes the highs one way and the lows the other`() {
        fun at(p: Float, hz: Double) = SweepFilter(rate).let { s -> change(hz) { x -> s.run(x, 480, p) } }
        assertTrue(at(-1f, 5000.0) < -30)
        assertTrue(at(-1f, 60.0) > -2)
        assertTrue(at(1f, 100.0) < -30)
        assertTrue(at(1f, 12_000.0) > -3)
    }

    @Test fun `the limiter holds the ceiling and leaves the rest alone`() {
        val quiet = tone(300.0, level = 0.9)
        val l = Limiter(rate)
        val y = blocks(quiet) { l.run(it, 480) }
        for (i in 0 until 40_000) assertEquals(quiet[i], y[i + 2 * l.delay], 1e-6f)
        val r = Random(2)
        val wild = FloatArray(2 * rate) { (r.nextGaussian() * if (it / 9600 % 2 == 0) 0.9 else 0.1).toFloat() }
        val m = Limiter(rate)
        assertTrue(blocks(wild) { m.run(it, 480) }.maxOf { abs(it) } <= 0.981f)
    }

    @Test fun `changing the sample rate keeps the sound`() {
        for ((from, to) in listOf(44_100 to 48_000, 48_000 to 44_100, 22_050 to 48_000, 96_000 to 48_000)) {
            val x = FloatArray(from) { sin(2 * PI * 1000 * it / from).toFloat() }
            val y = Floats()
            val rs = Resampler(from, to, 1)
            var i = 0
            while (i < x.size) { val n = minOf(777, x.size - i); rs.run(x, i, n) { y.add(it[0]) }; i += n }
            rs.finish { y.add(it[0]) }
            assertEquals("$from to $to", to.toDouble(), y.size.toDouble(), 20.0)
            var e = 0.0
            for (k in 200 until y.size - 200) e = max(e, abs(y.a[k] - sin(2 * PI * 1000 * k / to)))
            assertTrue("$from to $to: off by ${gainToDb(e)} dB", gainToDb(e) < -60)
        }
        // Too high for the new rate: gone, not folded back as another note.
        val high = FloatArray(48_000) { sin(2 * PI * 15_000 * it / 48_000).toFloat() }
        val y = Floats()
        Resampler(48_000, 22_050, 1).run(high, 0, high.size) { y.add(it[0]) }
        assertTrue(gainToDb(rms(y.a, 500, y.size) * sqrt(2.0)) < -55)
    }
}

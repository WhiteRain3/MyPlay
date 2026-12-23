package net.prototux.aare.dj

import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowMediaExtractor
import org.robolectric.shadows.util.DataSource

/** The way from a file to a deck. The phone's decoders are stood in for by ones that pass sound through. */
@RunWith(RobolectricTestRunner::class)
class SongDecoderTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val dir = File(context.cacheDir, "dj-test")

    private fun song(name: String, seconds: Double, rate: Int, channels: Int, claim: Double = seconds): Uri {
        val mime = "audio/raw-test"
        val n = (seconds * rate).toInt()
        val b = ByteBuffer.allocate(n * channels * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until n) for (ch in 0 until channels) b.putShort((10_000 * sin(2 * PI * 440 * i / rate) * if (ch == 1) 0.5 else 1.0).toInt().toShort())
        val f = MediaFormat.createAudioFormat(mime, rate, channels).apply { setLong(MediaFormat.KEY_DURATION, (claim * 1e6).toLong()) }
        val uri = Uri.parse("content://test/$name")
        ShadowMediaExtractor.addTrack(DataSource.toDataSource(context, uri, null), f, b.array())
        // Like a real decoder, whole frames at a time.
        ShadowMediaCodec.addDecoder(mime, ShadowMediaCodec.CodecConfig(12_288, 12_288) { i, o -> o.put(i) })
        return uri
    }

    private fun decode(uri: Uri, cancelled: () -> Boolean = { false }) = SongDecoder(context, dir, 48_000).decode(uri, cancelled = cancelled)

    @Test fun `any rate and number of channels comes out as the mixer wants it`() {
        for ((rate, channels) in listOf(48_000 to 2, 44_100 to 2, 22_050 to 1, 48_000 to 6)) {
            val r = decode(song("$rate-$channels", 2.0, rate, channels)) as SongDecoder.Result.Done
            assertEquals(96_000.0, r.song.frames.toDouble(), 30.0)
            assertTrue(r.song.finished)
            val x = FloatArray(2 * 90_000)
            r.song.read(1000, x, 0, 90_000)
            for (i in 0 until 90_000 step 7) {
                val want = 10_000 / 32_768.0 * sin(2 * PI * 440 * (i + 1000) / 48_000)
                assertEquals("$rate $channels at $i", want, x[2 * i].toDouble(), 0.002)
                assertEquals(if (channels > 1) want / 2 else want, x[2 * i + 1].toDouble(), 0.002)
            }
            r.song.close()
        }
        assertEquals("nothing is left on the storage", 0, dir.listFiles().orEmpty().size)
    }

    @Test fun `protected songs are told by their flags`() {
        assertTrue(SongDecoder.locked(android.media.MediaExtractor.SAMPLE_FLAG_ENCRYPTED or android.media.MediaExtractor.SAMPLE_FLAG_SYNC))
        assertTrue(!SongDecoder.locked(android.media.MediaExtractor.SAMPLE_FLAG_SYNC) && !SongDecoder.locked(-1))
    }

    @Test fun `a song longer than one piece`() {
        val s = DecodedSong(dir, 10)
        val n = DecodedSong.PIECE + 5000
        for (i in 0 until n) s.add(i % 1000 / 1000f, -(i % 1000) / 1000f)
        assertEquals(0L, s.ready)
        s.publish()
        assertEquals(n.toLong(), s.frames)
        val x = FloatArray(2 * 4000)
        s.read(DecodedSong.PIECE - 2000L, x, 0, 4000)
        for (i in 0 until 4000) {
            val v = (DecodedSong.PIECE - 2000 + i) % 1000 / 1000f
            assertTrue(abs(x[2 * i] - v) < 1e-4 && abs(x[2 * i + 1] + v) < 1e-4)
        }
        s.finish()
        s.close()
    }

    @Test fun `what cannot be played is said, never thrown`() {
        fun why(r: SongDecoder.Result) = (r as SongDecoder.Result.Failed).why
        assertEquals(SongDecoder.Problem.UNREADABLE, why(decode(Uri.parse("content://test/none"))))
        assertEquals(SongDecoder.Problem.TOO_LONG, why(decode(song("long", 1.0, 48_000, 2, claim = 3600.0))))
        assertEquals(SongDecoder.Problem.CANCELLED, why(decode(song("cancel", 1.0, 48_000, 2)) { true }))
        assertEquals(0, dir.listFiles().orEmpty().size)
    }

    @Test fun `the space is free once the last user is done, whoever that is`() {
        val s = DecodedSong(dir, 0)
        repeat(DecodedSong.PIECE + 10) { s.add(0.1f, 0.1f) }
        s.finish()
        // Another handle on the same (already deleted) file, as the mappings are to the system.
        val fd = File("/proc/self/fd").listFiles()!!.first { runCatching { java.nio.file.Files.readSymbolicLink(it.toPath()).toString() }.getOrDefault("").startsWith(dir.path) }
        java.io.RandomAccessFile(fd, "r").use { same ->
            assertEquals(DecodedSong.PIECE * 8L, same.length())
            s.keep()
            s.close()
            assertEquals("a deck still has it", DecodedSong.PIECE * 8L, same.length())
            s.read(0, FloatArray(20), 0, 10)
            s.close()
            assertEquals(0L, same.length())
            s.close() // once too often does no harm
        }
    }

    @Test fun `a file that does not say how long it is stops before the storage is full`() {
        var free = 700L shl 20
        val tight = SongDecoder(context, dir, 48_000) { free.also { free -= 100L shl 20 } }
        var got: DecodedSong? = null
        val r = tight.decode(song("unsaid", 130.0, 48_000, 2, claim = 0.0), { it.keep(); got = it })
        assertEquals(SongDecoder.Problem.NO_SPACE, (r as SongDecoder.Result.Failed).why)
        assertTrue("what is playing already ends there", got!!.finished && got!!.frames > 0)
        got!!.close()
        val none = SongDecoder(context, dir, 48_000) { 210L shl 20 }.decode(song("none", 1.0, 48_000, 2))
        assertEquals(SongDecoder.Problem.NO_SPACE, (none as SongDecoder.Result.Failed).why)
        assertEquals(0, dir.listFiles().orEmpty().size)
    }

    @Test fun `from a file to its beats`() {
        val m = MadeUpSongs.band(MadeUpSongs.steady(122.0, 40), 22_050)
        val s = DecodedSong(dir, 0)
        for (i in 0 until m.sound.size / 2) s.add(m.sound[2 * i], m.sound[2 * i + 1])
        s.finish()
        assertEquals(122.0, analyse(s, 22_050)!!.grid!!.bpm, 0.1)
        assertEquals(null, analyse(s, 22_050) { true })
        s.close()
    }
}

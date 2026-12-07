package net.prototux.aare.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

/** LY-1: lyrics inside song files, from hand-made ID3v2 and FLAC headers. */
class EmbeddedLyricsTest {
    private fun be32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun le32(v: Int) = byteArrayOf(v.toByte(), (v ushr 8).toByte(), (v ushr 16).toByte(), (v ushr 24).toByte())
    private fun safe(v: Int) = byteArrayOf(((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(), ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte())

    private fun frame(id: String, body: ByteArray) = id.toByteArray() + be32(body.size) + byteArrayOf(0, 0) + body

    private fun id3v23(vararg frames: ByteArray): ByteArray {
        val all = frames.fold(ByteArray(0)) { a, f -> a + f }
        return "ID3".toByteArray() + byteArrayOf(3, 0, 0) + safe(all.size) + all + ByteArray(16) // the audio after
    }

    @Test fun usltPlain() {
        val body = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "First line\nSecond line".toByteArray()
        val f = EmbeddedLyrics.read(id3v23(frame("TIT2", byteArrayOf(3) + "T".toByteArray()), frame("USLT", body)))!!
        assertEquals("First line\nSecond line", f.plain)
        assertNull(f.synced)
    }

    @Test fun syltSyncedInMilliseconds() {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(2, 1) + byteArrayOf(0)) // utf-8, ms, lyrics, empty descriptor
        out.write("Hello".toByteArray() + byteArrayOf(0) + be32(1_500))
        out.write("World".toByteArray() + byteArrayOf(0) + be32(62_250))
        val f = EmbeddedLyrics.read(id3v23(frame("SYLT", out.toByteArray())))!!
        val l = Lrc.parse(f.synced!!)
        assertEquals(listOf(1_500L, 62_250L), l.lines.map { it.timeMs })
        assertEquals(listOf("Hello", "World"), l.lines.map { it.text })
    }

    @Test fun flacVorbisComments() {
        val comments = listOf("TITLE=Song", "LYRICS=[00:01.00]one\n[00:02.00]two").map { it.toByteArray() }
        val vc = le32(6) + "vendor".toByteArray() + le32(comments.size) + comments.fold(ByteArray(0)) { a, c -> a + le32(c.size) + c }
        val streaminfo = byteArrayOf(0x00) + byteArrayOf(0, 0, 4) + ByteArray(4)
        val block = byteArrayOf(0x84.toByte()) + byteArrayOf((vc.size shr 16).toByte(), (vc.size shr 8).toByte(), vc.size.toByte()) + vc
        val f = EmbeddedLyrics.read("fLaC".toByteArray() + streaminfo + block)!!
        assertEquals(2, Lrc.parse(f.synced!!).lines.size)
    }

    @Test fun nothingInOtherFilesOrTruncated() {
        assertNull(EmbeddedLyrics.read("RIFFxxxxWAVE".toByteArray()))
        assertNull(EmbeddedLyrics.read(id3v23(frame("TIT2", byteArrayOf(3) + "T".toByteArray()))))
        assertNull(EmbeddedLyrics.read(id3v23(frame("USLT", byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "x".toByteArray())).copyOf(14)))
    }

    @Test fun stamp() {
        assertEquals("[01:02.25]", Lrc.stamp(62_250))
    }

    /** The Reviewer: malformed tags give nothing, never an exception. */
    @Test fun malformedTagsGiveNothing() {
        val huge = "USLT".toByteArray() + be32(Int.MAX_VALUE - 2) + byteArrayOf(0, 0) + ByteArray(8)
        assertNull(EmbeddedLyrics.read(id3v23(huge)))
        // An extended header flag with too few bytes, and a negative extended size.
        assertNull(EmbeddedLyrics.read("ID3".toByteArray() + byteArrayOf(3, 0, 0x40) + safe(2) + ByteArray(2)))
        assertNull(EmbeddedLyrics.read("ID3".toByteArray() + byteArrayOf(3, 0, 0x40) + safe(20) + be32(-100) + ByteArray(16)))
        // FLAC: a vorbis block with a negative vendor length, and one too short for its count.
        val bad = le32(-5) + ByteArray(8)
        assertNull(EmbeddedLyrics.read("fLaC".toByteArray() + byteArrayOf(0x84.toByte(), 0, 0, bad.size.toByte()) + bad))
        assertNull(EmbeddedLyrics.read("fLaC".toByteArray() + byteArrayOf(0x84.toByte(), 0, 0, 2) + ByteArray(2)))
    }
}

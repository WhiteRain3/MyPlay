package net.prototux.aare.lyrics

import java.nio.charset.Charset

/**
 * LY-1: lyrics kept inside a song file: ID3v2 (MP3) SYLT (synced) and USLT (plain) frames, and
 * FLAC's Vorbis comments (LYRICS, SYNCEDLYRICS, UNSYNCEDLYRICS). Synced lyrics come back as LRC
 * text. MyPlay's own reader of the published formats; pure, from the file's first bytes.
 */
object EmbeddedLyrics {
    data class Found(val synced: String?, val plain: String?)

    /** Lyrics in [head] (the start of the file), or null. */
    fun read(head: ByteArray): Found? = when {
        head.size >= 10 && head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() -> id3(head)
        head.size >= 4 && String(head, 0, 4, Charsets.ISO_8859_1) == "fLaC" -> flac(head)
        else -> null
    }?.takeIf { !it.synced.isNullOrBlank() || !it.plain.isNullOrBlank() }

    /** How many bytes of the file to read for [read]: the whole ID3 tag (at most [MAX]). */
    fun tagSize(first10: ByteArray): Int {
        if (first10.size < 10 || first10[0] != 'I'.code.toByte()) return 1 shl 20
        return (10 + synchsafe(first10, 6)).coerceAtMost(MAX)
    }

    const val MAX = 8 shl 20

    private fun id3(b: ByteArray): Found? {
        val major = b[3].toInt()
        if (major !in 3..4) return null
        val flags = b[5].toInt()
        val end = (10 + synchsafe(b, 6)).coerceAtMost(b.size)
        var p = 10
        if (flags and 0x40 != 0) { // extended header
            if (p + 4 > end) return null
            val ext = if (major == 4) synchsafe(b, p).toLong() else int32(b, p).toLong() + 4
            if (ext < 0 || p + ext > end) return null
            p += ext.toInt()
        }
        var synced: String? = null
        var plain: String? = null
        while (p + 10 <= end) {
            val id = String(b, p, 4, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val size = if (major == 4) synchsafe(b, p + 4) else int32(b, p + 4)
            val body = p + 10
            if (size <= 0 || size > end - body) break // no overflow: compared as a remainder
            when (id) {
                "USLT" -> if (plain == null) plain = uslt(b, body, size)
                "SYLT" -> if (synced == null) synced = sylt(b, body, size)
            }
            p = body + size
        }
        return Found(synced, plain)
    }

    private fun uslt(b: ByteArray, at: Int, size: Int): String? {
        if (size < 5) return null
        val enc = b[at].toInt()
        var p = at + 4 // encoding, language
        val end = at + size
        p = afterTerminator(b, p, end, enc) // the descriptor
        if (p > end) return null
        return decode(b, p, end - p, enc).trim().ifEmpty { null }
    }

    private fun sylt(b: ByteArray, at: Int, size: Int): String? {
        if (size < 7) return null
        val enc = b[at].toInt()
        val format = b[at + 4].toInt() // 2: milliseconds, 1: MPEG frames
        if (format != 2) return null
        val end = at + size
        var p = afterTerminator(b, at + 6, end, enc) // the descriptor
        val out = StringBuilder()
        while (p < end) {
            val textEnd = terminator(b, p, end, enc)
            if (textEnd < 0 || textEnd + width(enc) + 4 > end) break
            val text = decode(b, p, textEnd - p, enc).trimStart('\n', '\r').trimEnd()
            val t = int32(b, textEnd + width(enc)).toLong()
            out.append(Lrc.stamp(t)).append(text).append('\n')
            p = textEnd + width(enc) + 4
        }
        return out.toString().ifBlank { null }
    }

    private fun flac(b: ByteArray): Found? {
        var p = 4
        while (p + 4 <= b.size) {
            val header = b[p].toInt() and 0xFF
            val last = header and 0x80 != 0
            val type = header and 0x7F
            val len = ((b[p + 1].toInt() and 0xFF) shl 16) or ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)
            val body = p + 4
            if (len < 0 || len > b.size - body) return null
            if (type == 4) return vorbis(b, body, len)
            if (last) return null
            p = body + len
        }
        return null
    }

    private fun vorbis(b: ByteArray, at: Int, len: Int): Found? {
        val end = at + len
        var p = at
        if (p + 4 > end) return null
        val vendor = le32(b, p)
        if (vendor < 0 || vendor > end - p - 4) return null
        p += 4 + vendor
        if (p + 4 > end) return null
        val count = le32(b, p); p += 4
        if (count < 0) return null
        var synced: String? = null
        var plain: String? = null
        repeat(count.coerceAtMost(10_000)) {
            if (p + 4 > end) return@repeat
            val n = le32(b, p); p += 4
            if (n < 0 || n > end - p) return Found(synced, plain)
            val c = String(b, p, n, Charsets.UTF_8); p += n
            val eq = c.indexOf('=')
            if (eq > 0) {
                val key = c.substring(0, eq).uppercase()
                val v = c.substring(eq + 1)
                when (key) {
                    "SYNCEDLYRICS" -> synced = v
                    "LYRICS", "UNSYNCEDLYRICS" -> if (Lrc.parse(v).synced) { if (synced == null) synced = v } else if (plain == null) plain = v
                }
            }
        }
        return Found(synced, plain)
    }

    private fun width(enc: Int) = if (enc == 1 || enc == 2) 2 else 1

    /** Where the text that starts at [p] ends (its terminator), or -1. */
    private fun terminator(b: ByteArray, p: Int, end: Int, enc: Int): Int {
        var i = p
        if (width(enc) == 1) { while (i < end) { if (b[i].toInt() == 0) return i; i++ } }
        else { while (i + 1 < end) { if (b[i].toInt() == 0 && b[i + 1].toInt() == 0) return i; i += 2 } }
        return -1
    }

    private fun afterTerminator(b: ByteArray, p: Int, end: Int, enc: Int): Int =
        terminator(b, p, end, enc).let { if (it < 0) end + 1 else it + width(enc) }

    private fun decode(b: ByteArray, p: Int, n: Int, enc: Int): String {
        if (n <= 0) return ""
        val cs: Charset = when (enc) { 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> Charsets.ISO_8859_1 }
        return String(b, p, n, cs).trimEnd('\u0000')
    }

    private fun synchsafe(b: ByteArray, p: Int): Int =
        ((b[p].toInt() and 0x7F) shl 21) or ((b[p + 1].toInt() and 0x7F) shl 14) or ((b[p + 2].toInt() and 0x7F) shl 7) or (b[p + 3].toInt() and 0x7F)

    private fun int32(b: ByteArray, p: Int): Int =
        ((b[p].toInt() and 0xFF) shl 24) or ((b[p + 1].toInt() and 0xFF) shl 16) or ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)

    private fun le32(b: ByteArray, p: Int): Int =
        (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)
}

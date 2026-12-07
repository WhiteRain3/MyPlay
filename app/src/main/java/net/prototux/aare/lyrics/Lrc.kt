package net.prototux.aare.lyrics

/**
 * LY-1: lyrics as lines in time. Synced lyrics come as LRC ("[01:02.34]a line"); plain lyrics are
 * lines with no times. MyPlay's own parser; pure.
 */
object Lrc {
    data class Line(val timeMs: Long, val text: String)

    data class Lyrics(
        /** In time order; for plain lyrics every time is -1. */
        val lines: List<Line>,
        val synced: Boolean,
    ) {
        val isEmpty: Boolean get() = lines.none { it.text.isNotBlank() }
    }

    private val TIME = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val OFFSET = Regex("(?i)^\\[offset:\\s*([+-]?\\d+)\\s*]")
    private val TAG = Regex("^\\[[a-zA-Z]+:.*]$")
    private val WORD = Regex("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>")

    /**
     * An LRC text: several times on one line ("[00:12.00][01:30.50]chorus"), [offset:] (ms; a
     * positive offset shows lines earlier), times in ms or cs, empty lines kept as gaps, word-level
     * <mm:ss.xx> times dropped, metadata tags ([ar:], [ti:]…) left out. No timed line at all: plain.
     */
    fun parse(text: String): Lyrics {
        var offset = 0L
        val out = ArrayList<Line>()
        val plain = ArrayList<String>()
        for (raw in text.replace("\r\n", "\n").replace('\r', '\n').lines()) {
            val line = raw.trim()
            val off = OFFSET.find(line)
            if (off != null) { offset = off.groupValues[1].toLongOrNull() ?: 0; continue }
            val times = ArrayList<Long>()
            var rest = line
            while (true) {
                val m = TIME.find(rest) ?: break
                if (m.range.first != 0) break
                times += ms(m)
                rest = rest.substring(m.range.last + 1)
            }
            if (times.isEmpty()) {
                if (TAG.matches(line)) continue
                plain += line
                continue
            }
            val words = WORD.replace(rest, "").replace(Regex("\\s{2,}"), " ").trim()
            for (t in times) out += Line((t - offset).coerceAtLeast(0), words)
        }
        if (out.isEmpty()) {
            val lines = plain.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }.map { Line(-1, it) }
            return Lyrics(lines, synced = false)
        }
        return Lyrics(out.sortedBy { it.timeMs }, synced = true)
    }

    private fun ms(m: MatchResult): Long {
        val min = m.groupValues[1].toLong()
        val sec = m.groupValues[2].toLong()
        val frac = m.groupValues[3]
        val fracMs = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.take(3).toLong() }
        return (min * 60 + sec) * 1000 + fracMs
    }

    /** "[mm:ss.xx]" for [ms]. */
    fun stamp(ms: Long): String {
        val t = ms.coerceAtLeast(0)
        return "[%02d:%02d.%02d]".format(t / 60_000, (t / 1000) % 60, (t % 1000) / 10)
    }

    /** Plain lyrics as given (one line each). */
    fun plain(text: String): Lyrics =
        Lyrics(text.replace("\r\n", "\n").lines().map { it.trim() }.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }.map { Line(-1, it) }, false)

    /**
     * The line playing at [positionMs] (with the user's [offsetMs] added: a positive offset shows
     * lines later), or -1 before the first. Synced only.
     */
    fun current(lyrics: Lyrics, positionMs: Long, offsetMs: Long = 0): Int {
        if (!lyrics.synced || lyrics.lines.isEmpty()) return -1
        val at = positionMs - offsetMs
        var lo = 0
        var hi = lyrics.lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lyrics.lines[mid].timeMs <= at) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }

    /** For plain lyrics: the line as far down as the song has played (an estimate). */
    fun proportional(lyrics: Lyrics, positionMs: Long, durationMs: Long): Int {
        if (lyrics.lines.isEmpty() || durationMs <= 0) return 0
        val f = (positionMs.toDouble() / durationMs).coerceIn(0.0, 1.0)
        return (f * (lyrics.lines.size - 1)).toInt()
    }
}

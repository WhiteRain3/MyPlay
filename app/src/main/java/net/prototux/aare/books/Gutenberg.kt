package net.prototux.aare.books

/**
 * AB-1: the text of a book from Project Gutenberg (gutenberg.org), to follow along while parked.
 * LibriVox names the text a reading was made from; when that is a Gutenberg book, its plain text
 * is split into chapters and each LibriVox section is matched to one, where the two line up. MyPlay's
 * own implementation; pure.
 */
object Gutenberg {
    /** The Gutenberg book number in a link ("…gutenberg.org/ebooks/120", "…/etext/120"); null otherwise. */
    fun ebookNumber(url: String?): Int? {
        if (url == null || !url.contains("gutenberg.org", ignoreCase = true)) return null
        return Regex("/(?:ebooks|etext|files|cache/epub)/(\\d+)").find(url)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** The plain UTF-8 text of book [n]. */
    fun textUrl(n: Int) = "https://www.gutenberg.org/cache/epub/$n/pg$n.txt"

    /** The book itself: Gutenberg's header and licence footer cut off (the whole text when the marks are missing). */
    fun body(text: String): String {
        val lines = text.replace("\r\n", "\n").lines()
        val start = lines.indexOfFirst { START.containsMatchIn(it) }
        val end = lines.indexOfFirst { END.containsMatchIn(it) }
        val from = if (start >= 0) start + 1 else 0
        val to = if (end > from) end else lines.size
        return lines.subList(from, to).joinToString("\n").trim()
    }

    private val START = Regex("^\\*\\*\\*\\s*START OF (THE|THIS) PROJECT GUTENBERG", RegexOption.IGNORE_CASE)
    private val END = Regex("^\\*\\*\\*\\s*END OF (THE|THIS) PROJECT GUTENBERG", RegexOption.IGNORE_CASE)

    data class Chapter(val heading: String, val text: String)

    /**
     * The chapters of [body], at lines like "CHAPTER IV", "Chapter 4. The Sea Cook", "BOOK II" or
     * "PART ONE". A table of contents lists them too, so a heading counts only with text under it.
     */
    fun chapters(body: String): List<Chapter> {
        val lines = body.lines()
        val starts = lines.indices.filter { HEADING.matches(lines[it].trim()) }
        val out = ArrayList<Chapter>()
        for ((k, at) in starts.withIndex()) {
            val next = starts.getOrNull(k + 1) ?: lines.size
            val text = lines.subList(at + 1, next).joinToString("\n").trim()
            if (text.length < MIN_CHAPTER_CHARS) continue // a contents line
            out += Chapter(lines[at].trim(), text)
        }
        return out
    }

    private val HEADING = Regex("(?i)^(chapter|book|part|canto|act|letter)\\s+([ivxlcdm]+|\\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\\b[.:]?.{0,80}$")
    private const val MIN_CHAPTER_CHARS = 200

    /**
     * The chapter for LibriVox section [index] (0-based) of [sections], or null when the text can't
     * be matched: only where the counts line up (the same, or one more chapter than sections, a
     * preface read as part of the first). "Where possible", as the owner asked.
     */
    fun forSection(chapters: List<Chapter>, index: Int, sections: Int): Chapter? {
        if (chapters.isEmpty() || sections <= 0 || index !in 0 until sections) return null
        return when (chapters.size) {
            sections -> chapters[index]
            sections + 1 -> chapters[index + 1]
            else -> null
        }
    }

    /** How far down the chapter's text to be for [positionMs] of [durationMs]: an estimate (0..1), as reading pace is even enough. */
    fun followFraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}

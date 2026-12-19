package net.prototux.aare

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * BG-1 (the owner: "a button for when something goes wrong"): the "Something went wrong" button
 * action saves what the log says about the last [WINDOW_MS] on the phone, with the version, the
 * time and what the car screen showed, so it can be read and shared later, away from the car.
 *
 * One small text file per snapshot, in the app's own files (no other app can read them; nothing is
 * sent anywhere). The log is meant to hold no song titles, search text, places or addresses
 * already; [scrub] takes out anything that still looks personal (e-mail addresses, phone numbers,
 * coordinates, hardware addresses) before a line is written. At most [KEEP] are kept. The phone
 * shares one as a file (its FileProvider), never as text, which a long log could make too large.
 */
object ProblemSnapshot {
    /** How far back the log goes in a snapshot. */
    const val WINDOW_MS = 3 * 60_000L
    /** The newest this many are kept; older ones are deleted when a new one is saved. */
    const val KEEP = 20
    private const val DIR = "problems"
    private const val PREFIX = "myplay-problem-"

    /** A saved snapshot: its file and when it was taken. */
    data class Saved(val file: File, val atMs: Long) {
        val name: String get() = file.name
    }

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "problem-snapshot").apply { isDaemon = true } }

    /** "myplay-problem-20261219-015522.txt", local time. */
    fun fileName(atMs: Long): String = PREFIX + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(atMs)) + ".txt"

    private fun dir(context: Context) = File(context.filesDir, DIR)

    /**
     * Saves a snapshot on a background thread; [done] gets the saved one (or null) on that thread.
     * [screen] is what the car showed, read by the caller on the main thread.
     */
    fun saveAsync(context: Context, screen: String, atMs: Long = System.currentTimeMillis(), done: (Saved?) -> Unit) {
        val app = context.applicationContext
        val lines = DiagLog.lines.value
        io.execute { done(runCatching { save(app, screen, lines, atMs) }.getOrNull()) }
    }

    /** Writes the snapshot of [lines] at [atMs] and prunes the old ones. */
    fun save(context: Context, screen: String, lines: List<String>, atMs: Long): Saved {
        val d = dir(context).apply { mkdirs() }
        val f = File(d, fileName(atMs))
        f.writeText(text(screen, lines, atMs))
        list(context).drop(KEEP).forEach { it.file.delete() }
        return Saved(f, atMs)
    }

    /** The snapshot's text: a short head, then the log's last [WINDOW_MS], scrubbed. */
    fun text(screen: String, lines: List<String>, atMs: Long): String = buildString {
        appendLine("MyPlay problem snapshot")
        appendLine("Taken: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(atMs)))
        appendLine("MyPlay: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Car screen: ${scrub(screen)}")
        appendLine()
        val recent = recent(lines, atMs)
        appendLine("Log, the last ${WINDOW_MS / 60_000} minutes (${recent.size} lines; anything that looked personal taken out):")
        recent.forEach { appendLine(scrub(it)) }
    }

    /** The log lines stamped within [WINDOW_MS] before [nowMs] (a little after too, for clocks). */
    fun recent(lines: List<String>, nowMs: Long): List<String> =
        lines.filter { l -> stampMs(l, nowMs)?.let { it in (nowMs - WINDOW_MS)..(nowMs + 60_000) } == true }

    /**
     * When [line] was logged: DiagLog stamps "dd/MM HH:mm:ss" with no year, so the year is the one
     * that puts it closest before [nowMs]. Null for a line without a stamp.
     */
    fun stampMs(line: String, nowMs: Long): Long? {
        val m = STAMP.find(line) ?: return null
        val (dd, mm, h, min, s) = m.destructured
        val c = Calendar.getInstance().apply { timeInMillis = nowMs }
        c.set(c.get(Calendar.YEAR), mm.toInt() - 1, dd.toInt(), h.toInt(), min.toInt(), s.toInt())
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis > nowMs + 24 * 3600_000L) c.add(Calendar.YEAR, -1)
        return c.timeInMillis
    }

    private val STAMP = Regex("^(\\d{2})/(\\d{2}) (\\d{2}):(\\d{2}):(\\d{2})")
    private val EMAIL = Regex("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+")
    private val MAC = Regex("(?<![0-9A-Fa-f:])([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}(?![0-9A-Fa-f:])")
    /** A phone number with its + or trunk 0: then at least seven more digits, spaces, dashes or brackets. */
    private val PHONE = Regex("(?<![\\w.])(\\+|0)\\d[\\d ()-]{5,}\\d(?![\\w.])")
    /**
     * A local number without + or 0 (the Reviewer): three or more groups of 2 to 4 digits joined by
     * spaces or dashes ("555 123 4567", "555-123-4567"), seven digits or more in all; or one run of 9
     * to 12 digits. A date (2026-12-19), a time (01:55:22), a version (0.1.82), a plain count of up to 8
     * digits and an epoch time in ms (13 digits) stay.
     */
    private val LOCAL_PHONE = Regex("(?<![\\w.:/-])\\d{2,4}(?:[ -]\\d{2,4}){2,}(?![\\w.:/-])|(?<![\\w.:/-])\\d{9,12}(?![\\w.:/-])")
    private val ISO_DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
    /** A place: a latitude and longitude pair ("52.520008,13.404954", "52.52001 13.40495")... */
    private val LAT_LON = Regex("(?<![\\w.])-?\\d{1,2}\\.\\d{3,}\\s*[, ]\\s*-?\\d{1,3}\\.\\d{3,}(?![\\w.])")
    /** ...or one number named as one ("lat 52.5200", "lon=13.4049", "longitude: 13.40"). */
    private val NAMED_COORD = Regex("(?i)\\b(lat|lng|lon|latitude|longitude)\\b(\\W{0,3})-?\\d{1,3}\\.\\d{2,}")

    /** [line] without what looks personal (the stamp kept). */
    fun scrub(line: String): String {
        val stamp = STAMP.find(line)?.value.orEmpty()
        val rest = line.substring(stamp.length)
        return stamp + rest
            .replace(EMAIL, "<e-mail>")
            .replace(MAC, "<hardware address>")
            .replace(LAT_LON, "<place>")
            .replace(NAMED_COORD) { "${it.groupValues[1]}${it.groupValues[2]}<place>" }
            .replace(PHONE, "<phone number>")
            .replace(LOCAL_PHONE) { m ->
                val digits = m.value.count(Char::isDigit)
                if (digits < 7 || ISO_DATE.matches(m.value)) m.value else "<phone number>"
            }
    }

    /** The saved snapshots, newest first. */
    fun list(context: Context): List<Saved> =
        dir(context).listFiles { f -> f.isFile && f.name.startsWith(PREFIX) && f.name.endsWith(".txt") }.orEmpty()
            .map { Saved(it, atMs(it.name) ?: it.lastModified()) }
            .sortedByDescending { it.atMs }

    private fun atMs(name: String): Long? = runCatching {
        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).parse(name.removePrefix(PREFIX).removeSuffix(".txt"))?.time
    }.getOrNull()

    fun read(saved: Saved): String = runCatching { saved.file.readText() }.getOrDefault("")

    fun delete(saved: Saved): Boolean = saved.file.delete()
}

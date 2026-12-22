package net.prototux.aare.lyrics

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import net.prototux.aare.Settings
import java.security.MessageDigest

/**
 * LS-1 (the owner: "sometimes the lyrics and the audio is out of sync… sometimes it all is fine"):
 * how much later the sound is heard than the music app's position says, so the lyrics wait for it.
 *
 * - A live estimate, not a constant: with the car's audio over the Android Auto link, MyPlay's own path
 *   to the car (its queue and the chunks the car hasn't taken yet, measured as it plays, plus the head
 *   unit's share), which grows after an underflow and shrinks when the link runs clean; over Bluetooth,
 *   a default for A2DP; on the phone, none.
 * - Smoothed: the median of the last [LatencyFilter.WINDOW_MS], moved only when it changes by more
 *   than [LatencyFilter.THRESHOLD_MS], and then glided over [LatencyFilter.GLIDE_MS], so lines never jump.
 * - A correction per route on top (the owner's nudge, later the calibration), kept and backed up: a
 *   correction, not an absolute value, so when the link gets better the lyrics follow it down by themselves.
 *
 * The lyrics use [offsetMs] (later by that much). Main thread for the state; [LatencyFilter] is pure.
 */
object LyricsSync {
    /** Where the music is heard now: "car" (the Android Auto link), "bt:<hash>" (a Bluetooth device), "phone". */
    var route by mutableStateOf(PHONE)
        private set

    /** The owner's corrections per route (ms, later when positive); loaded by [load]. */
    var corrections by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

    private var filter = LatencyFilter()
    /** Bumped on each sample, so the lyrics' derived state reads the filter again. */
    var version by mutableStateOf(0)
        private set

    const val PHONE = "phone"
    const val CAR = "car"
    /** A2DP's usual delay when nothing better is known. */
    const val BLUETOOTH_DEFAULT_MS = 200L
    /** The head unit's own share on the Android Auto link (its buffer, our capture), on top of what MyPlay measures. */
    const val CAR_FIXED_MS = 100L
    /** The owner's nudge: this much per knob detent, at most this far either way. */
    const val NUDGE_STEP_MS = 25L
    const val MAX_CORRECTION_MS = 2_000L

    /**
     * A Bluetooth route's key: a short hash of the device's name with this install's own salt ([load]), never the
     * name itself; the salt stays on the phone (not in the settings export), so the key can't be matched to a name.
     */
    fun bluetoothRoute(deviceName: String): String =
        "bt:" + MessageDigest.getInstance("SHA-256").digest((salt + "\u0000" + deviceName).toByteArray()).take(4).joinToString("") { "%02x".format(it) }
    private var salt = ""

    /** The music is heard somewhere else now: the estimate starts again there. */
    fun routeIs(key: String) {
        if (key == route) return
        route = key
        filter = LatencyFilter()
        if (key == PHONE) filter.add(0, 0)
        version++
    }

    /** A live measurement on the current route at [nowMs] (elapsedRealtime). */
    fun sample(estimateMs: Long, nowMs: Long) {
        filter.add(estimateMs, nowMs)
        version++
    }

    /** The stream (re)started, the song changed or resumed: measure afresh, keeping what is shown until then. */
    fun restart(nowMs: Long) { filter.restart(nowMs); version++ }

    /** How much later the lyrics go now: the glided live estimate (or the route's default) plus the route's correction. */
    fun offsetMs(nowMs: Long): Long {
        val live = filter.shown(nowMs) ?: default(route)
        return live + (corrections[route] ?: 0L)
    }

    fun default(route: String): Long = when {
        route.startsWith("bt:") -> BLUETOOTH_DEFAULT_MS
        route == CAR -> CAR_FIXED_MS
        else -> 0L
    }

    /** Where corrections are kept (the settings, once [load] has run); none in tests and previews. */
    private var store: ((Map<String, Long>) -> Unit)? = null

    /** The owner moves the lyrics [detents] × [NUDGE_STEP_MS] later on this route (the Sync mode); kept. Returns the new correction. */
    fun nudge(detents: Int): Long {
        val c = ((corrections[route] ?: 0L) + detents * NUDGE_STEP_MS).coerceIn(-MAX_CORRECTION_MS, MAX_CORRECTION_MS)
        corrections = corrections + (route to c)
        store?.invoke(corrections)
        return c
    }

    fun load(settings: Settings) {
        salt = settings.myplayLyricsSyncSalt
        corrections = settings.myplayLyricsSync
        store = { settings.myplayLyricsSync = it }
    }

    /**
     * LS-1 part 2: the mic heard the music [measuredMs] after the phone played it: this route's correction
     * becomes what the live estimate misses then (kept). Returns the new correction.
     */
    fun measured(measuredMs: Long, nowMs: Long): Long {
        val live = filter.shown(nowMs) ?: default(route)
        val c = (measuredMs - live).coerceIn(-MAX_CORRECTION_MS, MAX_CORRECTION_MS)
        corrections = corrections + (route to c)
        store?.invoke(corrections)
        version++
        return c
    }

    /** The current route's correction (ms, later when positive). */
    val correction: Long get() = corrections[route] ?: 0L

    /** For tests: no corrections, nothing stored. */
    internal fun resetForTest(salt: String = "") { corrections = emptyMap(); store = null; this.salt = salt; routeIs(PHONE) }

    /** "car=75;bt:1a2b3c4d=-50" (ms); anything unreadable skipped. */
    fun encode(m: Map<String, Long>): String = m.entries.sortedBy { it.key }.joinToString(";") { "${it.key}=${it.value}" }
    fun decode(s: String?): Map<String, Long> = s.orEmpty().split(';').mapNotNull { e ->
        val i = e.lastIndexOf('=')
        if (i <= 0) null else e.substring(i + 1).toLongOrNull()?.let { e.substring(0, i) to it.coerceIn(-MAX_CORRECTION_MS, MAX_CORRECTION_MS) }
    }.toMap()
}

/**
 * LS-1, pure: the live estimate's smoothing. Samples (ms) over [window]; their median is the target,
 * moved only when it differs by more than [threshold] from the one shown, then glided to over [glide].
 */
class LatencyFilter(
    private val window: Long = WINDOW_MS, private val threshold: Long = THRESHOLD_MS, private val glide: Long = GLIDE_MS,
) {
    private val samples = ArrayDeque<Pair<Long, Long>>()
    private var target: Long? = null
    private var from: Long = 0
    private var movedAt: Long = 0

    fun add(ms: Long, nowMs: Long) {
        samples.addLast(nowMs to ms)
        while (samples.isNotEmpty() && nowMs - samples.first().first > window) samples.removeFirst()
        val median = samples.map { it.second }.sorted().let { it[it.size / 2] }
        val t = target
        if (t == null) { target = median; from = median; movedAt = nowMs - glide; return }
        if (kotlin.math.abs(median - t) > threshold) {
            from = shown(nowMs) ?: t
            target = median
            movedAt = nowMs
        }
    }

    /** Measure afresh (a new stream, a new song): the old samples go; the value shown stays until new ones move it. */
    fun restart(nowMs: Long) { samples.clear() }

    /** What to use at [nowMs]: gliding from the old value to the target; null before any sample. */
    fun shown(nowMs: Long): Long? {
        val t = target ?: return null
        val f = ((nowMs - movedAt).toFloat() / glide).coerceIn(0f, 1f)
        return from + ((t - from) * f).toLong()
    }

    companion object {
        const val WINDOW_MS = 10_000L
        const val THRESHOLD_MS = 40L
        const val GLIDE_MS = 1_000L
    }
}

/** LS-1: the corrections per route (backed up: route keys are "car", "phone" or a hash, nothing personal). */
const val KEY_LYRICS_SYNC = "myplay_lyrics_sync"
/** LS-1 (the Reviewer): this install's salt for the Bluetooth keys; made once, never in a backup or export. */
const val KEY_LYRICS_SYNC_SALT = "myplay_lyrics_sync_salt"
val Settings.myplayLyricsSyncSalt: String
    get() = prefs.getString(KEY_LYRICS_SYNC_SALT, null) ?: java.util.UUID.randomUUID().toString().also { s ->
        prefs.edit { putString(KEY_LYRICS_SYNC_SALT, s) }
    }
var Settings.myplayLyricsSync: Map<String, Long>
    get() = LyricsSync.decode(prefs.getString(KEY_LYRICS_SYNC, null))
    set(v) = prefs.edit { if (v.isEmpty()) remove(KEY_LYRICS_SYNC) else putString(KEY_LYRICS_SYNC, LyricsSync.encode(v)) }

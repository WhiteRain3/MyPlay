package net.prototux.aare.lyrics

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.prototux.aare.BuildConfig
import net.prototux.aare.DiagLog
import net.prototux.aare.Settings
import net.prototux.aare.media.PlaybackInfo
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** LY-1: what the lyrics view shows. */
sealed interface LyricsState {
    /** The owner turned lyrics off. */
    data object Off : LyricsState
    /** Nothing playing. */
    data object Idle : LyricsState
    data object Looking : LyricsState
    data class Found(val lyrics: Lrc.Lyrics, val offsetMs: Long, val key: String, val source: String) : LyricsState
    data object NotFound : LyricsState
    data object Instrumental : LyricsState
    /** LRCLIB couldn't be reached. */
    data object Unreachable : LyricsState
}

/**
 * LY-1: lyrics for whatever plays, from any player: follows the media session the car shows,
 * looks each new song up once ([LyricsLookup]), and keeps the owner's sync nudge. The log says how
 * it went (found synced, plain, local; not found; how long), never which song.
 */
class LyricsEngine(
    context: Context,
    private val scope: CoroutineScope,
    playback: StateFlow<PlaybackInfo?>,
    private val settings: Settings,
    /** The internet request (tests pass their own). */
    http: (String) -> String? = ::get,
) {
    private val app = context.applicationContext
    private val cache = LyricsCache(File(app.filesDir, "lyrics"))
    private val lookup = LyricsLookup(cache, http, LocalLyrics(app)::find)
    private val _state = MutableStateFlow<LyricsState>(LyricsState.Idle)
    val state: StateFlow<LyricsState> = _state.asStateFlow()

    /** Whether the lyrics view is open on the car now: only then is LRCLIB asked (the dispatcher's privacy call). */
    private val viewing = MutableStateFlow(false)

    /** The car's lyrics view opened or closed. */
    fun viewing(open: Boolean) { viewing.value = open }

    init {
        scope.launch {
            // Each song is looked up on the phone (nothing leaves it) as it plays; on the internet
            // only while the lyrics are open, so songs nobody opens the lyrics for are never sent.
            var done: Pair<LyricsLookup.Song, Boolean>? = null
            kotlinx.coroutines.flow.combine(playback.map { it?.let(::songOf) }.distinctUntilChanged(), viewing) { song, open -> song to open }
                .distinctUntilChanged()
                .collectLatest { (song, open) ->
                    if (song == null) { _state.value = LyricsState.Idle; done = null; return@collectLatest }
                    if (!settings.myplayLyrics) { _state.value = LyricsState.Off; return@collectLatest }
                    val online = open && !settings.myplayLyricsLocalOnly
                    val last = done
                    // Already looked up for this song as far as allowed now: nothing to do.
                    if (last != null && last.first == song && (last.second || !online)) return@collectLatest
                    // A new song: the last one's lyrics go at once, open or not (the Reviewer: not a frame of them on opening).
                    if (open || last?.first != song) _state.value = LyricsState.Looking
                    delay(SETTLE_MS) // a skip through several songs looks up only the one that stays
                    val t0 = SystemClock.elapsedRealtime()
                    val r = withContext(Dispatchers.IO) {
                        runCatching { lookup.find(song, onlineAllowed = online) }.getOrDefault(LyricsLookup.Result.Unreachable)
                    }
                    val ms = SystemClock.elapsedRealtime() - t0
                    done = song to (online || r is LyricsLookup.Result.Found || r == LyricsLookup.Result.Instrumental)
                    _state.value = when (r) {
                        is LyricsLookup.Result.Found -> LyricsState.Found(r.lyrics, r.offsetMs, r.key, r.source)
                        LyricsLookup.Result.Instrumental -> LyricsState.Instrumental
                        LyricsLookup.Result.NotFound -> LyricsState.NotFound
                        LyricsLookup.Result.Unreachable -> LyricsState.Unreachable
                    }
                    if (online || r is LyricsLookup.Result.Found) DiagLog.add("lyrics: " + logLine(r, ms))
                }
        }
    }

    /** The owner moved the lines [deltaMs] later (negative: earlier) for this song; kept with it. */
    fun nudge(deltaMs: Long) {
        val f = _state.value as? LyricsState.Found ?: return
        val o = (f.offsetMs + deltaMs).coerceIn(-MAX_NUDGE_MS, MAX_NUDGE_MS)
        _state.value = f.copy(offsetMs = o)
        scope.launch(Dispatchers.IO) { runCatching { lookup.nudge(f.key, o) } }
    }

    /**
     * LS-1 part 2: measures the route's delay with the phone's mic ([SyncMeasure]) on a worker thread; [done]
     * on the main thread. Without the mic permission nothing is opened: [done] gets NoMic and the phone shows a
     * notification that leads to where it is allowed. Returns the cancel (safe from the main thread, any time).
     */
    fun measure(done: (SyncMeasure.Result) -> Unit): () -> Unit {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        if (app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            DiagLog.add("lyrics sync: measuring needs the microphone (not allowed)")
            runCatching { SyncMicNotice.show(app) }
            main.post { done(SyncMeasure.Result.NoMic) }
            return {}
        }
        val m = SyncMeasure(PhoneMic(), MusicPathSpeaker())
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            val r = m.run()
            DiagLog.add("lyrics sync: measuring ${SyncMicNotice.logWord(r)} on ${LyricsSync.route}")
            main.post { done(r) }
        }, "lyrics-sync-measure").start()
        return m::cancel
    }

    private fun songOf(p: PlaybackInfo): LyricsLookup.Song? =
        p.title.takeIf { it.isNotBlank() }?.let { LyricsLookup.Song(it, p.artist, p.album, p.durationMs, p.mediaId) }

    companion object {
        private const val SETTLE_MS = 600L
        const val MAX_NUDGE_MS = 10_000L
        const val NUDGE_STEP_MS = 250L
        private const val TIMEOUT_MS = 10_000
        private const val MAX_BYTES = 512L * 1024

        /** How the lookup went, for the log: no song names (the owner's rule). */
        fun logLine(r: LyricsLookup.Result, ms: Long): String = when (r) {
            is LyricsLookup.Result.Found -> "found ${if (r.lyrics.synced) "synced" else "plain"} (${r.source}, $ms ms)"
            LyricsLookup.Result.Instrumental -> "instrumental ($ms ms)"
            LyricsLookup.Result.NotFound -> "not found ($ms ms)"
            LyricsLookup.Result.Unreachable -> "couldn't reach LRCLIB ($ms ms)"
        }

        /**
         * An https GET naming MyPlay (LRCLIB asks clients to), with nothing about the phone: the
         * body, null for 404, an IOException otherwise; at most [MAX_BYTES].
         */
        internal fun get(url: String): String? {
            if (!url.startsWith("https://")) throw IOException("https only")
            val c = URL(url).openConnection() as HttpURLConnection
            return try {
                c.connectTimeout = TIMEOUT_MS
                c.readTimeout = TIMEOUT_MS
                c.setRequestProperty("User-Agent", "MyPlay/${BuildConfig.VERSION_NAME} (https://github.com/WhiteRain3/MyPlay)")
                when (val code = c.responseCode) {
                    404 -> null
                    in 200..299 -> {
                        if (c.contentLengthLong > MAX_BYTES) throw IOException("answer too large")
                        c.inputStream.use { net.prototux.aare.books.AudiobookService.readCapped(it, MAX_BYTES) }.toString(Charsets.UTF_8)
                    }
                    else -> throw IOException("HTTP $code")
                }
            } finally {
                c.disconnect()
            }
        }
    }
}

/** LY-1: lyrics on (default) or off. */
var Settings.myplayLyrics: Boolean
    get() = prefs.getBoolean("myplay_lyrics", true)
    set(v) = prefs.edit().putBoolean("myplay_lyrics", v).apply()

/** LY-2: the line sung and the next on the car's home, by the song, while parked. Off by default. */
const val KEY_LYRICS_HOME = "myplay_lyrics_home"
var Settings.myplayLyricsHome: Boolean
    get() = prefs.getBoolean(KEY_LYRICS_HOME, false)
    set(v) = prefs.edit().putBoolean(KEY_LYRICS_HOME, v).apply()

/** LY-1: only lyrics files on the phone, no lookups on the internet. */
var Settings.myplayLyricsLocalOnly: Boolean
    get() = prefs.getBoolean("myplay_lyrics_local_only", false)
    set(v) = prefs.edit().putBoolean("myplay_lyrics_local_only", v).apply()

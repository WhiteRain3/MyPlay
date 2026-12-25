package net.prototux.aare.dj

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.prototux.aare.DiagLog
import net.prototux.aare.Settings
import net.prototux.aare.books.AudiobookService

/**
 * The one DJ of the app. The media service it shares with the audiobooks keeps it alive while it
 * plays; screens read [state] and call the rest. Main thread.
 */
object Dj {
    private val _state = MutableStateFlow(DjState())
    val state: StateFlow<DjState> get() = _state
    internal var playback: DjPlayback? = null

    private fun rooms(context: Context) = File(context.cacheDir, "dj")
    fun store(context: Context) = AnalysisStore(File(context.noBackupFilesDir, "dj"))

    internal fun decoder(context: Context): DjDecoder = DjDecoder { song, started, cancelled ->
        when (val r = SongDecoder(context, rooms(context), DjPlayback.RATE).decode(song.uri, { started(it) }, cancelled)) {
            is SongDecoder.Result.Done -> Decoded(r.song, null)
            is SongDecoder.Result.Failed -> Decoded(null, r.why)
        }
    }

    internal fun listener(context: Context): DjListener = DjListener { song, cancelled -> SongDecoder(context, rooms(context), DjPlayback.RATE).listen(song.uri, cancelled) }

    /** Every song there is to play, from the phone's music and the picked folders. Reads the storage. */
    internal fun library(app: Context): List<DjSong> = PhoneSongs(app).let { p -> (if (p.allowed()) p.songs(DjSource.ALL) else emptyList()) + Settings(app).djFolders.flatMap { p.songs(DjSource.PICKED + it) } }

    /** Made by the service, once. */
    fun open(context: Context): DjPlayback = playback ?: run {
        val app = context.applicationContext
        val settings = Settings(app)
        DecodedSong.sweep(rooms(app))
        DjCheck.refresh(app)
        DjPlayback(PhoneSongs(app), store(app), decoder(app), PhoneOutput(), PhoneFocus(app), Handler(Looper.getMainLooper()), { settings.djOrder }, settings.djStyle, library = { library(app) })
            .also { p -> playback = p; p.changed += ::follow; p.desk.parked = { parked() }; followStyle(settings, p) }
    }

    private var unfollow: () -> Unit = {}

    /** The style set on the phone (or by a restored backup) counts from the next mix on, not from the next start. */
    internal fun followStyle(settings: Settings, p: DjPlayback) {
        unfollow()
        // Android keeps the listener weakly: [unfollow] holds it. A null key: everything was cleared.
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == null || key == KEY_DJ_STYLE) p.style(settings.djStyle) }
        settings.registerListener(l)
        unfollow = { settings.unregisterListener(l) }
    }

    private fun follow(s: DjState) {
        val was = _state.value
        _state.value = s
        // Counts and kinds only: never a title, a file or a folder.
        if (s.problem != null && s.problem != was.problem) DiagLog.add("dj: ${s.problem.name.lowercase()}")
        if (s.mixing != was.mixing) DiagLog.add(if (s.mixing) "dj: mix starts (${s.style.name.lowercase()})" else "dj: mix over")
        if (s.fellBack > was.fellBack) DiagLog.add("dj: fell back to the plain mix (${s.moveBeats} beats; ${s.fellBack} so far, ${s.tooLate} of them too late)")
        if ((s.decks == null) != (was.decks == null)) DiagLog.add(if (s.decks != null) "dj: two decks" else "dj: Auto DJ has the decks")
        if (s.thumbed != null && s.thumbed != was.thumbed) DiagLog.add("dj: thumb ${if (s.thumbed.up) "up" else "down"} for a ${if (s.thumbed.move != null) "mix" else "song"}${if (s.thumbed.undone) ", taken back" else if (s.thumbed.bad) ", badly made" else ""}")
        if (s.cantMix > was.cantMix) DiagLog.add("dj: ${s.cantMix} songs can't be mixed")
    }

    /** The car's own word that it stands, as for videos; passenger mode does not lift it, and unknown counts as moving. */
    internal var parked: () -> Boolean = { net.prototux.aare.host.CarRuntime.active?.ui?.videoParked == true }

    /** The two decks, or null when the DJ is not on. They refuse everything unless [parked]. */
    val desk: DjDesk? get() = playback?.desk

    /** The car's word may have changed (it moves, its session began or ended): not parked, Auto DJ has the decks back. */
    fun checkParked() { if (!parked()) desk?.close() }

    /** The service is going away. */
    fun close() { unfollow(); unfollow = {}; playback?.release(); playback = null; _state.value = DjState() }

    /** Starts Auto DJ through the service (so that it may play on by itself), from the set source unless [source] says. */
    fun start(context: Context, source: String? = null) {
        val app = context.applicationContext
        val f = MediaController.Builder(app, SessionToken(app, ComponentName(app, AudiobookService::class.java))).buildAsync()
        f.addListener({
            runCatching {
                val c = f.get()
                c.setMediaItem(MediaItem.Builder().setMediaId(if (source == null) DjPlayer.PLAY else "${DjPlayer.PLAY}:$source").build())
                c.prepare()
                c.play()
                // The service stays while it plays; this connection was only for starting it.
                Handler(Looper.getMainLooper()).postDelayed({ MediaController.releaseFuture(f) }, 15_000)
            }.onFailure { DiagLog.add("dj: could not start (${it.javaClass.simpleName})") }
        }, MoreExecutors.directExecutor())
    }

    fun playPause() { playback?.let { if (it.state.playing) it.pause() else it.resume() } }
    fun mixNow() { playback?.mixNow() }
    fun previous() { playback?.previous() }
    /** Thumb up or down: for the mix while one runs or has just been, else for the song. Within a few seconds: down twice, the mix was badly made; up after down or up, taken back. */
    fun thumb(up: Boolean) { playback?.thumb(up) }
    /** One of [DjState.upNext] comes next. */
    fun choose(id: String) { playback?.choose(id) }
    /** Not that one of [DjState.upNext] after this song. */
    fun notThis(id: String) { playback?.notThis(id) }
    /** Any song of the phone comes next; false when Auto DJ is not playing. */
    fun playNext(song: DjSong): Boolean = playback?.playNext(song) == true
    /** The songs to choose the next one from. */
    fun browse(query: String, found: (List<DjPick>) -> Unit) { playback?.browse(query, found) }

    /** The next longer ([step] 1) or shorter (-1) style; stops at the ends. Kept for next time. */
    fun turnStyle(context: Context, step: Int) {
        val at = playback?.state?.style ?: return
        val to = MixStyle.entries.getOrNull(at.ordinal + step) ?: return
        playback?.style(to)
        Settings(context.applicationContext).djStyle = to
    }
}

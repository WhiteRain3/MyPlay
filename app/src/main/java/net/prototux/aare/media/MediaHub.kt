package net.prototux.aare.media

import android.content.ComponentName
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow

/** A media app found on the phone (media3 MediaLibraryService or legacy MediaBrowserService). */
data class MediaApp(
    val packageName: String,
    val service: ComponentName,
    val label: String,
    val icon: Bitmap?,
)

/** MyPlay (N7): one song after the playing one, in the player's queue. */
data class UpNextItem(val queueId: Long, val title: String, val subtitle: String)

/** MyPlay (N7): what the playing source lets the car screen do, and what comes next. */
data class MediaTransport(
    val canSeek: Boolean = false,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
    val upNext: List<UpNextItem> = emptyList(),
) {
    companion object {
        /** At most this many songs after the playing one. */
        const val UP_NEXT = 3
        private val NONE = kotlinx.coroutines.flow.MutableStateFlow(MediaTransport())
        /** For hubs that know nothing of it. */
        val none: StateFlow<MediaTransport> get() = NONE
    }
}

/** What is playing, from whichever media app is active. */
data class PlaybackInfo(
    val packageName: String,
    val title: String,
    val artist: String,
    val album: String,
    val art: Bitmap?,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    /** SystemClock.elapsedRealtime() when positionMs was sampled, to extrapolate progress. */
    val sampledAtMs: Long,
    /** MyPlay (VA-6): the playing item's media id, when the app gives one (YouTube's is the video id). */
    val mediaId: String? = null,
)

/**
 * Media side of the car: discovery, one connection to the active media app, transport controls,
 * and the full-screen browse/now-playing UI.
 *
 * Implemented in this package. All methods are called on the main thread.
 */
interface MediaHub {
    /** Media apps installed on the phone; refreshed on package changes. */
    val apps: StateFlow<List<MediaApp>>

    /** The current playback, from the connected app or any active media session. */
    val playback: StateFlow<PlaybackInfo?>

    /** Connects to [app] (if not already) and makes it the active one. */
    fun select(app: MediaApp)

    /**
     * Waits until the connection to the selected app is ready, at most [timeoutMs]. Also true when the app is
     * connected but its library did not load in time; false if it couldn't connect, there is none, or it timed out.
     * The default, for hubs without a connection to wait for, is false.
     */
    suspend fun awaitConnection(timeoutMs: Long): Boolean = false

    fun playPause()
    fun next()
    fun previous()
    fun pause()

    /** Full-screen UI for an app: browse tree (list/grid per content style), search, now playing. */
    @Composable
    fun Screen(app: MediaApp, driving: Boolean, modifier: Modifier)

    /** MyPlay (N7): what the playing source allows, and its next songs. */
    val transport: StateFlow<MediaTransport> get() = MediaTransport.none

    /** MyPlay (N7): seek the playing source, when it allows it. */
    fun seekTo(positionMs: Long) = Unit

    /** MyPlay (N7): play a song of the queue ([UpNextItem.queueId]). */
    fun skipTo(queueId: Long) = Unit

    /** MyPlay (N7): the library of the media app [packageName], for MyPlay's own car screen; null when it has none. */
    fun library(packageName: String): MediaLibrary? = null

    /** KP-1: every media session's playback now (one per source), for a phone app on the car's own player. */
    val sessions: StateFlow<List<PlaybackInfo>> get() = noSessions

    /** KP-1: play or pause [packageName]'s own session (not whatever plays); false when it has none. */
    fun playPause(packageName: String): Boolean = false

    /** KP-1: seek [packageName]'s own session by [deltaMs] from where it is now; false when it can't seek. */
    fun seekBy(packageName: String, deltaMs: Long): Boolean = false

    /** Disconnects everything. */
    fun release()
}

private val noSessions: StateFlow<List<PlaybackInfo>> = kotlinx.coroutines.flow.MutableStateFlow(emptyList())

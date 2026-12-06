package net.prototux.aare.media

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Creates the media hub for a car session. Call on the main thread; [scope] bounds its lifetime
 * (cancelling it stops background work), but call [MediaHub.release] to disconnect cleanly.
 */
fun MediaHub(context: Context, scope: CoroutineScope): MediaHub = DefaultMediaHub(context, scope)

/**
 * The [MediaHub]: [MediaDiscovery] for the app list, one [MediaConnection] to the selected app,
 * a [SessionTracker] for every other session, and [pickSource] to decide what "now playing" and
 * the transport buttons follow.
 */
class DefaultMediaHub(context: Context, scope: CoroutineScope) : MediaHub {
    private val context = context.applicationContext
    private val scope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]) + Dispatchers.Main.immediate)

    internal val art = ArtLoader(this.context)
    private val discovery = MediaDiscovery(this.context, this.scope)
    private val tracker = SessionTracker(this.context, this.scope, art)

    private val _connection = MutableStateFlow<MediaConnection?>(null)
    internal val connection: StateFlow<MediaConnection?> = _connection.asStateFlow()

    /** Browse/now-playing UI state of the current connection, kept while the screen is away. */
    private var ui: MediaUi? = null

    private val _current = MutableStateFlow<PlaybackSource?>(null)
    private val _playback = MutableStateFlow<PlaybackInfo?>(null)

    override val apps: StateFlow<List<MediaApp>> = discovery.apps

    /** Apps declaring `<uses name="media"/>` for Android Auto; [apps] also has the others. */
    val carMediaApps: StateFlow<List<MediaApp>> = discovery.carMediaApps

    /** False while we lack notification access, i.e. only our own connection is tracked. */
    val sessionAccess: StateFlow<Boolean> = tracker.available

    override val playback: StateFlow<PlaybackInfo?> = _playback.asStateFlow()

    private val _transport = MutableStateFlow(MediaTransport())
    override val transport: StateFlow<MediaTransport> = _transport.asStateFlow()

    /** KP-1: every source and its state, as last seen (declared before init, which starts following them). */
    private var allSources: List<Pair<PlaybackSource, SourceState>> = emptyList()
    private val _sessions = MutableStateFlow<List<PlaybackInfo>>(emptyList())
    override val sessions: StateFlow<List<PlaybackInfo>> = _sessions.asStateFlow()

    /** The playing source's state, for its queue (skipTo needs the entry). */
    private var currentState: SourceState? = null

    init {
        discovery.start()
        tracker.start()
        scope.launch { followSources() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun followSources() {
        val ours = _connection.flatMapLatest { c -> c?.state?.map { listOf<Pair<PlaybackSource, SourceState>>(c to it) } ?: flowOf(emptyList()) }
        val others = tracker.sources.flatMapLatest { list ->
            if (list.isEmpty()) flowOf(emptyList())
            else combine(list.map { s -> s.state.map { s as PlaybackSource to it } }) { it.toList() }
        }
        combine(ours, others) { a, b -> a + b }.collect { all ->
            allSources = all
            _sessions.value = all.mapNotNull { it.second.info }
            val key = pickSource(all.map { (s, st) -> st.candidate(s) }, _current.value?.key)
            val pick = all.firstOrNull { it.first.key == key }
            _current.value = pick?.first
            _playback.value = pick?.second?.info
            currentState = pick?.second
            _transport.value = pick?.second?.let(::transportOf) ?: MediaTransport()
        }
    }

    override fun select(app: MediaApp) {
        val c = _connection.value
        if (c != null && c.app.service == app.service) {
            c.connect()
            return
        }
        // one connection at a time; the old app keeps playing and shows up through the tracker
        c?.release()
        ui = null
        _connection.value = MediaConnection(context, scope, app, art).also { it.connect() }
    }

    override suspend fun awaitConnection(timeoutMs: Long): Boolean {
        val c = _connection.value ?: return false
        return awaitSettled(c.status, timeoutMs) || c.connected
    }

    internal fun uiFor(c: MediaConnection): MediaUi = ui?.takeIf { it.connection === c } ?: MediaUi(c, scope).also { ui = it }

    /** Transport goes to what is shown as playing, else to our connection. */
    private fun target(): PlaybackSource? = _current.value ?: _connection.value

    override fun playPause() {
        target()?.playPause()
    }

    override fun next() {
        target()?.next()
    }

    override fun previous() {
        target()?.previous()
    }

    override fun pause() {
        target()?.pause()
    }

    private fun sourceOf(packageName: String) = allSources.firstOrNull { it.first.packageName == packageName && it.second.info != null }

    override fun playPause(packageName: String): Boolean {
        val (source, _) = sourceOf(packageName) ?: return false
        source.playPause()
        return true
    }

    override fun seekBy(packageName: String, deltaMs: Long): Boolean {
        val (source, state) = sourceOf(packageName) ?: return false
        val info = state.info ?: return false
        if (!state.canSeek) return false
        source.seekTo(net.prototux.aare.car.PlayerKnob.seekTarget(info.positionMs, info.sampledAtMs, info.playing,
            info.durationMs, deltaMs, android.os.SystemClock.elapsedRealtime()))
        return true
    }

    override fun seekTo(positionMs: Long) {
        if (currentState?.canSeek == true) target()?.seekTo(positionMs.coerceAtLeast(0))
    }

    private val libraries = HashMap<String, MediaUiLibrary>()

    override fun library(packageName: String): MediaLibrary? {
        val app = apps.value.firstOrNull { it.packageName == packageName } ?: return null
        return libraries.getOrPut(app.service.flattenToString()) { MediaUiLibrary(this, app, scope) }
    }

    override fun skipTo(queueId: Long) {
        val entry = currentState?.queue?.firstOrNull { it.id == queueId } ?: return
        target()?.skipTo(entry)
    }

    @Composable
    override fun Screen(app: MediaApp, driving: Boolean, modifier: Modifier) = MediaAppScreen(this, app, driving, modifier)

    override fun release() {
        discovery.release()
        tracker.release()
        _connection.value?.release()
        _connection.value = null
        ui = null
        _current.value = null
        _playback.value = null
        scope.cancel()
    }
}

/** True once [status] is [MediaConnection.Status.Ready]; false if it fails first or stays connecting for [timeoutMs]. */
internal suspend fun awaitSettled(status: Flow<MediaConnection.Status>, timeoutMs: Long): Boolean =
    withTimeoutOrNull(timeoutMs) { status.firstOrNull { it !is MediaConnection.Status.Connecting } } is MediaConnection.Status.Ready

/** MyPlay (N7): the car screen's view of a source: what it allows, and the songs after the playing one. */
internal fun transportOf(s: SourceState): MediaTransport {
    val current = s.queue.indexOfFirst { it.current }
    val after = if (current >= 0) s.queue.drop(current + 1) else emptyList()
    return MediaTransport(
        canSeek = s.canSeek, canPrevious = s.canPrevious, canNext = s.canNext,
        upNext = after.take(MediaTransport.UP_NEXT).map { UpNextItem(it.id, it.title, it.subtitle) },
    )
}

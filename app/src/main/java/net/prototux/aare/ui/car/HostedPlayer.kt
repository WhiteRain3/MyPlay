package net.prototux.aare.ui.car

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.prototux.aare.R
import net.prototux.aare.car.PlayerKnob
import net.prototux.aare.media.PlaybackInfo

/**
 * KP-1: the knob as a phone app's video player on the car ([PlayerKnob]), in front of the focus
 * walker ([HostedKnob]). Plays, pauses and seeks through the app's media session; hands the knob to
 * the walker with the app's controls kept up; and, for a video app with no session, keeps its
 * controls up while the knob is used. Main thread.
 */
internal class HostedPlayer(
    private val packageName: String,
    private val knob: HostedKnob,
    private val playPause: () -> Boolean,
    private val seekBy: (Long) -> Boolean,
    private val seekStepMs: () -> Long,
    /** A tap on the video, clear of its central buttons ([PlayerKnob.wakePoint]), which shows the app's controls. */
    private val wakeTap: () -> Unit,
    /** The app says it is a video app (its category): keep its controls up even with no session. */
    private val videoApp: Boolean,
) {
    private val machine = PlayerKnob()
    /** The app's own session now (from the media hub); null: none. */
    var session by mutableStateOf<PlaybackInfo?>(null)
    /** When the session was last seen playing (uptime), for a paused video still counting. */
    private var lastPlayingAt = -1L
    /** When the overlay was last asked for (uptime); 0: never. */
    var shownAt by mutableLongStateOf(0L)
        private set
    private var lastWakeAt = -1L
    private var pending: Job? = null

    val mode: PlayerKnob.Mode get() = machine.mode

    fun sessionChanged(info: PlaybackInfo?) {
        val now = SystemClock.uptimeMillis()
        if (session?.playing == true || info?.playing == true) lastPlayingAt = now
        session = info?.takeIf { it.packageName == packageName }
    }

    /** The knob is the player now (the app has a session playing or just paused, the ring isn't open). */
    fun isPlayer(now: Long = SystemClock.uptimeMillis()): Boolean {
        val s = session ?: return false
        return knob.writer == null && PlayerKnob.isPlayer(s.playing, lastPlayingAt, now)
    }

    /** A key over the app: true when taken; false lets [HostedKnob] and the app have it as before. */
    fun intercept(scope: CoroutineScope, keyCode: Int, shift: Boolean, down: Boolean, t: Long, walker: () -> Boolean): Boolean {
        val player = isPlayer(t)
        return when (val a = machine.key(keyCode, shift, down, t, player, seekStepMs())) {
            is PlayerKnob.Action.Seek -> { seekBy(a.deltaMs); show(); true }
            PlayerKnob.Action.ToFocus -> { wake(force = true); knob.refresh(); true }
            PlayerKnob.Action.None -> { schedule(scope); true }
            PlayerKnob.Action.PlayPause -> { playPause(); show(); true }
            PlayerKnob.Action.Pass -> {
                // Focus mode over a playing video, or a video app with no session: keep its controls up.
                if (down && (player || session == null)) wake(force = false)
                walker()
            }
        }
    }

    /** A single push waits [PlayerKnob.DOUBLE_MS] for a second one before it plays or pauses. */
    private fun schedule(scope: CoroutineScope) {
        val until = machine.pendingUntil
        if (until < 0) return
        pending?.cancel()
        pending = scope.launch {
            delay((until - SystemClock.uptimeMillis()).coerceAtLeast(0) + 1)
            if (machine.due(SystemClock.uptimeMillis()) == PlayerKnob.Action.PlayPause) { playPause(); show() }
        }
    }

    /** Runs while the app shows: focus mode goes back to the player after [PlayerKnob.IDLE_BACK_MS] idle. */
    suspend fun run() {
        while (true) {
            delay(500)
            if (machine.idle(SystemClock.uptimeMillis(), isPlayer())) show()
        }
    }

    private fun wake(force: Boolean) {
        // Never while the video is paused (its controls stay up, and a tap could play it again).
        if (!PlayerKnob.mayWake(session != null, session?.playing == true, videoApp)) return
        val now = SystemClock.uptimeMillis()
        val reads = knob.on
        if (!force && !PlayerKnob.shouldWake(reads, knob.controlsShown, lastWakeAt, now)) return
        if (force && reads && knob.controlsShown) return
        lastWakeAt = now
        wakeTap()
        knob.refresh()
    }

    private fun show() { shownAt = SystemClock.uptimeMillis() }
}

/**
 * KP-1: our small player line over the app while the knob plays it: the position, play or pause,
 * and what a turn does. Stays while the knob is used, fades [PlayerKnob.OVERLAY_MS] after.
 */
@Composable
internal fun HostedPlayerOverlay(player: HostedPlayer, seekSeconds: Int, modifier: Modifier = Modifier) {
    var visible by androidx.compose.runtime.remember { mutableStateOf(false) }
    LaunchedEffect(player.shownAt) {
        if (player.shownAt == 0L) return@LaunchedEffect
        visible = true
        delay(PlayerKnob.OVERLAY_MS)
        visible = false
    }
    val s = player.session
    if (!visible || s == null || player.mode != PlayerKnob.Mode.PLAYER) return
    // Where it is now, carried on from the session's last sample while it plays.
    var now by androidx.compose.runtime.remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(s.playing) { while (s.playing) { now = SystemClock.elapsedRealtime(); delay(250) } }
    val pos = if (s.playing && s.sampledAtMs > 0) s.positionMs + (now - s.sampledAtMs).coerceAtLeast(0) else s.positionMs
    Row(
        modifier.padding(16.dp).clip(MaterialTheme.shapes.medium)
            .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag(HOSTED_PLAYER_TAG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.myplay_player_back, seekSeconds), color = Color.White, style = MaterialTheme.typography.labelLarge)
        Icon(if (s.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        Text(
            PlayerKnob.clock(pos) + if (s.durationMs > 0) " / " + PlayerKnob.clock(s.durationMs) else "",
            color = Color.White, style = MaterialTheme.typography.titleSmall,
        )
        Text(stringResource(R.string.myplay_player_on, seekSeconds), color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

internal const val HOSTED_PLAYER_TAG = "hosted_player"

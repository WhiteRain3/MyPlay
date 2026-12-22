package net.prototux.aare.ui.car

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.prototux.aare.R
import net.prototux.aare.car.MirroredKeys

/**
 * MyPlay (plan G1): over a mirrored phone app, the knob's stop that hands the knob and the pad to
 * the app ([MirroredKeys.forward]): every key down it maps goes to [send] as
 * (KeyEvent.ACTION_DOWN, key code), and its up as ACTION_UP, only for a key whose down it sent
 * (G1-2: not the up of the turn that brought the ring here). It takes no touches.
 *
 * G1-1: while it holds the ring it shows a thin ring round the app, and the first time a line
 * saying the knob now works the app and how to leave (holding Back, or Back three times quickly).
 */
@Composable
internal fun MirroredKeyStop(
    turn: MirroredKeys.TurnMode, send: (action: Int, keyCode: Int) -> Unit, modifier: Modifier = Modifier, takeRing: Boolean = false,
    /** HA-1: true when the hint may show now (and marks it shown); the caller keeps it to once a session. */
    hintOnce: () -> Boolean = { true },
    /**
     * KF-1: sees each key first (code, shift, down, uptime ms); true when it took it (our own
     * focus in the app). Null, or false for a key: forwarded as before.
     */
    intercept: ((keyCode: Int, shift: Boolean, down: Boolean, timeMs: Long) -> Boolean)? = null,
) {
    // VA-3: an app that runs on the car screen gets the knob and the pad from the start, not after a first turn onto it.
    val ring = remember { androidx.compose.ui.focus.FocusRequester() }
    // LR-1: taken again when it comes back true (the letter ring over the app closed).
    LaunchedEffect(takeRing) { if (takeRing) runCatching { ring.requestFocus() } }
    val down = remember { HashSet<Int>() }
    var focused by remember { mutableStateOf(false) }
    var hintShown by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        if (focused && !hintShown) {
            hintShown = true
            if (!hintOnce()) return@LaunchedEffect
            hint = true
            delay(HINT_MS)
            hint = false
        }
    }
    Box(
        modifier.fillMaxSize()
            .onFocusChanged { focused = it.isFocused; if (!it.isFocused) down.clear() }
            .onPreviewKeyEvent { e ->
                if (intercept != null && (e.type == KeyEventType.KeyDown || e.type == KeyEventType.KeyUp) &&
                    intercept(e.key.nativeKeyCode, e.isShiftPressed, e.type == KeyEventType.KeyDown, e.nativeKeyEvent.eventTime)) return@onPreviewKeyEvent true
                val code = MirroredKeys.forward(e.key.nativeKeyCode, e.isShiftPressed, turn) ?: return@onPreviewKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> { down += code; send(android.view.KeyEvent.ACTION_DOWN, code) }
                    KeyEventType.KeyUp -> if (down.remove(code)) send(android.view.KeyEvent.ACTION_UP, code)
                    else -> return@onPreviewKeyEvent false
                }
                true
            }
            // YT-1: rings only, no veil: this stop lies over the whole app, and a veil tinted its picture.
            .carFocusHighlight(MaterialTheme.shapes.small, veil = false)
            .focusRequester(ring)
            .focusable(),
    ) {
        // HA-1: it covers the video, so it fades out after a moment.
        androidx.compose.animation.AnimatedVisibility(
            hint, modifier = Modifier.align(Alignment.BottomCenter),
            enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(HINT_FADE_MS)),
        ) {
            Text(
                stringResource(R.string.myplay_mirror_knob_hint), style = MaterialTheme.typography.titleSmall,
                // VA-21: its own colour for its own background, never the surrounding content colour
                // (onBackground: light at night, which was white on the pale pill).
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(16.dp).clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag(MIRROR_HINT_TAG),
            )
        }
    }
}

internal const val MIRROR_HINT_TAG = "mirror_knob_hint"
/** HA-1 (the owner: it covered the video): shown for this long, then [HINT_FADE_MS] fading out. */
internal const val HINT_MS = 1_500L
internal const val HINT_FADE_MS = 400

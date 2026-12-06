package net.prototux.aare.ui.car

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.prototux.aare.R
import net.prototux.aare.car.HostedFocusWalker
import net.prototux.aare.car.HostedFocusWalker.Outcome
import net.prototux.aare.car.HostedNode
import net.prototux.aare.car.HostedTextWriter
import net.prototux.aare.car.KnobRoute
import net.prototux.aare.car.MirroredKeys
import net.prototux.aare.car.NodeBox

/**
 * KF-1, LR-1: the knob in a phone app on the car screen, when MyPlay's accessibility service can
 * read the app ([KnobRoute]): our own focus ([HostedFocusWalker]) moved by the knob and the pad,
 * drawn as a clear ring; a push clicks, or on a text field opens the letter ring. Without the
 * service, [intercept] lets every key go into the app as before. Main thread; the reading and the
 * clicks run off it.
 */
internal class HostedKnob(
    /** The places on the hosted display now (display w, h); off the main thread. */
    private val read: (w: Int, h: Int) -> List<HostedNode>,
    /** LR-1: the app's input-focused text field now; off the main thread. */
    private val inputFocus: () -> HostedNode?,
    /** Whether MyPlay's accessibility service is on now. */
    private val serviceOn: () -> Boolean,
    private val displayId: () -> Int,
    /** A key into the app (down and up), as before KF-1. */
    private val sendKey: (keyCode: Int) -> Unit,
    /** A tap at (x, y), display pixels: when a click is refused. */
    private val tap: (x: Float, y: Float) -> Unit,
) {
    private val walker = HostedFocusWalker()
    private val ours = HashSet<Int>()

    /** The display's size in pixels (the TextureView's, which it was created at). */
    var displayW by mutableIntStateOf(0)
    var displayH by mutableIntStateOf(0)
    /** The walker has the knob (service on, places read). */
    var on by mutableStateOf(false)
        private set
    /** Where the car focus is, display pixels; null: none yet. */
    var focus by mutableStateOf<NodeBox?>(null)
        private set
    /** When the knob last moved our focus (uptime ms): the ring shows a while after. */
    var movedAt by mutableLongStateOf(0L)
        private set
    /** LR-1: the field the letter ring writes into; null: closed. */
    var writer by mutableStateOf<HostedTextWriter?>(null)
        private set
    /** LR-1: what the ring shows as typed (the writer's text, as state). */
    var typed by mutableStateOf("")
        private set
    private var refreshAsked by mutableIntStateOf(0)

    /** KF-1 (the Reviewer's low 3): parked now; a ring a click asked for opens only while this holds. */
    @Volatile var parked = true

    /** KP-1: the app's own play or pause control shows (read by the service); false when unknown. */
    @Volatile var controlsShown = false
        private set

    /** KP-1: read the app again soon (after a wake tap). */
    fun refresh() { refreshAsked++ }

    /** KF-2: the one log line of what accessibility sees of this app is written (once per app). */
    var censusLogged = false

    /** Reads the app's places every [REFRESH_MS], sooner after a click or scroll, while [started]. */
    suspend fun run() {
        while (true) {
            val w = displayW
            val h = displayH
            val places = withContext(Dispatchers.Default) { if (serviceOn()) runCatching { read(w, h) }.getOrDefault(emptyList()) else emptyList() }
            walker.update(places)
            on = KnobRoute.of(serviceOn(), android.os.Build.VERSION.SDK_INT, displayId(), places.size) == KnobRoute.Route.WALKER
            focus = walker.focus?.bounds
            // KP-1: whether the app's own player controls show now (so a wake tap wouldn't hide them).
            controlsShown = places.any { net.prototux.aare.car.PlayerKnob.isPlayerControl(it.description, it.viewId) }
            val asked = refreshAsked
            withTimeoutOrNull(REFRESH_MS) { snapshotFlow { refreshAsked }.first { it != asked } }
        }
    }

    /**
     * A key over the app: true when the walker took it (and, for a down, its up later). A down
     * goes to the walker only while it is [on]; anything it does not know (Back) is never its.
     */
    fun intercept(scope: CoroutineScope, keyCode: Int, shift: Boolean, down: Boolean, timeMs: Long, turn: MirroredKeys.TurnMode): Boolean {
        if (down && !on && keyCode !in ours) return false
        if (!down && keyCode !in ours) return false
        val out = walker.key(keyCode, shift, down, timeMs, turn)
        if (out == null) { ours -= keyCode; return false }
        if (down) ours += keyCode else ours -= keyCode
        handle(scope, out)
        return true
    }

    private fun handle(scope: CoroutineScope, out: Outcome) {
        when (out) {
            Outcome.Moved -> moved()
            is Outcome.Click -> scope.launch {
                val node = out.node
                val before = withContext(Dispatchers.Default) { runCatching { inputFocus() }.getOrNull() }
                val clicked = withContext(Dispatchers.Default) { runCatching { node.click() }.getOrDefault(false) }
                if (!clicked) tap(node.bounds.centerX, node.bounds.centerY)
                delay(AFTER_CLICK_MS)
                // LR-1: the click opened a text field (YouTube's search icon): the ring opens on it, as the phone's keyboard would.
                val after = withContext(Dispatchers.Default) { runCatching { inputFocus() }.getOrNull() }
                if (parked && after != null && after.bounds != before?.bounds) {
                    val o = walker.afterClick(after)
                    if (o is Outcome.Text) open(o.node)
                }
                refreshAsked++
            }
            is Outcome.Text -> open(out.node)
            is Outcome.Scroll -> scope.launch {
                val scrolled = withContext(Dispatchers.Default) { runCatching { out.node?.scroll(out.dir) == true }.getOrDefault(false) }
                if (!scrolled) sendKey(out.keyCode)
                delay(AFTER_SCROLL_MS)
                refreshAsked++
            }
            is Outcome.Forward -> sendKey(out.keyCode)
            Outcome.None -> Unit
        }
    }

    /** KF-1: the button given "Search in the app": our focus to its search; false when the walker is off or none shows. */
    fun searchJump(): Boolean {
        if (!on || !walker.jumpToSearch()) return false
        moved()
        return true
    }

    private fun moved() {
        focus = walker.focus?.bounds
        movedAt = android.os.SystemClock.uptimeMillis()
    }

    /** LR-1: the letter ring opens on [node]; only ever called with the app's picture shown (parked). */
    private fun open(node: HostedNode) {
        walker.focusOn(node)
        moved()
        val w = HostedTextWriter(node) { sendKey(KeyEvent.KEYCODE_ENTER) }
        typed = w.text
        writer = w
    }

    fun type(s: String) { writer?.let { it.type(s); typed = it.text } }
    fun backspace() { writer?.let { it.backspace(); typed = it.text } }
    fun submit() { writer?.submit(); close() }

    /** LR-1: the ring closes (Back, Search, or driving off); the text stays in the app. */
    fun close() { writer = null; refreshAsked++ }

    companion object {
        const val REFRESH_MS = 500L
        const val AFTER_CLICK_MS = 600L
        const val AFTER_SCROLL_MS = 250L
        /** KF-1: the ring fades this long after the knob last moved it, so it doesn't sit over a video. */
        const val RING_SHOWN_MS = 8_000L
    }
}

/**
 * KF-1: our clear ring round the car focus, over the app (display pixels mapped onto this box,
 * which shows the display scaled to fit; 1:1 as the display is made at the box's size). Takes no
 * touches and no focus.
 */
@Composable
internal fun HostedFocusRing(knob: HostedKnob, modifier: Modifier = Modifier) {
    var shown by androidx.compose.runtime.remember { mutableStateOf(false) }
    LaunchedEffect(knob.movedAt) {
        if (knob.movedAt == 0L) return@LaunchedEffect
        shown = true
        delay(HostedKnob.RING_SHOWN_MS)
        shown = false
    }
    val f = knob.focus
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (!knob.on || !shown || f == null) return@BoxWithConstraints
        val density = LocalDensity.current
        val vw = constraints.maxWidth
        val vh = constraints.maxHeight
        val v = net.prototux.aare.car.FocusPicker.toView(f, knob.displayW.takeIf { it > 0 } ?: vw, knob.displayH.takeIf { it > 0 } ?: vh, vw, vh)
        val pad = with(density) { RING_OUTSET.roundToPx() }
        val shape = RoundedCornerShape(10.dp)
        Box(
            Modifier.offset { IntOffset(v.left - pad, v.top - pad) }
                .size(with(density) { (v.width + 2 * pad).toDp() }, with(density) { (v.height + 2 * pad).toDp() })
                .testTag(HOSTED_FOCUS_RING_TAG)
                // A dark edge under the accent, so the ring reads on light pages and on video alike.
                .border(RING_WIDTH + 2.dp, Color.Black.copy(alpha = 0.45f), shape)
                .padding(1.dp)
                .border(RING_WIDTH, MaterialTheme.colorScheme.primary, shape),
        )
    }
}

/**
 * LR-1: the letter ring (the skin's, when it has one) writing into the hosted app's text field;
 * with no ring in this skin, the car keyboard at the bottom with the app's field in view above.
 * Shown only inside the app's parked picture.
 */
@Composable
internal fun HostedTextInput(knob: HostedKnob, modifier: Modifier = Modifier) {
    val writer = knob.writer ?: return
    val hint = writer.hint ?: stringResource(R.string.media_action_search)
    val ring = net.prototux.aare.ui.car.myplay.LocalLetterRing.current
    if (ring != null) {
        ring(
            net.prototux.aare.ui.car.myplay.LetterRingInput(knob.typed, hint, null, knob::type, knob::backspace, knob::submit, knob::close),
            modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag(HOSTED_TEXT_TAG),
        )
        return
    }
    androidx.activity.compose.BackHandler { knob.close() }
    // The knob goes to the keys (not left on the app's stop under it, which would send them into the app).
    val keys = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { keys.requestFocus() } }
    Box(modifier.fillMaxSize().testTag(HOSTED_TEXT_TAG).focusRequester(keys).focusGroup(), contentAlignment = Alignment.BottomCenter) {
        net.prototux.aare.host.templates.CarKeyboard(
            net.prototux.aare.host.templates.KeyboardMode.Text,
            object : net.prototux.aare.host.templates.KeyboardSink {
                override fun type(text: String) = knob.type(text)
                override fun backspace() = knob.backspace()
                override fun submit() = knob.submit()
                override fun hide() = knob.close()
            },
            Icons.Rounded.Search,
            Modifier.background(MaterialTheme.colorScheme.background),
        )
    }
}

/** KF-1: the line saying MyPlay's accessibility gives a better knob in phone apps (once a session, the service off). */
@Composable
internal fun HostedA11yHint(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.myplay_hosted_a11y_hint), style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.padding(16.dp).clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag(HOSTED_A11Y_HINT_TAG),
    )
}

private val RING_WIDTH = 3.dp
private val RING_OUTSET = 3.dp
internal const val HOSTED_FOCUS_RING_TAG = "hosted_focus_ring"
internal const val HOSTED_TEXT_TAG = "hosted_text_input"
internal const val HOSTED_A11Y_HINT_TAG = "hosted_a11y_hint"

package net.prototux.aare.ui.car.myplay

import android.os.SystemClock
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay
import net.prototux.aare.R
import net.prototux.aare.car.ButtonAction
import net.prototux.aare.dj.Band
import net.prototux.aare.dj.DeckState
import net.prototux.aare.dj.DecksState
import net.prototux.aare.dj.Dj
import net.prototux.aare.dj.DjPick
import net.prototux.aare.dj.DjProblem
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.Keys
import net.prototux.aare.dj.Side
import net.prototux.aare.dj.SongAnalysis
import net.prototux.aare.dj.TwoDecks
import net.prototux.aare.ui.car.ScreenKeyHandler
import net.prototux.aare.ui.car.carFocusHighlight

/** What the two-deck screen asks of the DJ; the real one is [Dj.desk], which refuses everything unless the car is parked. */
interface DeckControls {
    fun open()
    fun close()
    fun pick(side: Side)
    fun playPause(side: Side)
    fun cueBy(side: Side, step: Int)
    fun cue(side: Side, index: Int)
    fun loop(side: Side, beats: Int)
    fun sync(side: Side)
    fun fade(steps: Int)
    fun tempo(side: Side, steps: Int)
    fun filter(side: Side, steps: Int)
    /** [steps] 0: back to normal. */
    fun eq(side: Side, band: Band, steps: Int)
    fun load(side: Side, song: DjSong)
    fun browse(side: Side, query: String, got: (List<DjPick>) -> Unit)

    object Real : DeckControls {
        private val desk get() = Dj.desk
        override fun open() { desk?.open() }
        override fun close() { desk?.close() }
        override fun pick(side: Side) { desk?.pick(side) }
        override fun playPause(side: Side) { desk?.playPause(side) }
        override fun cueBy(side: Side, step: Int) { desk?.cueBy(side, step) }
        override fun cue(side: Side, index: Int) { desk?.cue(side, index) }
        override fun loop(side: Side, beats: Int) { desk?.loop(side, beats) }
        override fun sync(side: Side) { desk?.sync(side) }
        override fun fade(steps: Int) { desk?.fade(steps) }
        override fun tempo(side: Side, steps: Int) { desk?.tempo(side, steps) }
        override fun filter(side: Side, steps: Int) { desk?.filter(side, steps) }
        override fun eq(side: Side, band: Band, steps: Int) { desk?.eq(side, band, steps) }
        override fun load(side: Side, song: DjSong) { desk?.load(side, song) }
        override fun browse(side: Side, query: String, got: (List<DjPick>) -> Unit) { desk?.browse(side, query, got) }
    }
}

/** What a turn does. */
enum class DeckMode(val label: Int) {
    FADE(R.string.myplay_decks_fade), TEMPO_A(R.string.myplay_decks_tempo_a), TEMPO_B(R.string.myplay_decks_tempo_b), FILTER(R.string.myplay_decks_filter), EQ(R.string.myplay_decks_eq)
}

/** What a push does, along the deck from top to bottom. */
enum class DeckStop(val cue: Int = 0, val loop: Int = 0) {
    LOAD, SYNC, CUE4(cue = 4), CUE3(cue = 3), CUE2(cue = 2), CUE1(cue = 1), PLAY, LOOP1(loop = 1), LOOP2(loop = 2), LOOP4(loop = 4), LOOP8(loop = 8)
}

/** The controls' own state: the knob's job, and the ring on the picked deck. Main thread. */
class DeckKnob(private val controls: DeckControls, private val decks: () -> DecksState, private val onLoad: (Side) -> Unit) {
    var mode by mutableStateOf(DeckMode.FADE)
        private set
    /** Where the ring was moved to; null: where it rests. */
    private var moved by mutableStateOf<DeckStop?>(null)
    var band by mutableStateOf(Band.LOW)
        private set
    /** Goes up with every key, so that the ring goes back after a while without one. */
    var keys by mutableIntStateOf(0)
        private set

    private val side get() = decks().picked
    private val tempo get() = mode == DeckMode.TEMPO_A || mode == DeckMode.TEMPO_B

    /** Where the ring rests: play and pause; or Sync, right after a turn of the tempo let go of it. */
    private fun rest(d: DecksState, s: Side): DeckStop = when {
        d.of(s).song == null -> DeckStop.LOAD
        tempo && s == d.picked && !d.sync && DeckStop.SYNC in stops(d, s) -> DeckStop.SYNC
        else -> DeckStop.PLAY
    }

    fun ringed(d: DecksState = decks(), s: Side = d.picked): DeckStop = moved?.takeIf { s == d.picked && it in stops(d, s) } ?: rest(d, s)

    /** Back to where it rests. */
    fun restNow() { moved = null }

    fun nextMode() { keys++; to(DeckMode.entries[(mode.ordinal + 1) % DeckMode.entries.size]) }

    fun to(m: DeckMode) {
        mode = m
        moved = null
        if (m == DeckMode.TEMPO_A) controls.pick(Side.A)
        if (m == DeckMode.TEMPO_B) controls.pick(Side.B)
    }

    fun pick(s: Side) {
        moved = null
        if (tempo) to(if (s == Side.A) DeckMode.TEMPO_A else DeckMode.TEMPO_B) else controls.pick(s)
    }

    fun turn(steps: Int) {
        keys++
        when (mode) {
            DeckMode.FADE -> controls.fade(steps)
            DeckMode.TEMPO_A -> controls.tempo(Side.A, steps)
            DeckMode.TEMPO_B -> controls.tempo(Side.B, steps)
            DeckMode.FILTER -> controls.filter(side, steps)
            DeckMode.EQ -> controls.eq(side, band, steps)
        }
    }

    fun push() { keys++; if (mode == DeckMode.EQ) controls.eq(side, band, 0) else act(side, ringed()) }

    fun act(s: Side, stop: DeckStop) {
        when (stop) {
            DeckStop.LOAD -> onLoad(s)
            DeckStop.SYNC -> { controls.sync(s); moved = null }
            DeckStop.PLAY -> controls.playPause(s)
            else -> if (stop.cue > 0) controls.cue(s, stop.cue - 1) else controls.loop(s, stop.loop)
        }
    }

    fun choose(b: Band) { band = b }

    fun key(key: Key, shift: Boolean): Boolean {
        when (key) {
            Key.Tab -> turn(if (shift) -1 else 1)
            Key.DirectionLeft -> { keys++; pick(Side.A) }
            Key.DirectionRight -> { keys++; pick(Side.B) }
            Key.DirectionUp, Key.DirectionDown -> {
                keys++
                val by = if (key == Key.DirectionUp) -1 else 1
                if (mode == DeckMode.EQ) band = Band.entries[(band.ordinal + by).coerceIn(0, 2)]
                else { val l = stops(decks(), side); moved = l[(l.indexOf(ringed()) + by).coerceIn(0, l.size - 1)] }
            }
            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> push()
            else -> return false
        }
        return true
    }

    /** The wheel's keys, and double and triple pushes. */
    fun media(a: ButtonAction): Boolean {
        when (a) {
            ButtonAction.PLAY_PAUSE -> controls.playPause(side)
            ButtonAction.NEXT -> controls.cueBy(side, 1)
            ButtonAction.PREVIOUS -> controls.cueBy(side, -1)
            else -> return false
        }
        keys++
        return true
    }

    companion object {
        /** The ring goes back to where it rests after this long without a key. */
        const val REST_MS = 5_000L

        /** What this deck can do now, from top to bottom. */
        fun stops(d: DecksState, s: Side): List<DeckStop> {
            val deck = d.of(s)
            if (deck.song == null) return listOf(DeckStop.LOAD)
            val cues = deck.analysis?.let { TwoDecks.cues(it).size } ?: 1
            return DeckStop.entries.filter {
                when {
                    it == DeckStop.SYNC -> d.canSync && d.of(s.other).song != null
                    it.cue > 0 -> it.cue <= cues
                    it.loop > 0 -> deck.sure
                    else -> true
                }
            }
        }
    }
}

const val DECKS_TAG = "two_decks"
const val DECKS_LIST_TAG = "two_decks_list"
fun deckTag(s: Side) = "two_decks_${s.name.lowercase()}"
fun deckStopTag(s: Side, stop: DeckStop) = "two_decks_${s.name.lowercase()}_${stop.name.lowercase()}"
fun deckModeTag(m: DeckMode) = "two_decks_mode_${m.name.lowercase()}"

/** The two-deck screen with its controls. Only ever shown while the car is parked; [holds]: the knob is its own now. */
@Composable
internal fun DecksLayer(skin: MyPlaySkin, d: DecksState, controls: DeckControls, holds: Boolean, picture: Boolean, refocus: () -> Unit, onBack: () -> Unit, modifier: Modifier) {
    val latest by rememberUpdatedState(d)
    var loading by remember { mutableStateOf<Side?>(null) }
    val knob = remember(controls) { DeckKnob(controls, { latest }) { loading = it } }
    LaunchedEffect(knob.keys) { delay(DeckKnob.REST_MS); knob.restNow() }
    val c = skin.djColours()
    Box(modifier.fillMaxSize().background(LocalSkinTokens.current.background).pointerInput(Unit) { detectTapGestures { } }.testTag(DECKS_TAG)) {
        val side = loading
        if (side == null) {
            ScreenKeyHandler("two decks", enabled = holds && !picture, pushesWait = true, onBack = onBack, onMenu = { knob.nextMode(); true }, onMedia = knob::media, onKey = knob::key)
            skin.DjScaled { DecksFace(d, knob, c, skin.djCards, modes = holds) }
        } else {
            val deck = d.of(side)
            val heard = (deck.playing || deck.waiting) && (if (side == Side.A) d.fader < 0.95 else d.fader > 0.05)
            fun done() { loading = null; knob.restNow() }
            PickLayer(skin, stringResource(R.string.myplay_decks_load_title, side.name), if (side == Side.A) c.now else c.next, c, holds && !picture, refocus, sureFirst = heard,
                { query, got -> controls.browse(side, query, got) }, { controls.load(side, it); done() }, ::done)
        }
    }
}

private val sizeOfWave = 104.dp

private fun Modifier.tap(shape: Shape, tag: String, onTap: () -> Unit) = carFocusHighlight(shape).testTag(tag).pointerInput(tag) { detectTapGestures { onTap() } }

private fun style(size: Int, colour: Color, weight: FontWeight = FontWeight.Normal) = TextStyle(fontSize = size.sp, lineHeight = (size * 1.2f).sp, fontWeight = weight, color = colour)

@Composable
private fun Line(text: String, size: Int, colour: Color, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier) =
    Text(text, modifier, style = style(size, colour, weight), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)

/** The screen at 1280x720. Without [modes] the bottom's middle is left to an alert or a call, which has the knob then. */
@Composable
private fun DecksFace(d: DecksState, knob: DeckKnob, c: DjColours, cards: Boolean, modes: Boolean) {
    Box(Modifier.fillMaxSize()) {
        Wave(d.a, "A", c.now, d.at, c, cards, Modifier.align(Alignment.TopCenter).padding(top = 30.dp))
        Wave(d.b, "B", c.next, d.at, c, cards, Modifier.align(Alignment.TopCenter).padding(top = 146.dp))
        // The line both decks play at.
        Box(Modifier.align(Alignment.TopCenter).padding(top = 26.dp).size(6.dp, 230.dp).clip(CircleShape).background(c.text))
        for (s in Side.entries) {
            val at = if (s == Side.A) -1 else 1
            val colour = if (s == Side.A) c.now else c.next
            DeckFace(d.of(s), d.at, s, s == d.picked, colour, c, cards, { knob.pick(s) }, Modifier.align(Alignment.TopCenter).offset((470 * at).dp, 303.dp))
            Stops(d, s, knob, colour, c, cards, Modifier.align(Alignment.TopCenter).offset((258 * at).dp, 303.dp))
        }
        Knob(d, knob, c, Modifier.align(Alignment.TopCenter).padding(top = 288.dp))
        if (modes) Row(Modifier.align(Alignment.TopCenter).padding(top = 607.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val shape = if (cards) RoundedCornerShape(12.dp) else CircleShape
            DeckMode.entries.forEach { m ->
                val on = m == knob.mode
                Box(Modifier.height(50.dp).tap(shape, deckModeTag(m)) { knob.to(m) }.clip(shape).background(if (on) c.text else c.track.copy(alpha = c.track.alpha * 0.6f))
                    .semantics { selected = on }.padding(horizontal = 22.dp), contentAlignment = Alignment.Center) {
                    Line(stringResource(m.label), 24, if (on) c.glass.copy(alpha = 1f) else c.dim, if (on) FontWeight.ExtraBold else FontWeight.Normal)
                }
            }
        }
        if (modes) Line(hint(d, knob), 22, c.dim, modifier = Modifier.align(Alignment.TopCenter).padding(top = 670.dp).widthIn(max = 1180.dp))
    }
}

@Composable
private fun bandName(b: Band) = stringResource(when (b) { Band.LOW -> R.string.myplay_decks_low; Band.MID -> R.string.myplay_decks_mid; Band.HIGH -> R.string.myplay_decks_high })

@Composable
private fun hint(d: DecksState, knob: DeckKnob): String {
    d.problem?.let { return stringResource(if (it == DjProblem.NO_SPACE) R.string.myplay_dj_no_space else R.string.myplay_decks_cant_play) }
    val s = d.picked.name
    val turn = when (knob.mode) {
        DeckMode.FADE -> stringResource(R.string.myplay_decks_hint_fade)
        DeckMode.TEMPO_A, DeckMode.TEMPO_B -> stringResource(if (knob.ringed(d) == DeckStop.SYNC && !d.sync) R.string.myplay_decks_hint_resync else R.string.myplay_decks_hint_tempo, s)
        DeckMode.FILTER -> stringResource(R.string.myplay_decks_hint_filter, s)
        DeckMode.EQ -> stringResource(R.string.myplay_decks_hint_eq, bandName(knob.band), s)
    }
    return turn + " · " + stringResource(R.string.myplay_decks_hint_menu)
}

private fun percent(speed: Double): String {
    val p = Math.rint((speed - 1) * 1000) / 10
    return (if (p < 0) "−" else "+") + String.format(Locale.ROOT, "%.1f%%", abs(p))
}

@Composable
private fun DeckFace(k: DeckState, at: Long, side: Side, picked: Boolean, colour: Color, c: DjColours, cards: Boolean, onPick: () -> Unit, modifier: Modifier) {
    val shape = if (cards) RoundedCornerShape(18.dp) else CircleShape
    val now = heard(k, at)
    Column(modifier.width(260.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(234.dp).tap(shape, deckTag(side), onPick).semantics { selected = picked }.let { if (picked) it.border(7.dp, colour, shape) else it }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(212.dp).clip(shape).background(c.glass).border(2.dp, c.edge, shape))
            Canvas(Modifier.size(if (cards) 186.dp else 202.dp)) {
                val w = 11.dp.toPx()
                val played = if (k.duration > 0) (now() / k.duration).toFloat().coerceIn(0f, 1f) else 0f
                if (cards) {
                    // A card shows the song's place as a bar along its foot.
                    val y = size.height - w / 2
                    drawLine(c.track, Offset(w / 2, y), Offset(size.width - w / 2, y), w)
                    drawLine(colour, Offset(w / 2, y), Offset(w / 2 + (size.width - w) * played, y), w)
                } else {
                    val at = Offset(w / 2, w / 2)
                    val arc = Size(size.width - w, size.height - w)
                    drawArc(c.track, 0f, 360f, false, at, arc, style = Stroke(w))
                    if (played > 0) drawArc(colour, -90f, 360f * played, false, at, arc, style = Stroke(w, cap = StrokeCap.Round))
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val bpm = k.bpm
                val key = k.analysis?.key?.let(Keys::name)
                when {
                    k.loading != null -> Line(stringResource(R.string.myplay_decks_loading), 34, c.text, FontWeight.ExtraBold)
                    k.song == null -> Line(stringResource(R.string.myplay_decks_empty), 34, c.dim, FontWeight.ExtraBold)
                    bpm != null -> {
                        Line(String.format(Locale.ROOT, "%.1f", bpm), 52, c.text, FontWeight.ExtraBold)
                        Line(listOfNotNull(percent(k.speed), key).joinToString(" · "), 23, c.dim)
                    }
                    else -> {
                        Line(percent(k.speed), 40, c.text, FontWeight.ExtraBold)
                        Text(stringResource(if (k.analysis == null) R.string.myplay_decks_finding else R.string.myplay_decks_no_beat), Modifier.width(140.dp), style = style(21, c.dim), maxLines = 2, textAlign = TextAlign.Center)
                    }
                }
            }
        }
        Line((k.loading ?: k.song)?.title.orEmpty(), 30, if (picked) c.text else c.dim, FontWeight.ExtraBold, Modifier.padding(top = 10.dp).widthIn(max = 250.dp))
    }
}

/** The ringed stop and its neighbours; on the other deck, what lies round its play button. */
@Composable
private fun Stops(d: DecksState, side: Side, knob: DeckKnob, colour: Color, c: DjColours, cards: Boolean, modifier: Modifier) {
    val all = DeckKnob.stops(d, side)
    val at = all.indexOf(knob.ringed(d, side))
    val k = d.of(side)
    val ring = side == d.picked && knob.mode != DeckMode.EQ
    Column(modifier.height(234.dp).width(160.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
        for (by in -1..1) {
            val stop = all.getOrNull(at + by)
            val mid = by == 0
            if (stop == null) { Box(Modifier.size(112.dp, 54.dp)); continue }
            val shape = if (cards) RoundedCornerShape(14.dp) else CircleShape
            // On: this very loop runs, or the two decks are locked.
            val on = (stop.loop > 0 && stop.loop == k.loop) || (stop == DeckStop.SYNC && d.sync)
            val lit = mid && ring
            Box(
                Modifier.size(if (mid) 148.dp else 112.dp, if (mid) 80.dp else 54.dp).let { if (lit) it.border(6.dp, colour, shape) else it }, contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(if (mid) 128.dp else 112.dp, if (mid) 60.dp else 50.dp).alpha(if (mid) 1f else 0.7f).tap(shape, deckStopTag(side, stop)) { knob.pick(side); knob.act(side, stop) }
                        .clip(shape).background(if (lit) colour else c.track).let { if (on && !lit) it.border(3.dp, colour, shape) else it }.semantics { selected = on },
                    contentAlignment = Alignment.Center,
                ) { Line(stopName(stop, k), if (mid) 26 else 22, if (lit) c.onAccent else c.text, if (mid || on) FontWeight.ExtraBold else FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun stopName(s: DeckStop, k: DeckState): String = when (s) {
    DeckStop.LOAD -> stringResource(R.string.myplay_decks_load)
    DeckStop.SYNC -> stringResource(R.string.myplay_decks_sync)
    DeckStop.PLAY -> stringResource(if (k.waiting) R.string.myplay_decks_waiting else if (k.playing) R.string.myplay_decks_pause else R.string.myplay_decks_play)
    else -> if (s.cue > 0) stringResource(R.string.myplay_decks_cue, s.cue) else stringResource(R.string.myplay_decks_loop, s.loop)
}

@Composable
private fun Knob(d: DecksState, knob: DeckKnob, c: DjColours, modifier: Modifier) {
    val k = d.of(d.picked)
    val colour = if (d.picked == Side.A) c.now else c.next
    Box(
        modifier.size(264.dp).carFocusHighlight(CircleShape).clip(CircleShape).background(c.glass).border(2.dp, c.edge, CircleShape)
            // A tap on the left or the right half is one click of the knob.
            .pointerInput(knob) { detectTapGestures { p -> knob.turn(if (p.x < size.width / 2) -1 else 1) } },
        contentAlignment = Alignment.Center,
    ) {
        if (knob.mode == DeckMode.EQ) { Bands(k, d.picked, knob, colour, c); return@Box }
        val turned = when (knob.mode) {
            DeckMode.FADE -> (d.fader * 270 - 135).toFloat()
            DeckMode.FILTER -> k.filter * 135
            else -> ((k.speed - 1) / 0.08 * 135).toFloat().coerceIn(-135f, 135f)
        }
        Canvas(Modifier.size(240.dp)) {
            val w = 16.dp.toPx()
            fun part(col: Color, from: Float, to: Float) = drawArc(col, min(from, to) - 90, abs(to - from), false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
            part(c.track, -135f, 135f)
            if (knob.mode == DeckMode.FADE) { part(c.next, turned, 135f); part(c.now, -135f, turned) } else part(colour, 0f, turned)
            val r = (size.width - w) / 2
            val a = Math.toRadians(turned - 90.0)
            val dot = center + Offset((r * cos(a)).toFloat(), (r * sin(a)).toFloat())
            drawCircle(c.glass.copy(alpha = 1f), 19.dp.toPx(), dot)
            drawCircle(c.text, 15.dp.toPx(), dot)
        }
        Column(Modifier.padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (knob.mode) {
                DeckMode.FADE -> Row(horizontalArrangement = Arrangement.spacedBy(50.dp)) {
                    Line("A", 58, c.now.copy(alpha = (1.15f - d.fader.toFloat()).coerceIn(0.4f, 1f)), FontWeight.ExtraBold)
                    Line("B", 58, c.next.copy(alpha = (0.15f + d.fader.toFloat()).coerceIn(0.4f, 1f)), FontWeight.ExtraBold)
                }
                DeckMode.FILTER -> Line(stringResource(if (k.filter < 0) R.string.myplay_decks_dull else if (k.filter > 0) R.string.myplay_decks_thin else R.string.myplay_decks_off), 52, c.text, FontWeight.ExtraBold)
                else -> Line(percent(k.speed), 48, c.text, FontWeight.ExtraBold)
            }
            Line(if (knob.mode == DeckMode.FILTER) stringResource(R.string.myplay_decks_filter_of, d.picked.name) else stringResource(knob.mode.label), 24, c.dim)
        }
    }
}

@Composable
private fun Bands(k: DeckState, side: Side, knob: DeckKnob, colour: Color, c: DjColours) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (b in Band.entries) {
                val v = when (b) { Band.LOW -> k.low; Band.MID -> k.mid; Band.HIGH -> k.high }
                val on = b == knob.band
                Column(Modifier.width(62.dp).tap(CircleShape, "two_decks_${b.name.lowercase()}") { knob.choose(b) }.semantics { selected = on }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(42.dp, 132.dp)) {
                        val w = 22.dp.toPx()
                        val x = (size.width - w) / 2
                        val y = 10.dp.toPx()
                        val h = size.height - 2 * y
                        val round = CornerRadius(w / 2)
                        drawRoundRect(c.track, Offset(x, y), Size(w, h), round)
                        if (v > 0) (h * v).coerceAtLeast(w).let { drawRoundRect(colour, Offset(x, y + h - it), Size(w, it), round) }
                        val s = 5.dp.toPx()
                        if (on) drawRoundRect(colour, Offset(s / 2, s / 2), Size(size.width - s, size.height - s), CornerRadius(size.width / 2), style = Stroke(s))
                    }
                    Line(bandName(b), 22, if (on) c.text else c.dim, if (on) FontWeight.ExtraBold else FontWeight.Normal)
                }
            }
        }
        Line(stringResource(if (k.low == 0f) R.string.myplay_decks_bass_off else R.string.myplay_decks_eq_of, side.name), 20, c.dim)
    }
}

// ---- the waveforms ----

/** Where the deck is, in seconds, moving smoothly between two reports. To be read while drawing. */
@Composable
private fun heard(k: DeckState, at: Long): () -> Double {
    val latest by rememberUpdatedState(k to at)
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(k.playing) { while (k.playing) withInfiniteAnimationFrameMillis { frame = it } }
    val shown = remember { Shown() }
    return { frame; shown.now(latest.first, latest.second, SystemClock.elapsedRealtime()) }
}

/** Follows the reported place without jerks: small differences are worked off, big ones (a jump, a loop) taken at once. */
internal class Shown {
    private var place = Double.NaN
    private var last = 0L
    fun now(k: DeckState, at: Long, time: Long): Double {
        if (!k.playing) { place = Double.NaN; return k.position }
        var want = k.position + (time - at).coerceIn(0, 1000) / 1000.0 * k.speed
        val grid = k.analysis?.grid
        if (k.loop > 0 && grid != null) {
            val long = k.loop * grid.period(grid.beatAt(k.loopFrom))
            if (want >= k.loopFrom + long) want = k.loopFrom + (want - k.loopFrom).mod(long)
        }
        val next = place + (time - last) / 1000.0 * k.speed
        place = if (place.isNaN() || abs(want - next) > 0.15) want else next + (want - next) * 0.08
        last = time
        return place
    }
}

/** Dp to a second as heard: both decks at the same scale, so that beats that fall together stand together. */
private const val WAVE_DP = 128f

@Composable
private fun Wave(k: DeckState, name: String, colour: Color, at: Long, c: DjColours, cards: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(if (cards) 14.dp else 20.dp)
    val now = heard(k, at)
    val a = k.analysis
    val cues = remember(a) { if (k.song != null && a != null) TwoDecks.cues(a) else emptyList() }
    Box(modifier.size(1192.dp, sizeOfWave).clip(shape).background(c.glass).border(2.dp, c.edge, shape)) {
        val numbers = androidx.compose.ui.text.rememberTextMeasurer()
        Canvas(Modifier.fillMaxSize()) {
            if (a == null) return@Canvas
            val place = now()
            val per = WAVE_DP.dp.toPx() / k.speed.toFloat() // to a second of the song
            val mid = size.width / 2
            val left = 66.dp.toPx()
            fun x(t: Double) = mid + ((t - place) * per).toFloat()
            clipRect(left, 0f, size.width - 8.dp.toPx(), size.height) {
                if (k.loop > 0) a.grid?.let { g ->
                    val from = x(k.loopFrom)
                    drawRect(colour.copy(alpha = 0.22f), Offset(from, 0f), Size((k.loop * g.period(g.beatAt(k.loopFrom)) * per).toFloat(), size.height))
                }
                sound(a, place, per, left, colour, c.text)
                a.grid?.takeIf { a.sure }?.let { g ->
                    val first = ceil(g.beatAt(place - (mid - left) / per)).toInt()
                    val last = floor(g.beatAt(place + (size.width - mid) / per)).toInt()
                    for (b in first..last) {
                        val bar = g.startsBar(b)
                        val h = (if (bar) 16 else 9).dp.toPx()
                        drawRect(c.text.copy(alpha = 0.75f), Offset(x(g.timeAt(b)) - (if (bar) 2 else 1).dp.toPx(), size.height - h - 2.dp.toPx()), Size((if (bar) 4 else 2).dp.toPx(), h))
                    }
                }
                cues.forEachIndexed { i, t ->
                    val at = x(t)
                    if (at < left - 20 || at > size.width + 20) return@forEachIndexed
                    drawRect(c.text, Offset(at - 1.5f.dp.toPx(), 0f), Size(3.dp.toPx(), size.height))
                    drawCircle(c.text, 13.dp.toPx(), Offset(at, 16.dp.toPx()))
                    val n = numbers.measure("${i + 1}", style(19, c.glass.copy(alpha = 1f), FontWeight.ExtraBold))
                    drawText(n, topLeft = Offset(at - n.size.width / 2f, 16.dp.toPx() - n.size.height / 2f))
                }
            }
        }
        Box(Modifier.align(Alignment.CenterStart).padding(start = 12.dp).size(44.dp).clip(if (cards) RoundedCornerShape(10.dp) else CircleShape).background(colour), contentAlignment = Alignment.Center) {
            Line(name, 28, c.onAccent, FontWeight.ExtraBold)
        }
    }
}

/** The sound as bars: how loud in the deck's colour, the bass in it in the text's. Paler once played. */
private fun DrawScope.sound(a: SongAnalysis, place: Double, per: Float, left: Float, colour: Color, bass: Color) {
    val mid = size.width / 2
    val rate = SongAnalysis.WAVE_RATE
    val step = 2 // two values to a bar
    val n = a.wave.size / 2
    val from = (((place - (mid - left) / per) * rate / step).toInt() - 1).coerceAtLeast(0)
    val to = min(((place + mid / per) * rate / step).toInt() + 1, n / step - 1)
    val y = size.height / 2
    val h = y - 10.dp.toPx()
    for (part in 0..1) {
        val behind = ArrayList<Offset>()
        val ahead = ArrayList<Offset>()
        for (i in from..to) {
            var v = 0
            for (j in 0 until step) v = max(v, a.wave[2 * (i * step + j) + part].toInt() and 255)
            val x = mid + (((i + 0.5) * step / rate - place) * per).toFloat()
            val tall = max(1f, h * v / 255f)
            (if (x < mid) behind else ahead).let { it += Offset(x, y - tall); it += Offset(x, y + tall) }
        }
        val col = if (part == 0) colour else bass
        val w = 3.4f.dp.toPx()
        drawPoints(behind, PointMode.Lines, col.copy(alpha = if (part == 0) 0.45f else 0.25f), w, StrokeCap.Round)
        drawPoints(ahead, PointMode.Lines, col.copy(alpha = if (part == 0) 0.95f else 0.5f), w, StrokeCap.Round)
    }
}

// ---- putting a song on ----

/** A list of songs to pick one from, and the letter ring over it: only while the car stands. [sureFirst]: it takes a second push. */
@Composable
internal fun PickLayer(skin: MyPlaySkin, title: String, colour: Color, c: DjColours, active: Boolean, refocus: () -> Unit, sureFirst: Boolean,
    browse: (String, (List<DjPick>) -> Unit) -> Unit, onPick: (DjSong) -> Unit, onDone: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<List<DjPick>?>(null) }
    var at by remember { mutableIntStateOf(0) }
    var typing by remember { mutableStateOf(false) }
    /** Pushed once onto a deck that is heard: the next push means it. */
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(query) { at = 0; sure = false; browse(query) { list = it } }
    fun move(by: Int) { sure = false; at = (at + by).coerceIn(0, max(0, (list?.size ?: 0) - 1)) }
    fun load(i: Int) {
        val pick = list?.getOrNull(i) ?: return
        if (i != at) sure = false
        at = i
        if (sureFirst && !sure) { sure = true; return }
        onPick(pick.song)
    }
    fun search() { if (skin.letterRing != null) typing = true }
    if (typing) {
        // The ring has the focus and its own keys (Back closes it); this only keeps the home's away from them.
        ScreenKeyHandler("dj search", enabled = active, onBack = { typing = false; refocus() }, toFocused = true) { _, _ -> false }
        fun done() { typing = false; refocus() }
        skin.letterRing?.invoke(LetterRingInput(query, stringResource(R.string.myplay_decks_search), list?.size, { query += it }, { query = query.dropLast(1) }, ::done, ::done, { !active }), Modifier.fillMaxSize())
        return
    }
    ScreenKeyHandler("dj songs", enabled = active, onBack = onDone) { key, shift ->
        when (key) {
            Key.Tab -> move(if (shift) -1 else 1)
            Key.DirectionUp -> move(-1)
            Key.DirectionDown -> move(1)
            Key.DirectionRight -> search()
            Key.DirectionLeft -> onDone()
            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> load(at)
            else -> return@ScreenKeyHandler false
        }
        true
    }
    skin.DjScaled {
        Box(Modifier.fillMaxSize().testTag(DECKS_LIST_TAG)) {
            Line(title, 34, c.text, FontWeight.ExtraBold, Modifier.padding(start = 60.dp, top = 36.dp))
            Line(stringResource(R.string.myplay_decks_load_hint), 24, c.dim, modifier = Modifier.padding(start = 60.dp, top = 80.dp))
            val shape = if (skin.djCards) RoundedCornerShape(12.dp) else CircleShape
            Box(Modifier.align(Alignment.TopEnd).padding(top = 40.dp, end = 60.dp).widthIn(min = 300.dp, max = 460.dp).height(60.dp).tap(shape, "two_decks_search") { search() }.clip(shape).background(c.glass).border(2.dp, c.edge, shape).padding(horizontal = 26.dp), contentAlignment = Alignment.CenterStart) {
                Line(query.ifEmpty { stringResource(R.string.myplay_decks_search) }, 26, if (query.isEmpty()) c.dim else c.text)
            }
            val all = list
            when {
                all == null -> Line(stringResource(R.string.myplay_decks_loading), 34, c.dim, FontWeight.ExtraBold, Modifier.align(Alignment.Center))
                all.isEmpty() -> Line(stringResource(R.string.myplay_decks_nothing_found), 34, c.text, FontWeight.ExtraBold, Modifier.align(Alignment.Center))
                else -> {
                    for (by in -1..1) all.getOrNull(at + by)?.let { p -> Song(p, by, sure && by == 0, colour, c, skin.djCards) { load(at + by) } }
                    Line(stringResource(R.string.myplay_decks_more, all.size), 22, c.dim, modifier = Modifier.padding(start = 230.dp, top = 604.dp))
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Song(p: DjPick, by: Int, again: Boolean, colour: Color, c: DjColours, cards: Boolean, onTap: () -> Unit) {
    val on = by == 0
    val shape = if (cards) RoundedCornerShape(16.dp) else CircleShape
    val high: Dp = if (on) 140.dp else 86.dp
    Box(Modifier.align(Alignment.TopCenter).padding(top = (380 + 145 * by).dp - high / 2).size(if (on) 844.dp else 700.dp, high).let { if (on) it.border(7.dp, colour, shape) else it.alpha(0.6f) }, contentAlignment = Alignment.Center) {
        Row(
            Modifier.size(if (on) 820.dp else 700.dp, if (on) 116.dp else 86.dp).tap(shape, "two_decks_song_$by", onTap).clip(shape).background(c.glass).border(2.dp, if (on) colour else c.edge, shape).padding(horizontal = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Line(p.song.title, if (on) 36 else 30, c.text, FontWeight.ExtraBold)
                val facts = listOfNotNull(p.song.artist, p.bpm?.let { String.format(Locale.ROOT, "%.0f BPM", it) }, Keys.name(p.key)).joinToString(" · ")
                if (facts.isNotEmpty()) Line(facts, 24, c.dim)
            }
            val word = if (again) R.string.myplay_decks_again else when (p.match) {
                DjPick.Match.BEST -> R.string.myplay_decks_best
                DjPick.Match.GOOD -> R.string.myplay_decks_good
                DjPick.Match.NONE -> R.string.myplay_decks_none
                DjPick.Match.UNKNOWN -> null
            }
            if (word != null) Line(stringResource(word), if (on) 28 else 24, if (on) colour else c.dim, FontWeight.ExtraBold, Modifier.padding(start = 20.dp))
        }
    }
}

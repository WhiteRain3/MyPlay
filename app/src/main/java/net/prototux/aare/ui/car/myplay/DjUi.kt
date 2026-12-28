package net.prototux.aare.ui.car.myplay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import net.prototux.aare.R
import net.prototux.aare.dj.Dj
import net.prototux.aare.dj.DjPick
import net.prototux.aare.dj.DjProblem
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.DjState
import net.prototux.aare.dj.MixPlace
import net.prototux.aare.dj.MixStyle
import net.prototux.aare.dj.Move
import net.prototux.aare.dj.Simple
import net.prototux.aare.ui.car.NowPlaying
import net.prototux.aare.ui.car.ScreenKeyHandler
import net.prototux.aare.ui.car.carFocusHighlight

/** What the car's screens ask of the DJ; the real one is [Dj], tests bring their own. */
interface DjControls {
    val state: StateFlow<DjState>
    fun start()
    fun playPause()
    fun mixNow()
    /** One style longer (1) or shorter (-1). */
    fun turnStyle(step: Int)
    /** Thumb up or down for the mix or the song; down twice soon: the mix was badly made; up after either takes it back. */
    fun thumb(up: Boolean) {}
    /** Of the songs offered: this one next; not this one. */
    fun choose(id: String) {}
    fun notThis(id: String) {}
    /** Any song next, and the songs to choose it from. */
    fun playNext(song: DjSong) {}
    fun browseNext(query: String, got: (List<DjPick>) -> Unit) {}
    /** The song [playing] is, when it is in Auto DJ's own list. Reads the storage: not on the main thread. */
    fun find(playing: NowPlaying): DjSong? = null
    /** Auto DJ goes on with [song], where [playing] is in it. */
    fun goOnWith(song: DjSong, playing: NowPlaying) {}
    /** The two decks; null where there are none. */
    val decks: DeckControls? get() = null

    class Real(private val context: Context) : DjControls {
        override val state get() = Dj.state
        override fun start() = Dj.start(context)
        override fun playPause() = Dj.playPause()
        override fun mixNow() = Dj.mixNow()
        override fun turnStyle(step: Int) = Dj.turnStyle(context, step)
        override fun thumb(up: Boolean) = Dj.thumb(up)
        override fun choose(id: String) = Dj.choose(id)
        override fun notThis(id: String) = Dj.notThis(id)
        override fun playNext(song: DjSong) { Dj.playNext(song) }
        override fun browseNext(query: String, got: (List<DjPick>) -> Unit) = Dj.browse(query, got)
        override fun find(playing: NowPlaying) = Dj.find(context, playing.title, playing.subtitle, playing.durationMs / 1000.0)
        override fun goOnWith(song: DjSong, playing: NowPlaying) = Dj.goOnWith(context, song, playing.positionMs, playing.updatedAtMs, playing.playing)
        override val decks get() = DeckControls.Real
    }
}

val LocalDjControls = staticCompositionLocalOf<DjControls?> { null }

@Composable
internal fun djControls(): DjControls = LocalDjControls.current ?: LocalContext.current.applicationContext.let { c -> remember(c) { DjControls.Real(c) } }

/** Auto DJ's driving screen, worked out from the DJ's state. Two titles, one time, one word, the style: nothing more. */
data class DjView(
    val from: Song?, val to: Song?,
    val middle: Middle,
    /** The time that goes with [middle], in whole seconds; null: none known. */
    val seconds: Int?,
    /** 0..1 of the song played, and where in it the mix comes. */
    val played: Float, val mixAt: Float?,
    /** 0..1 through the mix now running. */
    val mixing: Float?,
    val style: MixStyle,
    val problem: DjProblem?,
    /** The mix now running or coming, and how many bars it takes where that says something; null: not known yet. */
    val move: Move? = null,
    val bars: Int? = null,
    /** With [Middle.SOON]: what the [seconds] lead to. */
    val place: MixPlace? = null,
    /** The mix is only a simple one, and why. */
    val simple: Simple? = null,
    /** The song now playing has never been played before, nor rated. */
    val new: Boolean = false,
) {
    class Song(val title: String, val art: ByteArray?) {
        override fun equals(other: Any?) = other is Song && other.title == title && other.art === art
        override fun hashCode() = title.hashCode()
    }

    enum class Middle { LOADING, PAUSED, TO_MIX, TO_END, SOON, MIXING, PROBLEM }

    companion object {
        fun of(s: DjState): DjView {
            val now = s.now?.let { Song(it.song.title, s.art) }
            val next = s.next?.let { Song(it.song.title, s.nextArt) }
            // Halfway through a mix the next song becomes "now"; on the screen both stay where they are until it is over.
            val over = s.mixing && s.next == null && s.last != null
            val end = if (s.duration > 0) (s.duration - s.position).coerceAtLeast(0.0) / s.speed else null
            val mix = s.untilMix.takeIf { !it.isNaN() && !s.mixing }
            val middle = when {
                !s.on -> if (s.problem != null) Middle.PROBLEM else Middle.PAUSED
                now == null -> Middle.LOADING
                !s.playing -> Middle.PAUSED
                // Asked for: what counts is when the next song takes over, also while it already creeps in.
                s.asked && (!s.mixing || !s.untilOver.isNaN()) -> Middle.SOON
                s.mixing -> Middle.MIXING
                mix != null -> Middle.TO_MIX
                else -> Middle.TO_END
            }
            return DjView(
                from = if (over) Song(s.last!!.song.title, s.lastArt) else now,
                to = if (over) now else next,
                middle = middle,
                seconds = when (middle) { Middle.TO_MIX -> mix; Middle.TO_END -> end; Middle.MIXING -> s.mixLeft; Middle.SOON -> s.untilOver.takeIf { !it.isNaN() }; else -> null }?.roundToInt(),
                played = if (s.duration > 0) (s.position / s.duration).toFloat().coerceIn(0f, 1f) else 0f,
                mixAt = markOf(s),
                mixing = if (s.mixing) s.progress.toFloat() else null,
                style = s.style, problem = s.problem,
                move = s.move, bars = (s.moveBeats / 4).takeIf { it > 0 && (s.move == Move.BASS_SWAP || s.move == Move.FILTER || s.move == Move.LONG) },
                place = s.place, simple = s.simple, new = s.new && !over,
            )
        }

        /** How far into the song (0..1) the next mix starts; null when none is planned. */
        fun markOf(s: DjState): Float? =
            if (!s.on || s.now == null || s.mixing || s.untilMix.isNaN() || s.duration <= 0) null
            else ((s.position + s.untilMix * s.speed) / s.duration).toFloat().takeIf { it < 1f }?.coerceAtLeast(0f)

        fun clock(seconds: Int) = "%d:%02d".format(seconds / 60, seconds % 60)
    }
}

data class DjColours(
    val text: Color, val dim: Color, val track: Color, val glass: Color, val edge: Color, val halo: Color,
    val now: Color, val next: Color, val onAccent: Color,
)

/**
 * Auto DJ's screen over the home, with the car's controls while it [holds] them: a turn is the mix style, a push
 * mixes at the next good place, a second one changes at once (or it plays, when paused), Back and Menu close it and the music goes on. Pad up and down are the thumbs,
 * right is Next up. While [parked], pad left opens the two decks; the moment it is not, Auto DJ has them back. [picture]: only drawn. [refocus]: gives the engine the keys again; [onDecks]: whether the two decks have the screen;
 * [onList]: whether Next up shows.
 */
@Composable
internal fun AutoDjLayer(skin: MyPlaySkin, holds: Boolean, picture: Boolean, parked: Boolean, onDecks: (Boolean) -> Unit, onList: (Boolean) -> Unit, refocus: () -> Unit, onClose: () -> Unit, modifier: Modifier, onBack: () -> Unit = onClose) {
    val dj = djControls()
    val state by dj.state.collectAsState()
    val latest by rememberUpdatedState(state)
    val close by rememberUpdatedState(onClose)
    fun push() {
        val s = latest
        when { !s.on -> dj.start(); !s.playing -> dj.playPause(); else -> dj.mixNow() }
    }
    if (!picture) {
        LaunchedEffect(Unit) { if (!latest.on) dj.start() }
        // An app took the screen: coming back from it is the plain home.
        DisposableEffect(Unit) { onDispose { dj.decks?.close(); close() } }
    }
    val decks = state.decks
    // Two decks were on the screen until the car moved off: say where they went.
    val shown = remember { booleanArrayOf(false) }
    var gone by remember { mutableStateOf(false) }
    LaunchedEffect(parked) {
        if (parked) { gone = false; return@LaunchedEffect }
        if (!picture) dj.decks?.close()
        if (shown[0]) { shown[0] = false; gone = true; delay(5_000); gone = false }
    }
    if (decks != null && parked) {
        DisposableEffect(Unit) { shown[0] = true; onDecks(true); onDispose { onDecks(false) } }
        dj.decks?.let { DecksLayer(skin, decks, it, holds, picture, refocus, onBack = { shown[0] = false; it.close() }, modifier) }
        return
    }
    var choosing by remember { mutableStateOf(false) }
    val canChoose = state.on && state.now != null
    if (choosing && canChoose) {
        DisposableEffect(Unit) { onList(true); onDispose { onList(false) } }
        NextUpLayer(skin, state, dj, holds && !picture, parked, refocus, onDone = { choosing = false }, modifier)
        return
    }
    val canOpen = parked && dj.decks != null && state.on && state.now != null
    ScreenKeyHandler("auto dj", enabled = holds && !picture, onBack = onBack) { key, shift ->
        when (key) {
            Key.Tab -> { dj.turnStyle(if (shift) -1 else 1); true }
            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> { push(); true }
            Key.DirectionUp -> { dj.thumb(true); true }
            Key.DirectionDown -> { dj.thumb(false); true }
            Key.DirectionLeft -> { if (canOpen) dj.decks?.open(); true }
            Key.DirectionRight -> { if (canChoose) choosing = true; true }
            else -> false
        }
    }
    val view = DjView.of(state)
    // An alert or a call uses the bottom's middle: the style (which cannot be turned then) makes room.
    androidx.compose.runtime.CompositionLocalProvider(LocalDjStyleShown provides (holds && state.thumbed == null), LocalDjNextUp provides { if (canChoose) choosing = true }) {
        skin.AutoDj(view, ::push, { to -> dj.turnStyle(to.ordinal - latest.style.ordinal) }, modifier.testTag(AUTO_DJ_TAG))
    }
    val c = skin.djColours()
    // In the place of the style, which the thumbs are not about; an alert or a call has it first.
    if (holds) state.thumbed?.let { t -> skin.DjScaled { Box(Modifier.fillMaxSize()) { ThumbNote(t, c, skin.djCards) } } }
    if (canOpen || gone) skin.DjScaled {
        Box(Modifier.fillMaxSize()) {
            val shape = if (skin.djCards) RoundedCornerShape(14.dp) else CircleShape
            if (gone) Column(
                Modifier.align(Alignment.TopCenter).padding(top = 44.dp).offset(x = 100.dp).clip(shape).background(c.glass).border(3.dp, c.now, shape).testTag(DECKS_GONE_TAG).padding(horizontal = 44.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.myplay_decks_parked), style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = c.text), maxLines = 1)
                Text(stringResource(R.string.myplay_decks_carries_on), style = TextStyle(fontSize = 25.sp, color = c.dim), maxLines = 1)
            } else Box(
                Modifier.align(Alignment.TopCenter).padding(top = 64.dp).offset(x = 15.dp).height(64.dp).carFocusHighlight(shape).clip(shape).background(c.glass).border(2.dp, c.edge, shape)
                    .testTag(DECKS_OPEN_TAG).pointerInput(Unit) { detectTapGestures { dj.decks?.open() } }.padding(horizontal = 30.dp),
                contentAlignment = Alignment.Center,
            ) { Text("◂  " + stringResource(R.string.myplay_decks_open), style = TextStyle(fontSize = 27.sp, fontWeight = FontWeight.SemiBold, color = c.text), maxLines = 1) }
        }
    }
}

internal val LocalDjStyleShown = staticCompositionLocalOf { true }
internal val LocalDjNextUp = staticCompositionLocalOf<() -> Unit> { {} }

const val AUTO_DJ_TAG = "auto_dj"
const val DECKS_OPEN_TAG = "auto_dj_decks"
const val DECKS_GONE_TAG = "auto_dj_decks_gone"
const val DJ_MIDDLE_TAG = "auto_dj_middle"
fun djStyleTag(s: MixStyle) = "auto_dj_style_${s.name.lowercase()}"

private fun styleName(s: MixStyle) = when (s) {
    MixStyle.QUICK -> R.string.myplay_dj_quick
    MixStyle.SMOOTH -> R.string.myplay_dj_smooth
    MixStyle.LONG -> R.string.myplay_dj_long
}

internal fun moveName(m: Move) = when (m) {
    Move.BASS_SWAP -> R.string.myplay_dj_bass_swap
    Move.FILTER -> R.string.myplay_dj_filter_blend
    Move.LONG -> R.string.myplay_dj_long_blend
    Move.ECHO_OUT -> R.string.myplay_dj_echo_out
    Move.CUT -> R.string.myplay_dj_quick_cut
    Move.FADE -> R.string.myplay_dj_fade
    Move.DROP -> R.string.myplay_dj_drop_swap
}

/** The screen at 1280x720, in round parts or (with [cards]) in square ones. */
@Composable
fun AutoDjFace(view: DjView, c: DjColours, cards: Boolean, onPush: () -> Unit, onStyle: (MixStyle) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        if (view.middle == DjView.Middle.PROBLEM) { Problem(view.problem, c, cards, onPush, Modifier.align(Alignment.Center)); return@Box }
        Row(Modifier.align(Alignment.TopCenter).offset(x = 15.dp, y = if (cards) 248.dp else 236.dp), verticalAlignment = Alignment.Top) {
            Side(view.from, R.string.myplay_dj_now, c.now, bright = view.mixing == null || view.mixing < 0.5f, c, cards, new = view.new)
            Middle(view, c, cards, onPush)
            Side(view.to, R.string.myplay_dj_next, c.next, bright = view.mixing != null && view.mixing >= 0.5f, c, cards, onTap = LocalDjNextUp.current)
        }
        if (LocalDjStyleShown.current) Styles(view.style, c, cards, onStyle, Modifier.align(Alignment.BottomCenter).padding(bottom = if (cards) 40.dp else 56.dp).offset(x = 15.dp))
    }
}

private fun TextStyle.over(colour: Color, halo: Color) = copy(color = colour, shadow = Shadow(halo, Offset.Zero, 14f))

@Composable
private fun Side(song: DjView.Song?, label: Int, accent: Color, bright: Boolean, c: DjColours, cards: Boolean, new: Boolean = false, onTap: (() -> Unit)? = null) {
    val shape = if (cards) RoundedCornerShape(14.dp) else CircleShape
    Column(Modifier.width(250.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.height(28.dp), verticalAlignment = Alignment.CenterVertically) {
            val small = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold).over(accent, c.halo)
            Text(stringResource(label), style = small, maxLines = 1)
            if (new) NewChip(c)
            // Pad right leads there.
            if (onTap != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(28.dp), tint = accent)
        }
        Box(Modifier.padding(top = 12.dp).size(236.dp).let { m -> if (onTap != null) m.pointerInput(Unit) { detectTapGestures { onTap() } } else m }.clip(shape).background(c.glass).border(2.dp, c.edge, shape), contentAlignment = Alignment.Center) {
            if (cards) Box(Modifier.align(Alignment.TopCenter).height(7.dp).width(236.dp).background(accent))
            val art = rememberArt(song?.art)
            val face = Modifier.size(if (cards) 204.dp else 208.dp).clip(if (cards) RoundedCornerShape(8.dp) else CircleShape)
            when {
                art != null -> Image(art.asImageBitmap(), null, face, contentScale = ContentScale.Crop)
                song != null -> Box(face.background(accent.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MusicNote, null, Modifier.size(88.dp), tint = accent) }
            }
        }
        Text(song?.title.orEmpty(), Modifier.padding(top = 8.dp).widthIn(max = 236.dp),
            style = TextStyle(fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.ExtraBold).over(if (bright) c.text else c.dim, c.halo),
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun rememberArt(bytes: ByteArray?): Bitmap? = remember(bytes) { bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() } }

@Composable
private fun Middle(view: DjView, c: DjColours, cards: Boolean, onPush: () -> Unit) {
    val time = view.seconds?.let(DjView::clock)
    val full = view.problem == DjProblem.NO_SPACE && view.to == null
    val (big, small) = when (view.middle) {
        DjView.Middle.TO_MIX -> time to ((view.move?.let(::moveName) ?: view.simple?.let { R.string.myplay_dj_simple })?.let { stringResource(R.string.myplay_dj_to_move, stringResource(it).lowercase()) } ?: stringResource(R.string.myplay_dj_to_mix))
        DjView.Middle.TO_END -> time to stringResource(if (full) R.string.myplay_dj_storage_full else R.string.myplay_dj_to_end)
        DjView.Middle.MIXING -> stringResource(view.move?.let(::moveName) ?: if (view.simple != null) R.string.myplay_dj_simple else R.string.myplay_dj_mixing) to
            (view.simple?.let { stringResource(if (it == Simple.NOT_CHECKED) R.string.myplay_dj_not_checked else R.string.myplay_dj_no_beat) } ?: view.bars?.let { pluralStringResource(R.plurals.myplay_dj_bars, it, it) } ?: time?.let { stringResource(R.string.myplay_dj_left, it) })
        DjView.Middle.SOON -> if (view.seconds == null) stringResource(R.string.myplay_dj_soon) to null else view.seconds.toString() to when (view.place) {
            MixPlace.DROP -> stringResource(R.string.myplay_dj_to_drop)
            MixPlace.PHRASE -> stringResource(R.string.myplay_dj_to_phrase)
            MixPlace.BAR -> stringResource(R.string.myplay_dj_to_bar)
            null -> stringResource(R.string.myplay_dj_to_mix)
        }
        DjView.Middle.LOADING -> stringResource(R.string.myplay_dj_loading) to null
        else -> stringResource(R.string.myplay_dj_paused) to stringResource(R.string.myplay_dj_push_play)
    }
    val numbers = view.middle == DjView.Middle.TO_MIX || view.middle == DjView.Middle.TO_END || view.middle == DjView.Middle.SOON && view.seconds != null
    Box(
        Modifier.padding(top = 32.dp).size(256.dp).carFocusHighlight(CircleShape).clip(CircleShape).background(c.glass).border(2.dp, c.edge, CircleShape)
            .pointerInput(Unit) { detectTapGestures { onPush() } }.testTag(DJ_MIDDLE_TAG),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(240.dp)) {
            val w = 16.dp.toPx()
            val at = Offset(w / 2, w / 2)
            val arc = Size(size.width - w, size.height - w)
            fun part(colour: Color, from: Float, to: Float, cap: StrokeCap) =
                drawArc(colour, -90f + 360f * from, 360f * (to - from).coerceAtLeast(0f), false, at, arc, style = Stroke(w, cap = cap))
            part(c.track, 0f, 1f, StrokeCap.Butt)
            val cap = if (cards) StrokeCap.Butt else StrokeCap.Round
            if (view.mixing != null) part(c.next, 0f, view.mixing, cap)
            else {
                view.mixAt?.let { part(c.next, it, 1f, StrokeCap.Butt) }
                part(c.now, 0f, view.played, cap)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (big != null) Text(big, style = TextStyle(fontSize = if (numbers) 62.sp else if (view.middle == DjView.Middle.MIXING && (view.move != null || view.simple != null)) 34.sp else 42.sp, lineHeight = if (numbers) 62.sp else 48.sp, fontWeight = FontWeight.ExtraBold, color = c.text), maxLines = 1)
            if (small != null) Text(small, style = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, color = c.dim), maxLines = 1)
        }
    }
}

@Composable
private fun Styles(on: MixStyle, c: DjColours, cards: Boolean, onStyle: (MixStyle) -> Unit, modifier: Modifier) {
    val outer = if (cards) RoundedCornerShape(14.dp) else CircleShape
    val inner = if (cards) RoundedCornerShape(10.dp) else CircleShape
    Row(modifier.height(78.dp).clip(outer).background(c.glass).border(2.dp, c.edge, outer).padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        MixStyle.entries.forEach { s ->
            val chosen = s == on
            Box(
                Modifier.width(204.dp).height(60.dp).carFocusHighlight(inner).clip(inner).let { if (chosen) it.background(c.now) else it }
                    .semantics { selected = chosen }.testTag(djStyleTag(s)).pointerInput(s) { detectTapGestures { onStyle(s) } },
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(styleName(s)), style = TextStyle(fontSize = 29.sp, fontWeight = if (chosen) FontWeight.ExtraBold else FontWeight.Normal,
                    color = if (chosen) c.onAccent else c.dim), maxLines = 1)
            }
        }
    }
}

@Composable
private fun Problem(why: DjProblem?, c: DjColours, cards: Boolean, onPush: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(if (cards) 14.dp else 40.dp)
    Column(modifier.widthIn(max = 720.dp).carFocusHighlight(shape).clip(shape).background(c.glass).border(2.dp, c.edge, shape).pointerInput(Unit) { detectTapGestures { onPush() } }
        .testTag(DJ_MIDDLE_TAG).padding(horizontal = 44.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(when (why) {
            DjProblem.NO_PERMISSION -> R.string.myplay_dj_no_permission
            DjProblem.NO_SONGS -> R.string.myplay_dj_no_songs
            DjProblem.NO_SPACE -> R.string.myplay_dj_no_space
            DjProblem.NO_SOUND -> R.string.myplay_dj_no_sound
            DjProblem.NOTHING_PLAYS, null -> R.string.myplay_dj_nothing_plays
        }), style = TextStyle(fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.ExtraBold, color = c.text), textAlign = TextAlign.Center, maxLines = 2)
        Text(stringResource(R.string.myplay_dj_push_again), Modifier.padding(top = 10.dp), style = TextStyle(fontSize = 26.sp, color = c.dim), maxLines = 1)
    }
}

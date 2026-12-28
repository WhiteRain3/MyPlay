package net.prototux.aare.ui.car.myplay

import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import net.prototux.aare.R
import net.prototux.aare.dj.DjHome
import net.prototux.aare.dj.DjPick
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.DjState

/** DJ-5: Auto DJ's place at the top of the home: the strip near a change, else the round button (its test tag, too). */
const val STOP_DJ = "stop_dj"
const val DJ_STRIP_TITLE_TAG = "dj_strip_title"
const val DJ_STRIP_LINE_TAG = "dj_strip_line"
const val DJ_STRIP_TIME_TAG = "dj_strip_time"

/** So long before a change the strip comes, and so long it stays after one. */
internal const val DJ_NEAR_S = 20
internal const val DJ_NEW_MS = 4_000L
/** An open strip closes by itself after this. */
internal const val DJ_CHOOSE_MS = 8_000L
/** A second push this soon after a song was taken is a habit, not a wish to choose again. */
internal const val DJ_TWICE_MS = 400L

/** What Auto DJ's place says: one title and one time, as while driving; the artist only when parked. */
data class DjStrip(
    val kind: Kind, val title: String = "", val artist: String? = null, val seconds: Int? = null, val progress: Float? = null,
    /** With [Kind.CHOOSING]: which of how many, and whether it was looked at yet. */
    val place: Int = 0, val of: Int = 0, val checked: Boolean = true,
    /** With [Kind.BUTTON]: the strip to show while the knob is on it. */
    val onIt: DjStrip? = null,
) {
    enum class Kind { BUTTON, COMING, ASKED, LOADING, MIXING, NEW, PAUSED, LOOKING, CHOOSING, OPEN_PAGE, NO_SONGS }

    companion object {
        /** Null: Auto DJ has no place on the home. [fresh]: the song has only just taken over; [docked]: its page has only just closed. */
        fun of(s: DjState, mode: DjHome, parked: Boolean, fresh: Boolean, docked: Boolean): DjStrip? {
            val now = s.now
            if (mode == DjHome.OFF || !s.on || now == null || s.decks != null) return null
            fun strip(kind: Kind, song: DjSong, seconds: Double? = null, progress: Float? = null) =
                DjStrip(kind, song.title, song.artist?.takeIf { parked && it.isNotBlank() }, seconds?.takeIf { !it.isNaN() }?.roundToInt()?.coerceAtLeast(0), progress)
            val next = s.next?.song
            val looking = DjStrip(Kind.LOOKING)
            if (s.waiting) return if (next == null) looking else strip(Kind.LOADING, next)
            if (!s.playing) return DjStrip(Kind.BUTTON, onIt = next?.let { strip(Kind.PAUSED, it) })
            // In steps: the car's screen is drawn again for each.
            if (s.mixing) return strip(Kind.MIXING, next ?: now.song, s.mixLeft, (s.progress * 40).roundToInt() / 40f)
            if (s.asked) return if (next == null) looking else if (!s.nextReady || s.atOnce) strip(Kind.LOADING, next) else strip(Kind.ASKED, next, s.untilOver)
            if (fresh && s.last != null) return strip(Kind.NEW, now.song)
            val left = if (!s.untilMix.isNaN()) s.untilMix else if (s.duration > 0) (s.duration - s.position).coerceAtLeast(0.0) / s.speed else null
            return when {
                next != null && (docked || mode == DjHome.ALWAYS || left != null && left <= DJ_NEAR_S) -> strip(Kind.COMING, next, left)
                docked || mode == DjHome.ALWAYS -> looking
                else -> DjStrip(Kind.BUTTON)
            }
        }
    }
}

/** What the home does with Auto DJ's place: opening it, choosing in it, and what it said last. Main thread. */
@Stable
internal class DjHomeHold(private val dj: DjControls) {
    /** One of the songs offered; [checked]: its beats are known. */
    data class Choice(val song: DjSong, val checked: Boolean)

    /** The strip is open: the knob chooses in it. */
    var choosing by mutableStateOf(false)
        private set
    /** Auto DJ's page has only just closed into the strip. */
    var docked by mutableStateOf(false)
    /** The turn last seen here; another one is a new song. */
    var seen by mutableStateOf(dj.state.value.now?.number)
    /** The song chosen, by its id; [PAGE]: Auto DJ's page; null: the first song. */
    private var on by mutableStateOf<String?>(null)
    /** During a mix: what goes well after it. */
    private var after by mutableStateOf<List<DjPick>>(emptyList())
    private var takenAt = Long.MIN_VALUE / 2

    private fun songs(s: DjState): List<Choice> = when {
        s.mixing -> after.filter { it.song != s.now?.song && it.song != s.next?.song }.take(MOST).map { Choice(it.song, it.match != DjPick.Match.UNKNOWN) }
        s.upNext.isNotEmpty() -> s.upNext.take(MOST).map { Choice(it.song, it.move != null) }
        // The others are still being thought about.
        else -> listOfNotNull(s.next?.let { Choice(it.song, true) })
    }

    /** 0: the page; from 1: the songs. */
    private fun place(l: List<Choice>): Int = if (on == PAGE) 0 else 1 + l.indexOfFirst { it.song.id == on }.coerceAtLeast(0)

    fun view(s: DjState): DjStrip {
        val l = songs(s)
        val i = place(l)
        if (i == 0) return DjStrip(DjStrip.Kind.OPEN_PAGE)
        val c = l.getOrNull(i - 1) ?: return DjStrip(DjStrip.Kind.NO_SONGS)
        return DjStrip(DjStrip.Kind.CHOOSING, c.song.title, place = i, of = l.size, checked = c.checked)
    }

    /** False when it is only the second half of a double push. */
    fun open(): Boolean {
        if (SystemClock.uptimeMillis() - takenAt < DJ_TWICE_MS) return false
        on = null
        choosing = true
        ask()
        return true
    }

    /** Asks what goes after a mix, when one runs. */
    fun ask() { if (dj.state.value.mixing) { after = emptyList(); dj.browseNext("") { after = it } } }

    fun close() { choosing = false }

    fun turn(step: Int) {
        val l = songs(dj.state.value)
        val to = (place(l) + step).coerceIn(0, maxOf(1, l.size))
        on = if (to == 0) PAGE else l.getOrNull(to - 1)?.song?.id
    }

    /** Takes what shows. True: that is Auto DJ's page. */
    fun take(): Boolean {
        val s = dj.state.value
        val l = songs(s)
        val i = place(l)
        if (i == 0) { close(); return true }
        val song = l.getOrNull(i - 1)?.song ?: return false
        if (!s.mixing && s.upNext.any { it.song.id == song.id }) dj.choose(song.id) else if (song != s.next?.song) dj.playNext(song)
        takenAt = SystemClock.uptimeMillis()
        close()
        return false
    }

    /** Not that one after this song; the one after it in the list shows. */
    fun not() {
        val s = dj.state.value
        val l = songs(s)
        val i = place(l)
        if (s.mixing || i == 0 || s.upNext.none { it.song.id == l[i - 1].song.id }) return
        val id = l[i - 1].song.id
        on = (l.getOrNull(i) ?: l.getOrNull(i - 2))?.song?.id
        dj.notThis(id)
    }

    private companion object {
        const val PAGE = "page"
        const val MOST = 5
    }
}

/** How a look draws Auto DJ's place. */
data class DjStripLook(
    val height: Dp, val corner: Dp, val button: Dp, val buttonCorner: Dp,
    val back: Color, val edge: Color, val edged: Boolean, val text: Color, val dim: Color, val track: Color, val now: Color, val next: Color, val onNow: Color,
)

/**
 * The strip, at most [room] wide, or the button at its right end; one grows into the other. [tap]: on the arrows -1 and 1
 * while it is open, else 0. [on]: what the car's knob needs, on the shape itself.
 */
@Composable
internal fun DjStripFace(v: DjStrip, room: Dp, look: DjStripLook, tap: (Int) -> Unit, on: Modifier, modifier: Modifier) {
    val small = v.kind == DjStrip.Kind.BUTTON
    val open = v.kind == DjStrip.Kind.CHOOSING || v.kind == DjStrip.Kind.OPEN_PAGE || v.kind == DjStrip.Kind.NO_SONGS
    val width by animateDpAsState(if (small) look.button else room, tween(GROW_MS), label = "dj strip")
    val height by animateDpAsState(if (small) look.button else look.height, tween(GROW_MS), label = "dj strip height")
    val corner by animateDpAsState(if (small) look.buttonCorner else look.corner, tween(GROW_MS), label = "dj strip corner")
    val shape = RoundedCornerShape(corner)
    val tapped by rememberUpdatedState(tap)
    val arrows by rememberUpdatedState(open)
    Box(
        modifier.width(width).height(height).then(on).clip(shape).background(if (open) look.now else look.back)
            .let { if (small || look.edged && !open) it.border(if (small) 2.dp else 1.5.dp, look.edge, shape) else it }
            .pointerInput(Unit) { detectTapGestures { p -> tapped(if (!arrows) 0 else if (p.x < size.width * 0.2f) -1 else if (p.x > size.width * 0.8f) 1 else 0) } },
        contentAlignment = Alignment.CenterEnd,
    ) {
        // The words stand still at the right end while it grows, and are not fitted again for every width.
        Crossfade(small, animationSpec = tween(GROW_MS), label = "dj strip face") { button ->
            if (button) Box(Modifier.size(look.button), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, stringResource(R.string.myplay_dj), Modifier.size(42.dp), tint = look.text)
            } else Box(Modifier.wrapContentWidth(Alignment.End, unbounded = true).width(room).height(look.height)) {
                val shown = remember { arrayOf(v) }
                if (!small) shown[0] = v
                Words(shown[0], room, look)
            }
        }
    }
}

private const val GROW_MS = 300
/** Narrower than this it is a title and a time. */
private val DJ_LINE_MIN = 360.dp

@Composable
private fun Words(v: DjStrip, room: Dp, look: DjStripLook) {
    val open = v.kind == DjStrip.Kind.CHOOSING || v.kind == DjStrip.Kind.OPEN_PAGE || v.kind == DjStrip.Kind.NO_SONGS
    val text = if (open) look.onNow else look.text
    val dim = if (open) look.onNow else look.dim
    val lead = when (v.kind) {
        DjStrip.Kind.COMING, DjStrip.Kind.ASKED, DjStrip.Kind.LOADING, DjStrip.Kind.PAUSED -> stringResource(R.string.myplay_dj_home_next)
        DjStrip.Kind.MIXING -> stringResource(R.string.myplay_dj_home_mixing)
        DjStrip.Kind.NEW -> stringResource(R.string.myplay_dj_home_now)
        else -> null
    }
    val title = when (v.kind) {
        DjStrip.Kind.LOOKING -> stringResource(R.string.myplay_dj_home_looking)
        DjStrip.Kind.NO_SONGS -> stringResource(R.string.myplay_dj_looking)
        DjStrip.Kind.OPEN_PAGE -> stringResource(R.string.myplay_dj_home_open)
        else -> v.title
    }
    val line = if (room < DJ_LINE_MIN) null else when (v.kind) {
        DjStrip.Kind.ASKED -> stringResource(R.string.myplay_dj_home_again)
        DjStrip.Kind.LOADING -> stringResource(R.string.myplay_dj_home_ready)
        DjStrip.Kind.PAUSED -> stringResource(R.string.myplay_dj_paused)
        DjStrip.Kind.OPEN_PAGE -> stringResource(R.string.myplay_dj_home_turn)
        DjStrip.Kind.CHOOSING -> stringResource(R.string.myplay_dj_home_place, v.place, v.of,
            stringResource(if (v.checked) R.string.myplay_dj_home_push else R.string.myplay_dj_not_checked))
        DjStrip.Kind.COMING, DjStrip.Kind.NEW -> v.artist
        else -> null
    }
    val strong = v.kind == DjStrip.Kind.ASKED || v.kind == DjStrip.Kind.LOADING
    Box(Modifier.width(room).height(look.height).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (open) Icon(Icons.Rounded.ChevronLeft, null, Modifier.size(32.dp), tint = look.onNow)
            else Box(Modifier.width(5.dp).height(look.height - 24.dp).clip(RoundedCornerShape(3.dp)).background(if (v.kind == DjStrip.Kind.NEW) look.now else look.next))
            Column(Modifier.weight(1f).padding(bottom = if (v.progress != null) 8.dp else 0.dp)) {
                val all = buildAnnotatedString {
                    if (lead != null) { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = dim)) { append(lead) }; append(" ") }
                    append(title)
                }
                BoxWithConstraints {
                    val measurer = rememberTextMeasurer()
                    val most = constraints.maxWidth
                    val size = remember(all.text, most) { SIZES.firstOrNull { measurer.measure(all, style(it, text), maxLines = 1, softWrap = false).size.width <= most } ?: SIZES.last() }
                    Text(all, Modifier.testTag(DJ_STRIP_TITLE_TAG), style = style(size, text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (line != null) Text(line, Modifier.testTag(DJ_STRIP_LINE_TAG), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontSize = 20.sp, lineHeight = 24.sp, fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium, color = if (strong) look.next else dim))
            }
            if (open) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(32.dp), tint = look.onNow)
            else v.seconds?.let {
                Text(DjView.clock(it), Modifier.testTag(DJ_STRIP_TIME_TAG), maxLines = 1, softWrap = false,
                    style = TextStyle(fontSize = 38.sp, fontWeight = FontWeight.ExtraBold, color = text, fontFeatureSettings = "tnum"))
            }
        }
        v.progress?.let { p ->
            Box(Modifier.align(Alignment.BottomStart).padding(start = 17.dp, bottom = 9.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(look.track)) {
                Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(look.next))
            }
        }
    }
}

private val SIZES = listOf(26, 24, 22, 20)
private fun style(size: Int, colour: Color) = TextStyle(fontSize = size.sp, lineHeight = 31.sp, fontWeight = FontWeight.ExtraBold, color = colour)

package net.prototux.aare.ui.car.myplay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.prototux.aare.R
import net.prototux.aare.dj.DjState
import net.prototux.aare.dj.Keys
import net.prototux.aare.dj.Move
import net.prototux.aare.dj.Thumbed
import net.prototux.aare.dj.UpNext
import net.prototux.aare.ui.car.ScreenKeyHandler
import net.prototux.aare.ui.car.carFocusHighlight

const val DJ_NEXT_TAG = "auto_dj_next_up"
const val DJ_THUMB_TAG = "auto_dj_thumb"
const val DJ_NEW_TAG = "auto_dj_new"
const val DJ_ALL_TAG = "auto_dj_all_songs"
fun djNextTag(i: Int) = "auto_dj_next_$i"

/** In Next up, never more songs than this: it is read while driving. */
internal const val NEXT_ROWS = 5

private val LIKED = Color(0xFF35C48D)
private val DISLIKED = Color(0xFFFF7A6A)

/**
 * The songs that could come next: a turn chooses, a push takes it, pad down is "not this one", Back or pad left leaves.
 * While [parked], one more row leads to all songs, with the letter ring.
 */
@Composable
internal fun NextUpLayer(skin: MyPlaySkin, s: DjState, dj: DjControls, active: Boolean, parked: Boolean, refocus: () -> Unit, onDone: () -> Unit, modifier: Modifier) {
    // Until the others are found there is the one planned.
    val songs = s.upNext.ifEmpty { listOfNotNull(s.next?.let { UpNext(it.song, null, -1, s.move, planned = true) }) }.take(NEXT_ROWS)
    /** The song the ring is on, so that it stays there when the list changes. */
    var on by remember { mutableStateOf<String?>(null) }
    var at by remember { mutableIntStateOf(0) }
    var all by remember { mutableStateOf(false) }
    val canAll = parked && skin.letterRing != null
    LaunchedEffect(parked) { if (!parked) all = false }
    val last = songs.size - 1 + if (canAll) 1 else 0
    // Read anew each time: two turns may come before the screen is drawn again.
    fun ring() = (songs.indexOfFirst { it.song.id == on }.takeIf { it >= 0 } ?: at).coerceIn(0, maxOf(0, last))
    val i = ring()
    fun move(by: Int) { at = (ring() + by).coerceIn(0, maxOf(0, last)); on = songs.getOrNull(at)?.song?.id }
    fun take(k: Int) { if (k < songs.size) { dj.choose(songs[k].song.id); onDone() } else if (canAll) all = true }
    if (all) {
        PickLayer(skin, stringResource(R.string.myplay_dj_next_up), skin.djColours().next, skin.djColours(), active, refocus, sureFirst = false, dj::browseNext, { dj.playNext(it) ; onDone() }) { all = false }
        return
    }
    ScreenKeyHandler("dj next up", enabled = active, onBack = onDone) { k, shift ->
        when (k) {
            Key.Tab -> move(if (shift) -1 else 1)
            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> take(ring())
            Key.DirectionDown -> songs.getOrNull(ring())?.let { at = ring(); on = null; dj.notThis(it.song.id) }
            Key.DirectionLeft -> onDone()
            // A thumb up is not for a list, and there is nothing further right.
            Key.DirectionUp, Key.DirectionRight -> Unit
            else -> return@ScreenKeyHandler false
        }
        true
    }
    val c = skin.djColours()
    Box(modifier.testTag(DJ_NEXT_TAG)) { skin.DjScaled { NextUpFace(songs, i, s.move, canAll, c, skin.djCards, LocalSkinTokens.current.background, ::take) } }
}

@Composable
private fun NextUpFace(songs: List<UpNext>, on: Int, planned: Move?, all: Boolean, c: DjColours, cards: Boolean, back: Color, onTap: (Int) -> Unit) {
    // Clear of the turn and the speed: right of them on ORBIT, under them on DECK.
    val left = if (cards) 150.dp else 440.dp
    val right = if (cards) 150.dp else 40.dp
    val rows = songs.size + if (all) 1 else 0
    val step = if (cards) (if (all) 78 else 94) else (if (all) 100 else 120)
    Box(Modifier.fillMaxSize()) {
        if (cards) Box(Modifier.padding(top = 244.dp).fillMaxSize().background(back)) else Box(Modifier.padding(start = 420.dp).fillMaxSize().background(back))
        Row(Modifier.align(Alignment.TopStart).padding(start = if (cards) 500.dp else left, end = if (cards) 190.dp else right, top = if (cards) 176.dp else 34.dp).fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.myplay_dj_next_up), Modifier.weight(1f), style = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.ExtraBold, color = c.text), maxLines = 1)
            Icon(Icons.Rounded.ThumbDown, null, Modifier.padding(end = 12.dp).size(28.dp), tint = c.dim)
            Text(stringResource(R.string.myplay_dj_not_this), style = TextStyle(fontSize = 26.sp, color = c.dim), maxLines = 1)
        }
        if (songs.isEmpty()) Text(stringResource(R.string.myplay_dj_looking), Modifier.align(Alignment.Center).offset(x = if (cards) 0.dp else 200.dp, y = 60.dp), style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = c.dim), maxLines = 1)
        val shape = if (cards) RoundedCornerShape(14.dp) else CircleShape
        for (k in 0 until rows) {
            val chosen = k == on
            val main = if (chosen) c.onAccent else c.text
            val dim = if (chosen) c.onAccent else c.dim
            Row(
                Modifier.align(Alignment.TopStart).padding(start = left, end = right).offset(y = ((if (cards) 246 else 100) + k * step).dp).fillMaxWidth().height((step - if (cards) 10 else 18).dp)
                    .carFocusHighlight(shape).clip(shape).background(if (chosen) c.now else c.glass).border(2.dp, if (chosen) c.now else c.edge, shape)
                    .semantics { selected = chosen }.testTag(if (k < songs.size) djNextTag(k) else DJ_ALL_TAG).pointerInput(k, songs) { detectTapGestures { onTap(k) } }.padding(horizontal = 36.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val s = songs.getOrNull(k)
                Text(s?.song?.title ?: stringResource(R.string.myplay_dj_all_songs), Modifier.weight(1f), style = TextStyle(fontSize = 35.sp, fontWeight = FontWeight.ExtraBold, color = main), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s == null) return@Row
                if (s.planned) Text(stringResource(R.string.myplay_dj_planned), Modifier.padding(start = 16.dp), style = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = if (chosen) c.onAccent else c.next), maxLines = 1)
                val move = if (s.planned) planned ?: s.move else s.move
                val how = listOfNotNull(stringResource(if (move == null) R.string.myplay_dj_not_checked else if (move == Move.FADE) R.string.myplay_dj_simple else moveName(move)), Keys.camelot(s.key)).joinToString(" · ")
                Text(how, Modifier.padding(start = 18.dp), style = TextStyle(fontSize = 28.sp, color = dim), maxLines = 1)
            }
        }
    }
}

/** A thumb has been taken: what for, for a moment. */
@Composable
internal fun BoxScope.ThumbNote(t: Thumbed, c: DjColours, cards: Boolean) {
    val colour = if (t.undone) c.dim else if (t.up) LIKED else DISLIKED
    val shape = if (cards) RoundedCornerShape(14.dp) else CircleShape
    val what = when {
        t.undone -> stringResource(R.string.myplay_dj_taken_back)
        t.bad -> stringResource(R.string.myplay_dj_bad_mix)
        t.move == null -> stringResource(if (t.up) R.string.myplay_dj_song_more else R.string.myplay_dj_song_less)
        else -> stringResource(if (t.up) R.string.myplay_dj_mix_noted else R.string.myplay_dj_mix_less, stringResource(if (t.simple || t.move == Move.FADE) R.string.myplay_dj_simple else moveName(t.move)))
    }
    Row(
        Modifier.align(Alignment.BottomCenter).offset(x = 15.dp).padding(bottom = if (cards) 34.dp else 50.dp).height(90.dp).clip(shape).background(c.glass.copy(alpha = 1f)).border(3.dp, colour, shape).testTag(DJ_THUMB_TAG).padding(horizontal = 38.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Icon(if (t.up) Icons.Rounded.ThumbUp else Icons.Rounded.ThumbDown, null, Modifier.size(38.dp), tint = colour)
        Text(what, style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = c.text), maxLines = 1)
    }
}

/** Beside NOW: this song plays for the first time, and what the pad would do about it. */
@Composable
internal fun NewChip(c: DjColours) {
    Row(Modifier.padding(start = 12.dp).height(28.dp).testTag(DJ_NEW_TAG), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.fillMaxHeight().clip(CircleShape).background(c.next).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.myplay_dj_new), style = TextStyle(fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Black, color = c.onAccent), maxLines = 1)
        }
        Icon(Icons.Rounded.ThumbUp, null, Modifier.size(24.dp), tint = c.dim)
        Icon(Icons.Rounded.ThumbDown, null, Modifier.size(24.dp), tint = c.dim)
    }
}

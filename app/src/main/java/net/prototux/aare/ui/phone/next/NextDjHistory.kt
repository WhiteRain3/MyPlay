package net.prototux.aare.ui.phone.next

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.dj.DjHistory
import net.prototux.aare.dj.DjMix
import net.prototux.aare.dj.DjPreview
import net.prototux.aare.dj.DjPreviewState
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.DjSource
import net.prototux.aare.dj.Move
import net.prototux.aare.dj.PhoneSongs
import net.prototux.aare.dj.djSource

/** Where the DJ pages read storage: the IO threads, or at once in screenshots. */
internal val LocalDjIo = androidx.compose.runtime.staticCompositionLocalOf<kotlinx.coroutines.CoroutineDispatcher> { Dispatchers.IO }

internal fun djMoveRes(m: Move): Int = when (m) {
    Move.BASS_SWAP -> R.string.next_dj_move_bass_swap_label
    Move.FILTER -> R.string.next_dj_move_filter_label
    Move.LONG -> R.string.next_dj_move_long_label
    Move.ECHO_OUT -> R.string.next_dj_move_echo_label
    Move.CUT -> R.string.next_dj_move_cut_label
    Move.DROP -> R.string.next_dj_move_drop_label
    Move.FADE -> R.string.next_dj_move_fade_label
}

/** "Bass swap · 16 bars", "Quick cut · 2 beats", "Fade": beats under a bar as beats, else as bars. Pure but for the words. */
internal fun djMoveLine(ctx: Context, move: Move, beats: Int): String {
    val name = ctx.getString(djMoveRes(move))
    if (move == Move.FADE || beats <= 0) return name
    val r = ctx.resources
    val length = if (beats >= 4 && beats % 4 == 0) r.getQuantityString(R.plurals.next_dj_bars_help, beats / 4, beats / 4)
        else r.getQuantityString(R.plurals.next_dj_beats_help, beats, beats)
    return "$name · $length"
}

/** The songs the history's ids may name: all the phone's music and the picked folders. Off the main thread. */
internal fun djSongsById(ctx: Context): Map<String, DjSong> {
    val phone = PhoneSongs(ctx.applicationContext)
    val sources = listOf(DjSource.ALL, Settings(ctx).djSource).distinct()
    return sources.flatMap { runCatching { phone.songs(it) }.getOrDefault(emptyList()) }.associateBy { it.id }
}

/** Which calendar day [time] falls on, here. */
private fun dayOf(time: Long): Int = java.util.Calendar.getInstance().run { timeInMillis = time; get(java.util.Calendar.YEAR) * 400 + get(java.util.Calendar.DAY_OF_YEAR) }

/** Days for the history: "Today", "Yesterday", or the date. [now] for tests. */
internal fun djDay(ctx: Context, time: Long, now: Long = System.currentTimeMillis()): String = when {
    dayOf(time) == dayOf(now) -> ctx.getString(R.string.next_dj_today_label)
    dayOf(time) == dayOf(now - DateUtils.DAY_IN_MILLIS) -> ctx.getString(R.string.next_dj_yesterday_label)
    else -> DateUtils.formatDateTime(ctx, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL)
}

/**
 * The card for hearing one mix on the phone: getting the songs ready, playing (with how far and Stop),
 * or why it can't. Nothing while off.
 */
@Composable
internal fun DjPreviewCard(s: DjPreviewState, names: (String?) -> String, stop: () -> Unit) {
    if (s.what == DjPreviewState.What.OFF) return
    val ctx = LocalContext.current
    NextCard(Modifier.testTag("dj-preview"), warn = s.what == DjPreviewState.What.FAILED || s.what == DjPreviewState.What.BUSY) {
        val label = when (s.what) {
            DjPreviewState.What.PREPARING -> stringResource(R.string.next_dj_preview_preparing_label)
            DjPreviewState.What.PLAYING -> stringResource(R.string.next_dj_preview_playing_label)
            DjPreviewState.What.BUSY -> stringResource(R.string.next_dj_preview_busy_label)
            else -> stringResource(R.string.next_dj_preview_failed_label)
        }
        val help = when (s.what) {
            DjPreviewState.What.BUSY -> stringResource(R.string.next_dj_preview_busy_help)
            DjPreviewState.What.FAILED -> stringResource(R.string.next_dj_preview_failed_help)
            DjPreviewState.What.PREPARING -> "${names(s.from)} → ${names(s.to)} · " + stringResource(R.string.next_dj_preview_wait_help)
            else -> listOfNotNull("${names(s.from)} → ${names(s.to)}", s.move?.let { djMoveLine(ctx, it, s.beats) }).joinToString(" · ")
        }
        NextRow(label, icon = Icons.Outlined.Headphones, disc = if (s.what == DjPreviewState.What.PLAYING) DiscTone.PLAIN else DiscTone.WARN,
            note = RowNote.Help(help)) {
            if (s.what == DjPreviewState.What.PREPARING || s.what == DjPreviewState.What.PLAYING) {
                NextButton(stringResource(R.string.next_dj_stop_button_label), stop, kind = ButtonKind.GHOST, small = true)
            } else NextButton(stringResource(R.string.next_dj_ok_button_label), stop, kind = ButtonKind.GHOST, small = true)
        }
        if (s.what == DjPreviewState.What.PLAYING) {
            Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp).height(6.dp).clip(RoundedCornerShape(3.dp))
                .background(NextColors.Track)) {
                Box(Modifier.fillMaxWidth(s.progress.toFloat().coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(NextColors.Ok))
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}

/**
 * Apps › DJ › Mix history (DJ-APP stage 5): what played into what, and how, newest first, with a thumb
 * up or down for each change (it shapes later choices, on this phone only), hearing one again on the
 * phone, and clearing it all. [history], [songs], [preview], [play] and [stop] are only replaced in tests.
 */
@Composable
fun NextDjHistoryPage(
    history: (Context) -> DjHistory = { DjHistory.of(it) },
    songs: (Context) -> Map<String, DjSong> = ::djSongsById,
    preview: StateFlow<DjPreviewState> = DjPreview.state,
    play: (Context, DjSong, DjSong) -> Unit = DjPreview::play,
    stop: () -> Unit = DjPreview::stop,
) {
    val ctx = LocalContext.current
    val io = LocalDjIo.current
    val scope = rememberCoroutineScope()
    var again by remember { mutableIntStateOf(0) }
    val mixes by produceState<List<DjMix>?>(null, again) {
        value = withContext(io) { runCatching { history(ctx).recent(200) }.getOrDefault(emptyList()) }
    }
    val byId by produceState<Map<String, DjSong>>(emptyMap()) { value = withContext(io) { songs(ctx) } }
    val heard by preview.collectAsState()
    var clearing by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { stop() } }
    val gone = stringResource(R.string.next_dj_song_gone_label)
    fun name(id: String?) = id?.let { byId[it]?.title } ?: gone

    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-apps/dj/history"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
    ) {
        item { DjPreviewCard(heard, ::name, stop) }
        val l = mixes
        when {
            l == null -> item { NextNote(stringResource(R.string.next_dj_songs_loading_help)) }
            l.isEmpty() -> item { NextEmpty(stringResource(R.string.next_dj_history_empty_help)) }
            else -> {
                l.groupBy { djDay(ctx, it.time) }.forEach { (day, dayMixes) ->
                    item(key = "day-$day") { NextSection(day, first = l.first() == dayMixes.first()) }
                    item(key = "card-$day") {
                        NextCard {
                            dayMixes.forEachIndexed { i, m ->
                                if (i > 0) NextDivider()
                                val a = byId[m.from]
                                val b = byId[m.to]
                                DjMixRow(m, name(m.from), name(m.to), canHear = a != null && b != null,
                                    hear = { if (a != null && b != null) play(ctx, a, b) },
                                    rate = { r -> scope.launch(io) { runCatching { history(ctx).rate(m.id, r) } }.invokeOnCompletion { again++ } })
                            }
                        }
                    }
                }
                item {
                    NextNote(stringResource(R.string.next_dj_thumbs_help))
                    Spacer(Modifier.height(12.dp))
                    NextButton(stringResource(R.string.next_dj_clear_history_label), { clearing = true }, kind = ButtonKind.DANGER)
                }
            }
        }
    }
    if (clearing) NextConfirm(
        stringResource(R.string.next_dj_clear_history_label), stringResource(R.string.next_dj_clear_history_help),
        stringResource(R.string.next_dj_clear_button_label),
        onConfirm = { clearing = false; scope.launch(io) { runCatching { history(ctx).clear() } }.invokeOnCompletion { again++ } },
        onDismiss = { clearing = false }, danger = true,
    )
}

@Composable
private fun DjMixRow(m: DjMix, from: String, to: String, canHear: Boolean, hear: () -> Unit, rate: (DjMix.Rating) -> Unit) {
    val ctx = LocalContext.current
    val time = DateUtils.formatDateTime(ctx, m.time, DateUtils.FORMAT_SHOW_TIME)
    val up = m.rating == DjMix.Rating.UP
    val down = m.rating == DjMix.Rating.DOWN
    val bad = m.rating == DjMix.Rating.BAD_MIX
    val upWord = stringResource(R.string.next_dj_thumb_up_label)
    val downWord = stringResource(R.string.next_dj_thumb_down_label)
    val badWord = stringResource(R.string.next_dj_bad_mix_label)
    // Badly made says so in words too, not by colour alone; the songs keep their own thumbs.
    NextRow("$from → $to", note = RowNote.Help("$time · ${djMoveLine(ctx, m.move, m.beats)}"),
        tag = if (bad) ({ NextTag(badWord, TagKind.WARN, Icons.Outlined.ReportProblem) }) else null,
        onClick = if (canHear) hear else null,
        lead = { Box(Modifier.size(NextSpace.IconDisc), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Icon(Icons.Outlined.GraphicEq, null, tint = NextColors.Text2)
        } }) {
        // The three side by side, without the row's wide gaps, so the songs' names keep their room.
        Row {
            IconButton({ rate(if (up) DjMix.Rating.NONE else DjMix.Rating.UP) }, Modifier.testTag("dj-up-${m.id}")) {
                Icon(if (up) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp, upWord, tint = if (up) NextColors.Ok else NextColors.Text3)
            }
            IconButton({ rate(if (down) DjMix.Rating.NONE else DjMix.Rating.DOWN) }, Modifier.testTag("dj-down-${m.id}")) {
                Icon(if (down) Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown, downWord, tint = if (down) NextColors.Warn else NextColors.Text3)
            }
            IconButton({ rate(if (bad) DjMix.Rating.NONE else DjMix.Rating.BAD_MIX) }, Modifier.testTag("dj-bad-${m.id}")) {
                Icon(if (bad) Icons.Rounded.ReportProblem else Icons.Outlined.ReportProblem, badWord, tint = if (bad) NextColors.Warn else NextColors.Text3)
            }
        }
    }
}

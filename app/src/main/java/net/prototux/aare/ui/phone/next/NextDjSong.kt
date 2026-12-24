package net.prototux.aare.ui.phone.next

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.QueuePlayNext
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.ThumbsUpDown
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.prototux.aare.R
import net.prototux.aare.dj.CantMix
import net.prototux.aare.dj.DjEntry
import net.prototux.aare.dj.DjFixes
import net.prototux.aare.dj.DjHistory
import net.prototux.aare.dj.DjLibrary
import net.prototux.aare.dj.DjSongFix
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.DjPreview
import net.prototux.aare.dj.DjPreviewState
import net.prototux.aare.dj.Keys
import net.prototux.aare.dj.Part
import net.prototux.aare.dj.SongAnalysis

/** The song Your songs last opened. Only in memory: after the app was closed the page asks for one again. */
internal object DjPicked { @Volatile var entry: DjEntry? = null }

/** Where one part of a song lies, in seconds, for drawing. */
internal data class DjSpan(val kind: Part.Kind, val from: Double, val to: Double)

/** The song's parts in seconds, in order. Empty without a grid or before the parts were found. Pure. */
internal fun djSpans(a: SongAnalysis): List<DjSpan> {
    val g = a.grid ?: return emptyList()
    return a.parts.map { DjSpan(it.kind, g.timeAt(it.beat), g.timeAt(it.end)) }.filter { it.to > it.from }
}

/** Places to mix at: where each part starts, else the found cues; in seconds, in order. Pure. */
internal fun djPoints(a: SongAnalysis, spans: List<DjSpan> = djSpans(a)): List<Pair<Double, Part.Kind?>> =
    if (spans.isNotEmpty()) spans.map { it.from to it.kind }.distinctBy { it.first }
    else a.cues.map { it.time to null }.distinctBy { it.first }.sortedBy { it.first }

/** "5:48". Pure. */
internal fun djClock(seconds: Double): String {
    val s = Math.round(seconds.coerceAtLeast(0.0)).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

/** The tempo the finder heard before any fix, from what is shown now (which has the fix in it). Pure. */
internal fun djFoundBpm(shown: Double, factor: Double): Double = shown / factor

internal fun djPartColor(k: Part.Kind): Color = when (k) {
    Part.Kind.INTRO, Part.Kind.OUTRO -> Color(0xFF6B7A90)
    Part.Kind.VERSE -> Color(0xFF7FA7D9)
    Part.Kind.PEAK -> Color(0xFFE0B35A)
    Part.Kind.BREAK -> Color(0xFF9C8CD9)
    Part.Kind.BUILD -> Color(0xFF5FC9B8)
}

private fun partName(k: Part.Kind): Int = when (k) {
    Part.Kind.INTRO -> R.string.next_dj_part_intro_label
    Part.Kind.VERSE -> R.string.next_dj_part_verse_label
    Part.Kind.PEAK -> R.string.next_dj_part_peak_label
    Part.Kind.BREAK -> R.string.next_dj_part_break_label
    Part.Kind.BUILD -> R.string.next_dj_part_build_label
    Part.Kind.OUTRO -> R.string.next_dj_part_outro_label
}

/**
 * Apps › DJ › one song (DJ-APP stage 2): its picture with its parts and where somebody seems to sing,
 * tempo, key, energy and loudness, and the owner's fixes: the tempo halved or doubled, where it mixes in and out, and how often it plays. The
 * analysis and fixes are read and written off the main thread; [analysis], [readFix] and [writeFix] are
 * only replaced in tests.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NextDjSongPage(
    entry: DjEntry? = DjPicked.entry,
    analysis: (Context, String) -> SongAnalysis? = DjLibrary::analysis,
    readFix: (Context, String) -> DjSongFix = { c, id -> DjFixes.of(c).get(id) },
    writeFix: (Context, String, DjSongFix) -> Unit = { c, id, f -> DjFixes.of(c).put(id, f) },
    others: (Context) -> List<DjEntry> = { c -> DjLibrary.songs(c).filter { it.status == DjEntry.Status.READY } },
    preview: kotlinx.coroutines.flow.StateFlow<DjPreviewState> = DjPreview.state,
    hear: (Context, DjSong, DjSong) -> Unit = DjPreview::play,
    stopHearing: () -> Unit = DjPreview::stop,
    rated: (Context, String) -> net.prototux.aare.dj.DjMix.Rating = { c, i -> DjHistory.of(c).ratedSongs()[i] ?: net.prototux.aare.dj.DjMix.Rating.NONE },
    rate: (Context, DjSong, net.prototux.aare.dj.DjMix.Rating) -> Unit = { c, s, r -> DjHistory.of(c).rateSong(s, r) },
    dj: kotlinx.coroutines.flow.StateFlow<net.prototux.aare.dj.DjState> = net.prototux.aare.dj.Dj.state,
    playNext: (DjSong) -> Boolean = net.prototux.aare.dj.Dj::playNext,
) {
    val djNow by dj.collectAsState()
    val ctx = LocalContext.current
    val io = LocalDjIo.current
    val scope = rememberCoroutineScope()
    var changed by remember { mutableIntStateOf(0) }
    val id = entry?.song?.id
    val a by produceState<SongAnalysis?>(null, id, changed) {
        value = id?.let { withContext(io) { runCatching { analysis(ctx, it) }.getOrNull() } }
    }
    val fix by produceState<DjSongFix?>(null, id, changed) {
        value = id?.let { withContext(io) { runCatching { readFix(ctx, it) }.getOrDefault(DjSongFix()) } }
    }
    val heard by preview.collectAsState()
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { stopHearing() } }
    val nexts by produceState<List<DjEntry>>(emptyList(), id) {
        value = if (id == null) emptyList() else withContext(io) { runCatching { others(ctx).filter { it.song.id != id } }.getOrDefault(emptyList()) }
    }
    var thumbAgain by remember { mutableIntStateOf(0) }
    val thumb by produceState(net.prototux.aare.dj.DjMix.Rating.NONE, id, thumbAgain) {
        value = id?.let { withContext(io) { runCatching { rated(ctx, it) }.getOrNull() } } ?: net.prototux.aare.dj.DjMix.Rating.NONE
    }
    fun save(f: DjSongFix) {
        val i = id ?: return
        scope.launch(io) { runCatching { writeFix(ctx, i, f) } }.invokeOnCompletion { changed++ }
    }

    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-apps/dj/song"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
    ) {
        if (entry == null) {
            item { NextEmpty(stringResource(R.string.next_dj_song_pick_help)) }
            return@LazyColumn
        }
        item {
            Text(entry.song.title, style = NextType.Hero, color = NextColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp))
            val sub = listOfNotNull(entry.song.artist?.takeIf { it.isNotBlank() }, djClock(a?.duration ?: entry.song.seconds)).joinToString(" · ")
            Text(sub, style = NextType.Value, color = NextColors.Text2, modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 12.dp))
        }
        item {
            val names = nexts.associate { it.song.id to it.song.title } + (entry.song.id to entry.song.title)
            val gone = stringResource(R.string.next_dj_song_gone_label)
            DjPreviewCard(heard, { i -> i?.let { names[it] } ?: gone }, stopHearing)
        }
        if (entry.status == DjEntry.Status.CANT_MIX) {
            item {
                NextCard { NextRow(stringResource(djReasonRes(entry.why ?: CantMix.UNKNOWN)), disc = DiscTone.WARN) }
            }
            return@LazyColumn
        }
        val an = a
        item {
            NextCard(Modifier.testTag("dj-wave")) {
                if (an != null && an.wave.isNotEmpty()) {
                    val spans = djSpans(an)
                    val sung = an.sung()
                    val words = stringResource(R.string.next_dj_wave_help)
                    Wave(an, spans, sung, listOfNotNull(fix?.mixIn, fix?.mixOut), Modifier.semantics { contentDescription = words })
                    FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        spans.map { it.kind }.distinct().sortedBy { it.ordinal }.forEach { k ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(djPartColor(k)))
                                Text(stringResource(partName(k)), style = NextType.Help, color = NextColors.Text2)
                            }
                        }
                        if (sung.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.width(14.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(NextColors.Text2))
                            Text(stringResource(R.string.next_dj_sung_label), style = NextType.Help, color = NextColors.Text2)
                        }
                    }
                    if (spans.isEmpty()) NextNote(stringResource(R.string.next_dj_parts_later_help))
                } else {
                    NextRow(stringResource(if (a == null && entry.status == DjEntry.Status.READY) R.string.next_dj_songs_loading_help else R.string.next_dj_not_checked_help))
                }
            }
            Spacer(Modifier.height(12.dp))
            val facts = entry.facts
            val bpm = an?.grid?.takeIf { an.sure }?.bpm ?: facts?.bpm?.takeIf { facts.sure }
            val key = an?.key ?: facts?.key ?: -1
            val energy = an?.energy ?: facts?.energy
            val lufs = an?.loudness ?: facts?.loudness
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile(bpm?.let { Math.round(it).toString() } ?: "–", stringResource(R.string.next_dj_tile_bpm_label), Modifier.weight(1f))
                Tile(Keys.camelot(key) ?: "–", Keys.name(key) ?: stringResource(R.string.next_dj_tile_key_label), Modifier.weight(1f))
                Tile(energy?.takeIf { it in 1..10 }?.toString() ?: "–", stringResource(R.string.next_dj_tile_energy_label), Modifier.weight(1f))
                Tile(lufs?.let { Math.round(it).toString().replace('-', '−') } ?: "–", stringResource(R.string.next_dj_tile_lufs_label), Modifier.weight(1f))
            }
            if (bpm == null && an != null) NextNote(stringResource(R.string.next_dj_fade_only_help))
            else if (entry.facts?.rough == true) NextNote(stringResource(R.string.next_dj_rough_help))
        }
        val f = fix
        if (f != null) {
            item { NextSection(stringResource(R.string.next_dj_fixes_label)) }
            item {
                val rows = mutableListOf<@Composable () -> Unit>()
                val shown = an?.grid?.bpm
                if (shown != null) rows += {
                    val found = djFoundBpm(shown, f.tempoFactor)
                    NextPickerRow(stringResource(R.string.next_dj_tempo_label), listOf(
                        Choice(1.0, stringResource(R.string.next_dj_tempo_found_label, Math.round(found).toInt())),
                        Choice(2.0, stringResource(R.string.next_dj_tempo_double_label, Math.round(found * 2).toInt())),
                        Choice(0.5, stringResource(R.string.next_dj_tempo_half_label, Math.round(found / 2).toInt())),
                    ), f.tempoFactor, { save(f.copy(tempoFactor = it)) }, default = 1.0, icon = Icons.Outlined.Speed,
                        note = RowNote.Help(stringResource(R.string.next_dj_tempo_help)))
                }
                if (an != null && an.grid != null) {
                    val points = djPoints(an)
                    val found = stringResource(R.string.next_dj_point_found_label)
                    @Composable
                    fun choices(now: Double?): List<Choice<Double?>> {
                        val l = listOf<Choice<Double?>>(Choice(null, found)) + points.map { (t, k) ->
                            Choice<Double?>(t, if (k != null) stringResource(R.string.next_dj_point_part_label, stringResource(partName(k)), djClock(t))
                                else stringResource(R.string.next_dj_point_at_label, djClock(t)))
                        }
                        // A point set before, not one of these: keep it in the list so it can be seen.
                        return if (now == null || l.any { it.value == now }) l else l + Choice<Double?>(now, stringResource(R.string.next_dj_point_at_label, djClock(now)))
                    }
                    rows += {
                        NextPickerRow(stringResource(R.string.next_dj_mix_in_label), choices(f.mixIn), f.mixIn, { save(f.copy(mixIn = it)) },
                            default = null, icon = Icons.AutoMirrored.Outlined.Login, note = RowNote.Help(stringResource(R.string.next_dj_mix_in_help)))
                    }
                    rows += {
                        NextPickerRow(stringResource(R.string.next_dj_mix_out_label), choices(f.mixOut), f.mixOut, { save(f.copy(mixOut = it)) },
                            default = null, icon = Icons.AutoMirrored.Outlined.Logout, note = RowNote.Help(stringResource(R.string.next_dj_mix_out_help)),
                            info = stringResource(R.string.next_dj_mix_points_info))
                    }
                }
                rows += {
                    NextPickerRow(stringResource(R.string.next_dj_often_label), listOf(
                        Choice(DjSongFix.Weight.NORMAL, stringResource(R.string.next_dj_often_normal_label)),
                        Choice(DjSongFix.Weight.MORE, stringResource(R.string.next_dj_often_more_label)),
                        Choice(DjSongFix.Weight.NEVER, stringResource(R.string.next_dj_often_never_label)),
                    ), f.weight, { save(f.copy(weight = it)) },
                        default = DjSongFix.Weight.NORMAL, icon = Icons.Outlined.Tune,
                        note = RowNote.Help(stringResource(R.string.next_dj_often_help)), info = stringResource(R.string.next_dj_often_info))
                }
                NextGroup(rows)
            }
            // A thumb for the song itself, which Auto DJ learns from; Play next while Auto DJ plays.
            if (entry.status == DjEntry.Status.READY) item {
                Spacer(Modifier.height(12.dp))
                val up = thumb == net.prototux.aare.dj.DjMix.Rating.UP
                val down = thumb == net.prototux.aare.dj.DjMix.Rating.DOWN
                fun give(r: net.prototux.aare.dj.DjMix.Rating) {
                    scope.launch(io) { runCatching { rate(ctx, entry.song, r) } }.invokeOnCompletion { thumbAgain++ }
                }
                NextCard(Modifier.testTag("dj-song-thumbs")) {
                    NextRow(stringResource(when { up -> R.string.next_dj_song_up_label; down -> R.string.next_dj_song_down_label; else -> R.string.next_dj_song_thumb_label }),
                        icon = Icons.Outlined.ThumbsUpDown, note = RowNote.Help(stringResource(R.string.next_dj_song_thumb_help))) {
                        androidx.compose.material3.IconButton({ give(if (up) net.prototux.aare.dj.DjMix.Rating.NONE else net.prototux.aare.dj.DjMix.Rating.UP) }, Modifier.testTag("dj-song-up")) {
                            androidx.compose.material3.Icon(if (up) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp, stringResource(R.string.next_dj_song_up_label),
                                tint = if (up) NextColors.Ok else NextColors.Text3)
                        }
                        androidx.compose.material3.IconButton({ give(if (down) net.prototux.aare.dj.DjMix.Rating.NONE else net.prototux.aare.dj.DjMix.Rating.DOWN) }, Modifier.testTag("dj-song-down")) {
                            androidx.compose.material3.Icon(if (down) Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown, stringResource(R.string.next_dj_song_down_label),
                                tint = if (down) NextColors.Warn else NextColors.Text3)
                        }
                    }
                    if (djNow.on) {
                        NextDivider()
                        val refused = stringResource(R.string.next_dj_play_next_refused_help)
                        val done = stringResource(R.string.next_dj_play_next_done_help)
                        NextRow(stringResource(R.string.next_dj_play_next_label), icon = Icons.Outlined.QueuePlayNext,
                            note = RowNote.Help(stringResource(R.string.next_dj_play_next_help)), role = androidx.compose.ui.semantics.Role.Button,
                            onClick = { android.widget.Toast.makeText(ctx, if (playNext(entry.song)) done else refused, android.widget.Toast.LENGTH_SHORT).show() })
                    }
                }
            }
            // Hearing it go into another ready song, on the phone (headphones, at home).
            if (entry.status == DjEntry.Status.READY && nexts.isNotEmpty()) item {
                Spacer(Modifier.height(12.dp))
                NextCard {
                    NextPickerRow(stringResource(R.string.next_dj_hear_into_label), listOf(Choice<String?>(null, stringResource(R.string.next_dj_hear_pick_label))) +
                        nexts.map { Choice<String?>(it.song.id, it.song.title) }, null,
                        { to -> nexts.firstOrNull { it.song.id == to }?.let { hear(ctx, entry.song, it.song) } },
                        icon = Icons.Outlined.Headphones, note = RowNote.Help(stringResource(R.string.next_dj_hear_into_help)))
                }
            }
        }
    }
}

@Composable
private fun Wave(a: SongAnalysis, spans: List<DjSpan>, sung: List<ClosedFloatingPointRange<Double>>, marks: List<Double>, modifier: Modifier) {
    val plain = NextColors.Text3
    val voice = NextColors.Text2
    val mark = NextColors.Int
    Canvas(modifier.fillMaxWidth().height(120.dp).padding(horizontal = 16.dp, vertical = 12.dp)) {
        val frames = a.wave.size / 2
        if (frames == 0 || a.duration <= 0) return@Canvas
        val n = 120
        val w = size.width / n
        val top = size.height * 0.72f
        for (i in 0 until n) {
            val f0 = i * frames / n
            val f1 = maxOf(f0 + 1, (i + 1) * frames / n)
            var peak = 0
            for (f in f0 until minOf(f1, frames)) peak = maxOf(peak, a.wave[2 * f].toInt() and 0xFF)
            val t = (i + 0.5) / n * a.duration
            val c = spans.firstOrNull { t >= it.from && t < it.to }?.let { djPartColor(it.kind) } ?: plain
            val h = maxOf(2f, top * peak / 255f)
            drawRoundRect(c, Offset(i * w + 1, (top - h) / 2), Size(maxOf(1f, w - 2), h), CornerRadius(2f))
        }
        sung.forEach { r ->
            val x0 = (r.start / a.duration).toFloat().coerceIn(0f, 1f) * size.width
            val x1 = (r.endInclusive / a.duration).toFloat().coerceIn(0f, 1f) * size.width
            if (x1 > x0) drawRoundRect(voice, Offset(x0, size.height * 0.86f), Size(x1 - x0, 6f), CornerRadius(3f))
        }
        // The owner's mix in and mix out points.
        marks.forEach { t ->
            val x = (t / a.duration).toFloat().coerceIn(0f, 1f) * size.width
            drawLine(mark, Offset(x, 0f), Offset(x, top), 3f)
        }
    }
}

@Composable
private fun Tile(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(NextColors.Surface2).padding(12.dp)) {
        Text(value, style = NextType.Hero, color = NextColors.Text, maxLines = 1)
        Text(label, style = NextType.Help, color = NextColors.Text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

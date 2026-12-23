package net.prototux.aare.ui.phone.next

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.prototux.aare.R
import net.prototux.aare.dj.DjEntry
import net.prototux.aare.dj.DjHistory
import net.prototux.aare.dj.DjLibrary
import net.prototux.aare.dj.DjMix
import net.prototux.aare.dj.Keys

/** What the numbers page shows: how many songs in each tempo band and Camelot number, and the songs heard most. */
internal data class DjStats(val bpm: List<Int>, val keys: List<Int>, val most: List<Pair<DjEntry, Int>>) {
    companion object {
        /** Tempo bands: under 90, then 90, 100… 130 (each ten wide), then 140 and up. */
        val BANDS = listOf("<90", "90", "100", "110", "120", "130", "140+")
    }
}

/** Counts [songs] by tempo (sure beats only) and Camelot number, and [mixes] by song (into or out of). Pure. */
internal fun djStats(songs: List<DjEntry>, mixes: List<DjMix>, top: Int = 5): DjStats {
    val bpm = IntArray(DjStats.BANDS.size)
    val keys = IntArray(12)
    songs.forEach { e ->
        val f = e.facts ?: return@forEach
        f.bpm?.takeIf { f.sure }?.let { b -> bpm[((b.toInt() - 80) / 10).coerceIn(0, DjStats.BANDS.lastIndex)]++ }
        Keys.camelot(f.key)?.dropLast(1)?.toIntOrNull()?.let { keys[it - 1]++ }
    }
    val byId = songs.associateBy { it.song.id }
    val plays = mixes.flatMap { listOf(it.from, it.to) }.groupingBy { it }.eachCount()
    val most = plays.entries.mapNotNull { (id, n) -> byId[id]?.let { it to n } }.sortedByDescending { it.second }.take(top)
    return DjStats(bpm.toList(), keys.toList(), most)
}

/** Apps › DJ › Your music in numbers (DJ-APP item 7): the spread of tempos and keys, and the songs mixed most. */
@Composable
fun NextDjStatsPage(
    songs: (Context) -> List<DjEntry> = { DjLibrary.songs(it) },
    mixes: (Context) -> List<DjMix> = { DjHistory.of(it).recent() },
) {
    val ctx = LocalContext.current
    val io = LocalDjIo.current
    val stats by produceState<DjStats?>(null) {
        value = withContext(io) { djStats(runCatching { songs(ctx) }.getOrDefault(emptyList()), runCatching { mixes(ctx) }.getOrDefault(emptyList())) }
    }
    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-apps/dj/stats"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
    ) {
        val s = stats
        if (s == null) { item { NextNote(stringResource(R.string.next_dj_songs_loading_help)) }; return@LazyColumn }
        if (s.bpm.sum() == 0 && s.keys.sum() == 0) { item { NextEmpty(stringResource(R.string.next_dj_stats_empty_help)) }; return@LazyColumn }
        item { NextSection(stringResource(R.string.next_dj_stats_bpm_label), first = true) }
        item { NextCard { Bars(DjStats.BANDS, s.bpm, stringResource(R.string.next_dj_stats_bpm_label)) } }
        item { NextSection(stringResource(R.string.next_dj_stats_keys_label)) }
        item { NextCard { Bars((1..12).map { it.toString() }, s.keys, stringResource(R.string.next_dj_stats_keys_label)) } }
        item { NextNote(stringResource(R.string.next_dj_stats_keys_help)) }
        if (s.most.isNotEmpty()) {
            item { NextSection(stringResource(R.string.next_dj_stats_most_label)) }
            item {
                NextCard {
                    s.most.forEachIndexed { i, (e, n) ->
                        if (i > 0) NextDivider()
                        NextRow(e.song.title, icon = Icons.Outlined.MusicNote, note = e.song.artist?.takeIf { it.isNotBlank() }?.let { RowNote.Help(it) }) {
                            NextValue(pluralStringResource(R.plurals.next_dj_stats_mixes_label, n, n))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Bars(labels: List<String>, values: List<Int>, title: String) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1).toFloat()
    val words = labels.zip(values).joinToString(", ") { (l, v) -> "$l: $v" }
    Row(Modifier.fillMaxWidth().height(140.dp).padding(16.dp).semantics { contentDescription = "$title. $words" },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        labels.zip(values).forEach { (l, v) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(maxOf(2f, 84 * v / max).dp).clip(RoundedCornerShape(4.dp))
                    .background(if (v > 0) NextColors.Int.copy(alpha = .75f) else NextColors.Track))
                Text(l, style = NextType.Tag, color = NextColors.Text3, maxLines = 1)
            }
        }
    }
}

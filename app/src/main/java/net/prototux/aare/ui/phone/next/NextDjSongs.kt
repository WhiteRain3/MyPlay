package net.prototux.aare.ui.phone.next

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.content.edit
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.dj.CantMix
import net.prototux.aare.dj.DjCheck
import net.prototux.aare.dj.DjCheckState
import net.prototux.aare.dj.DjEntry
import net.prototux.aare.dj.DjLibrary
import net.prototux.aare.dj.Keys

/** What the song list can be narrowed to. A song with no clear beat is ready but only fades. */
enum class DjFilter { ALL, NEW, READY, TO_CHECK, CANT_MIX, FADE_ONLY, DUPLICATES, HIDDEN }

/** Songs the owner hid from the list (ones that will never mix): this phone's song ids, so not backed up. */
const val KEY_DJ_HIDDEN = "myplay_dj_hidden"

var Settings.djHidden: Set<String>
    get() = prefs.getStringSet(KEY_DJ_HIDDEN, null).orEmpty()
    set(v) = prefs.edit { putStringSet(KEY_DJ_HIDDEN, v) }

/** Trying again can help only when the check broke off or the file may have been read wrongly; protected and too long stay so. */
internal fun djCanRetry(why: CantMix?): Boolean = why != CantMix.PROTECTED && why != CantMix.TOO_LONG

/** True when Auto DJ plays [e] but only fades it in and out: no beat found, or one not trusted. */
internal fun djFadeOnly(e: DjEntry): Boolean = e.status == DjEntry.Status.READY && (e.facts?.bpm == null || e.facts?.sure != true)

internal fun djMatches(e: DjEntry, f: DjFilter, hidden: Set<String> = emptySet(), new: Set<String> = emptySet()): Boolean =
    if (e.song.id in hidden) f == DjFilter.HIDDEN else if (f == DjFilter.NEW) e.song.id in new else djMatchesShown(e, f)

private fun djMatchesShown(e: DjEntry, f: DjFilter): Boolean = when (f) {
    DjFilter.HIDDEN, DjFilter.NEW, DjFilter.DUPLICATES -> false
    DjFilter.ALL -> true
    DjFilter.READY -> e.status == DjEntry.Status.READY && !djFadeOnly(e)
    DjFilter.TO_CHECK -> e.status == DjEntry.Status.TO_CHECK || e.status == DjEntry.Status.CHECKING
    DjFilter.CANT_MIX -> e.status == DjEntry.Status.CANT_MIX
    DjFilter.FADE_ONLY -> djFadeOnly(e)
}

/** The songs left by [filter] and the typed [query] (title or artist, any case). Pure. */
internal fun djShown(all: List<DjEntry>, filter: DjFilter, query: String, hidden: Set<String> = emptySet(), new: Set<String> = emptySet()): List<DjEntry> {
    val q = query.trim()
    return all.filter { djMatches(it, filter, hidden, new) && (q.isEmpty() || it.song.title.contains(q, true) || it.song.artist?.contains(q, true) == true) }
}

internal fun djReasonRes(why: CantMix): Int = when (why) {
    CantMix.UNREADABLE -> R.string.next_dj_why_unreadable_help
    CantMix.PROTECTED -> R.string.next_dj_why_protected_help
    CantMix.TOO_LONG -> R.string.next_dj_why_too_long_help
    CantMix.FAILED -> R.string.next_dj_why_failed_help
    CantMix.UNKNOWN -> R.string.next_dj_why_unknown_help
}

/** "The Night Shift · 124 BPM · Am · energy 7" from what is known. Pure. */
internal fun djFactsLine(e: DjEntry, bpmWord: (Int) -> String, energyWord: (Int) -> String): String =
    listOfNotNull(
        e.song.artist?.takeIf { it.isNotBlank() },
        e.facts?.bpm?.takeIf { e.facts.sure }?.let { bpmWord(Math.round(it).toInt()) },
        e.facts?.let { Keys.camelot(it.key) ?: Keys.name(it.key) },
        e.facts?.energy?.takeIf { it in 1..10 }?.let(energyWord),
    ).joinToString(" · ")

/**
 * Apps › DJ › Your songs (DJ-APP stage 1): every song of the music Auto DJ plays, where it stands,
 * and for one that can't be mixed, why, with Try again. Read off the main thread; [load] and [retry]
 * are only replaced in tests. Titles are shown here only: never logged.
 */
@Composable
fun NextDjSongsPage(
    load: (Context) -> List<DjEntry> = { DjLibrary.songs(it) },
    check: StateFlow<DjCheckState> = DjCheck.state,
    retry: (Context, String) -> Unit = { c, id -> DjLibrary.retry(c, id); DjCheck.checkNow(c) },
    refresh: (Context) -> Unit = DjCheck::refresh,
    newOnes: (Context, List<DjEntry>) -> Set<String> = { c, l -> net.prototux.aare.dj.DjHistory.of(c).newOnes(l.map { it.song }) },
    twins: (Context) -> List<net.prototux.aare.dj.DjTwinGroup> = { net.prototux.aare.dj.DjTwins.groups(it) },
    useOnly: (Context, net.prototux.aare.dj.DjTwinGroup, net.prototux.aare.dj.DjSong) -> Unit = net.prototux.aare.dj.DjTwins::useOnly,
    useAll: (Context, net.prototux.aare.dj.DjTwinGroup) -> Unit = net.prototux.aare.dj.DjTwins::useAll,
    /** The filter the page opens with: All, or another for the screenshots. */
    start: DjFilter = DjFilter.ALL,
) {
    val ctx = LocalContext.current
    val io = LocalDjIo.current
    val scope = rememberCoroutineScope()
    val state by check.collectAsState()
    var again by remember { mutableIntStateOf(0) }
    // Read again as the check moves on: a song done, one started, a run over.
    // The songs, and which of them are new, in one read.
    val read by produceState<Pair<List<DjEntry>, Set<String>>?>(null, state.ready, state.cantMix, state.toCheck, state.checking, again) {
        value = withContext(io) {
            val l = runCatching { load(ctx) }.getOrDefault(emptyList())
            l to runCatching { newOnes(ctx, l) }.getOrDefault(emptySet())
        }
    }
    // The same recording in several files: compared off the main thread, read again after a change.
    var twinsAgain by remember { mutableIntStateOf(0) }
    val groups by produceState<List<net.prototux.aare.dj.DjTwinGroup>?>(null, twinsAgain) {
        value = withContext(io) { runCatching { twins(ctx) }.getOrDefault(emptyList()) }
    }
    val all = read?.first
    val new = read?.second.orEmpty()
    val settings = remember { Settings(ctx) }
    val hidden by rememberSetting(KEY_DJ_HIDDEN) { djHidden }
    var filter by rememberSaveable { mutableStateOf(start) }
    var typed by rememberSaveable { mutableStateOf("") }
    val list = all
    val shown = remember(list, filter, typed, hidden, new) { list?.let { djShown(it, filter, typed, hidden, new) } }
    LaunchedEffect(Unit) { refresh(ctx) }

    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-apps/dj/songs"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
    ) {
        item {
            OutlinedTextField(
                typed, { typed = it }, Modifier.fillMaxWidth().testTag("dj-search"),
                placeholder = { Text(stringResource(R.string.next_dj_search_label), color = NextColors.Text3) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = NextColors.Text2) },
                trailingIcon = if (typed.isNotEmpty()) ({
                    IconButton({ typed = "" }) { Icon(Icons.Rounded.Close, stringResource(R.string.next_books_clear_label), tint = NextColors.Text2) }
                }) else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DjFilter.entries.forEach { f ->
                    val n = if (f == DjFilter.DUPLICATES) groups?.size else list?.count { djMatches(it, f, hidden, new) }
                    if (f == DjFilter.ALL || f == filter || (n ?: 0) > 0) {
                        val word = stringResource(when (f) {
                            DjFilter.ALL -> R.string.next_dj_filter_all_label
                            DjFilter.NEW -> R.string.next_dj_filter_new_label
                            DjFilter.READY -> R.string.next_dj_filter_ready_label
                            DjFilter.TO_CHECK -> R.string.next_dj_filter_to_check_label
                            DjFilter.CANT_MIX -> R.string.next_dj_filter_cant_mix_label
                            DjFilter.FADE_ONLY -> R.string.next_dj_filter_fade_label
                            DjFilter.HIDDEN -> R.string.next_dj_filter_hidden_label
                            DjFilter.DUPLICATES -> R.string.next_dj_filter_duplicates_label
                        })
                        NextChip(if (n != null) "$word $n" else word, f == filter) { filter = f }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        when {
            filter == DjFilter.DUPLICATES -> {
                val g = groups
                if (g == null) item { NextNote(stringResource(R.string.next_dj_songs_loading_help)) }
                else if (g.isEmpty()) item { NextEmpty(stringResource(R.string.next_dj_twins_none_help)) }
                else {
                    item { NextNote(stringResource(R.string.next_dj_twins_help)) ; Spacer(Modifier.height(10.dp)) }
                    g.forEachIndexed { gi, group ->
                        item(key = "twins-$gi") {
                            DjTwinCard(group,
                                pick = { s -> scope.launch(io) { runCatching { useOnly(ctx, group, s) } }.invokeOnCompletion { twinsAgain++; again++ } },
                                all = { scope.launch(io) { runCatching { useAll(ctx, group) } }.invokeOnCompletion { twinsAgain++; again++ } })
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
            shown == null -> item { NextNote(stringResource(R.string.next_dj_songs_loading_help)) }
            shown.isEmpty() -> item { NextEmpty(stringResource(when {
                list.isNullOrEmpty() -> R.string.next_dj_no_songs_help
                filter == DjFilter.NEW -> R.string.next_dj_new_none_help
                else -> R.string.next_dj_songs_none_help
            })) }
            else -> itemsIndexed(shown, key = { _, e -> e.song.id }) { i, e ->
                val top = if (i == 0) NextSpace.CardRadius else 0.dp
                val bottom = if (i == shown.lastIndex) NextSpace.CardRadius else 0.dp
                Column(Modifier.clip(RoundedCornerShape(top, top, bottom, bottom)).background(NextColors.Surface)) {
                    if (i > 0) NextDivider()
                    DjSongRow(e, e.song.id in hidden, e.song.id in new,
                        tryAgain = { scope.launch(io) { retry(ctx, e.song.id) }.invokeOnCompletion { again++ } },
                        hide = { on -> settings.djHidden = if (on) settings.djHidden + e.song.id else settings.djHidden - e.song.id })
                }
            }
        }
        if (shown != null) item { NextNote(stringResource(R.string.next_dj_short_songs_help)) }
    }
}

@Composable
private fun DjSongRow(e: DjEntry, isHidden: Boolean, isNew: Boolean, tryAgain: () -> Unit, hide: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val bad = e.status == DjEntry.Status.CANT_MIX
    val fade = djFadeOnly(e)
    val nav = LocalNextNavigator.current
    val help = when {
        bad -> stringResource(djReasonRes(e.why ?: CantMix.UNKNOWN))
        fade -> stringResource(R.string.next_dj_fade_only_help)
        // Looked at again after an update: what was known still shows until then.
        // Looked at by the older finder: it plays, with safe mixes only, until listened to again.
        else -> listOf(djFactsLine(e, { ctx.getString(R.string.next_dj_bpm_label, it) }, { ctx.getString(R.string.next_dj_energy_label, it) }),
            if (e.facts?.rough == true) ctx.getString(R.string.next_dj_rough_help) else "").filter { it.isNotEmpty() }.joinToString(" · ")
    }
    NextRow(e.song.title, icon = Icons.Outlined.MusicNote, disc = if (bad) DiscTone.WARN else DiscTone.PLAIN,
        note = help.takeIf { it.isNotEmpty() }?.let { RowNote.Help(it) }, onClick = { DjPicked.entry = e; nav.open("apps/dj/song") }) {
        when {
            isHidden -> NextButton(stringResource(R.string.next_dj_show_again_button_label), { hide(false) }, kind = ButtonKind.GHOST, small = true)
            bad && djCanRetry(e.why) -> NextButton(stringResource(R.string.next_dj_try_again_button_label), tryAgain, kind = ButtonKind.GHOST, small = true)
            bad -> NextButton(stringResource(R.string.next_dj_hide_button_label), { hide(true) }, kind = ButtonKind.GHOST, small = true)
            e.status == DjEntry.Status.CHECKING -> NextTag(stringResource(R.string.next_dj_tag_checking_label), TagKind.INT)
            e.status == DjEntry.Status.TO_CHECK -> NextTag(stringResource(R.string.next_dj_tag_to_check_label), TagKind.MUTE)
            isNew -> NextTag(stringResource(R.string.next_dj_tag_new_label), TagKind.CAUTION)
            fade -> NextTag(stringResource(R.string.next_dj_tag_fade_label), TagKind.CAUTION)
            else -> NextTag(stringResource(R.string.next_dj_tag_ready_label), TagKind.OK)
        }
    }
}

/** One recording in several files: the one Auto DJ plays, and Use only this one (Auto DJ then leaves the others out; they stay in the lists and on the phone). */
@Composable
private fun DjTwinCard(g: net.prototux.aare.dj.DjTwinGroup, pick: (net.prototux.aare.dj.DjSong) -> Unit, all: () -> Unit) {
    val playsId = g.only ?: g.songs.firstOrNull()?.id
    NextCard(Modifier.testTag("dj-twins")) {
        NextRow(pluralStringResource(R.plurals.next_dj_twins_files_label, g.songs.size, g.songs.size), icon = Icons.Outlined.MusicNote,
            note = RowNote.Help(g.songs.firstOrNull()?.title.orEmpty()))
        g.songs.forEach { s ->
            NextDivider()
            val hiddenOne = g.only != null && s.id != g.only
            val state = when {
                hiddenOne -> stringResource(R.string.next_dj_twins_hidden_help)
                g.only == null && s.id == playsId -> stringResource(R.string.next_dj_twins_plays_help)
                else -> null
            }
            // A file picked from a folder has no length yet (0 s): leave it out rather than say 0:00.
            NextRow(s.title, note = RowNote.Help(listOfNotNull(s.artist?.takeIf { it.isNotBlank() }, s.seconds.takeIf { it > 0 }?.let(::djClock), state).joinToString(" · "))) {
                if (s.id == g.only) NextTag(stringResource(R.string.next_dj_twins_only_label), TagKind.OK)
                else NextButton(stringResource(R.string.next_dj_twins_use_label), { pick(s) }, kind = ButtonKind.GHOST, small = true)
            }
        }
        if (g.only != null) {
            NextDivider()
            NextRow(stringResource(R.string.next_dj_twins_all_label), note = RowNote.Help(stringResource(R.string.next_dj_twins_all_help))) {
                NextButton(stringResource(R.string.next_dj_twins_all_button_label), all, kind = ButtonKind.GHOST, small = true)
            }
        }
    }
}

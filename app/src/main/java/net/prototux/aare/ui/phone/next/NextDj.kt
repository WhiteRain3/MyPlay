package net.prototux.aare.ui.phone.next

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.dj.DjCheck
import net.prototux.aare.dj.DjCheckState
import net.prototux.aare.dj.DjSongs
import net.prototux.aare.dj.DjSource
import net.prototux.aare.dj.MixStyle
import net.prototux.aare.dj.PhoneSongs
import net.prototux.aare.dj.SongOrder
import net.prototux.aare.dj.addDjFolder
import net.prototux.aare.dj.djFolders
import net.prototux.aare.dj.djOrder
import net.prototux.aare.dj.djSource
import net.prototux.aare.dj.djStyle
import net.prototux.aare.dj.removeDjFolder

@Composable
private fun Page(route: String, content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-$route"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
        content = content,
    )
}

/** A picked folder plays without the music permission; all music and the phone's own folders need it. */
internal fun djNeedsMusicPermission(source: String): Boolean = !source.startsWith(DjSource.PICKED)

/** What a source is called before the phone's music has been read (the saved one only). Pure. */
internal fun djFallbackSource(id: String): DjSource = when {
    id.startsWith(DjSource.FOLDER) -> DjSource(id, id.removePrefix(DjSource.FOLDER).substringAfterLast('/').ifEmpty { null }, -1)
    else -> DjSource(id, null, -1)
}

/**
 * Apps › DJ: what Auto DJ plays (all music, a folder of it, or folders picked with Android's folder
 * picker), the order and the mix style, and how far the songs have been checked. The settings and the
 * checking are the DJ's own (dj/); [songs], [check] and [refresh] are only replaced in tests.
 */
@Composable
fun NextDjPage(
    songs: DjSongs? = null,
    check: StateFlow<DjCheckState> = DjCheck.state,
    refresh: (Context) -> Unit = DjCheck::refresh,
) {
    val ctx = LocalContext.current
    val settings = remember { Settings(ctx) }
    val phone = remember(songs) { songs ?: PhoneSongs(ctx.applicationContext) }
    val source by rememberSetting("myplay_dj_source") { djSource }
    val order by rememberSetting("myplay_dj_order") { djOrder }
    val style by rememberSetting("myplay_dj_style") { djStyle }
    val folders by rememberSetting("myplay_dj_folders") { djFolders }
    val ticks = rememberResumeTicks()
    val musicOk = remember(ticks) { phone.allowed() }
    val askMusic = rememberPermission(MUSIC_PERMISSION)
    val state by check.collectAsState()
    val sources by produceState<List<DjSource>?>(null, folders, musicOk) {
        value = withContext(Dispatchers.IO) { runCatching { phone.sources(folders) }.getOrNull() }
    }
    LaunchedEffect(source, folders, musicOk) { refresh(ctx) }

    val allMusic = stringResource(R.string.next_dj_all_music_label)
    val pickedWord = stringResource(R.string.next_dj_picked_folder_label)
    fun nameOf(s: DjSource) = s.name ?: if (s.id.startsWith(DjSource.PICKED)) pickedWord else allMusic
    val known = sources.orEmpty().let { l -> if (l.any { it.id == source }) l else l + djFallbackSource(source) }
    val sourceChoices = known.map { s ->
        // Without the music permission the phone's own songs can't be counted: no "(0)" then.
        val counted = s.songs >= 0 && (musicOk || !djNeedsMusicPermission(s.id))
        Choice(s.id, if (counted) ctx.getString(R.string.next_dj_source_count_label, nameOf(s), s.songs) else nameOf(s))
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree == null) return@rememberLauncherForActivityResult
        if (settings.addDjFolder(ctx, tree)) settings.djSource = DjSource.PICKED + tree
        else Toast.makeText(ctx, R.string.next_dj_folder_refused_help, Toast.LENGTH_LONG).show()
    }
    val needsMusic = djNeedsMusicPermission(source) && !musicOk

    Page("apps/dj") {
        if (needsMusic) item {
            NextCard(Modifier.testTag("dj-music"), warn = true) {
                NextRow(stringResource(R.string.next_lyrics_music_label), icon = Icons.Outlined.LibraryMusic, disc = DiscTone.WARN,
                    note = RowNote.Help(stringResource(R.string.next_dj_music_help))) {
                    NextButton(stringResource(R.string.next_upd_allow_button_label), askMusic, small = true)
                }
            }
            Spacer(Modifier.height(12.dp))
        } else item {
            NextCard(Modifier.testTag("dj-status")) { DjStatusRow(state) }
            Spacer(Modifier.height(12.dp))
        }
        item {
            NextGroup(listOf(
                {
                    NextPickerRow(stringResource(R.string.next_dj_source_label), sourceChoices, source, { settings.djSource = it },
                        default = DjSource.ALL, icon = Icons.Outlined.Album, note = RowNote.Help(stringResource(R.string.next_dj_source_help)))
                },
                {
                    NextPickerRow(stringResource(R.string.next_dj_order_label), listOf(
                        Choice(SongOrder.Lead.SMART, stringResource(R.string.next_dj_order_smart_label)),
                        Choice(SongOrder.Lead.LISTED, stringResource(R.string.next_dj_order_listed_label)),
                        Choice(SongOrder.Lead.SPEED, stringResource(R.string.next_dj_order_speed_label)),
                        Choice(SongOrder.Lead.KEY, stringResource(R.string.next_dj_order_key_label)),
                        Choice(SongOrder.Lead.ENERGY, stringResource(R.string.next_dj_order_energy_label)),
                    ), order, { settings.djOrder = it }, default = SongOrder.Lead.SMART, icon = Icons.Outlined.Shuffle,
                        note = RowNote.Help(stringResource(R.string.next_dj_order_help)), info = stringResource(R.string.next_dj_order_info))
                },
                {
                    NextPickerRow(stringResource(R.string.next_dj_style_label), listOf(
                        Choice(MixStyle.QUICK, stringResource(R.string.next_dj_style_quick_label)),
                        Choice(MixStyle.SMOOTH, stringResource(R.string.next_dj_style_smooth_label)),
                        Choice(MixStyle.LONG, stringResource(R.string.next_dj_style_long_label)),
                    ), style, { settings.djStyle = it }, default = MixStyle.SMOOTH, icon = Icons.Outlined.GraphicEq,
                        note = RowNote.Help(stringResource(R.string.next_dj_style_help)), info = stringResource(R.string.next_dj_style_info))
                },
            ))
        }
        item { NextSection(stringResource(R.string.next_dj_folders_label)) }
        item {
            NextCard(Modifier.testTag("dj-folders")) {
                folders.forEach { tree ->
                    val name = sources?.firstOrNull { it.id == DjSource.PICKED + tree }?.name ?: pickedWord
                    NextRow(name, icon = Icons.Outlined.Folder) {
                        NextButton(stringResource(R.string.next_dj_remove_button_label), { settings.removeDjFolder(ctx, tree) },
                            kind = ButtonKind.GHOST, small = true)
                    }
                    NextDivider()
                }
                NextRow(stringResource(R.string.next_dj_add_folder_label), icon = Icons.Outlined.CreateNewFolder,
                    note = RowNote.Help(stringResource(R.string.next_dj_add_folder_help)), onClick = {
                        // A phone without a folder picker: say so rather than crash.
                        if (runCatching { pick.launch(null) }.isFailure) Toast.makeText(ctx, R.string.next_dj_no_picker_help, Toast.LENGTH_LONG).show()
                    })
            }
        }
        item { NextNote(stringResource(R.string.next_dj_only_files_help), Icons.Outlined.Info) }
    }
}

/** "212 songs ready", with what is still to check and what can't be mixed under it. */
@Composable
private fun DjStatusRow(s: DjCheckState) {
    when {
        !s.known -> NextRow(stringResource(R.string.next_dj_counting_label), icon = Icons.Outlined.TaskAlt)
        s.total == 0 -> NextRow(stringResource(R.string.next_dj_no_songs_label), icon = Icons.Outlined.TaskAlt,
            note = RowNote.Help(stringResource(R.string.next_dj_no_songs_help)))
        else -> {
            val parts = buildList {
                if (s.toCheck > 0) add(pluralStringResource(R.plurals.next_dj_to_check_help, s.toCheck, s.toCheck))
                if (s.cantMix > 0) add(pluralStringResource(R.plurals.next_dj_cant_mix_help, s.cantMix, s.cantMix))
                if (s.toCheck > 0) add(stringResource(if (s.running) R.string.next_dj_checking_help else R.string.next_dj_charging_help))
                if (isEmpty()) add(stringResource(R.string.next_dj_all_checked_help))
            }
            NextRow(pluralStringResource(R.plurals.next_dj_ready_label, s.ready, s.ready), icon = Icons.Outlined.TaskAlt,
                note = RowNote.Help(parts.joinToString(", ")))
        }
    }
}

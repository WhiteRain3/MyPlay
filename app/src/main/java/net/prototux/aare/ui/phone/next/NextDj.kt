package net.prototux.aare.ui.phone.next

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PauseCircle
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
import net.prototux.aare.dj.DjHome
import net.prototux.aare.dj.KEY_DJ_HOME
import net.prototux.aare.dj.djHome
import net.prototux.aare.dj.DjSet
import net.prototux.aare.dj.DjSets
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
    checkNow: (Context) -> Unit = DjCheck::checkNow,
    stopNow: (Context) -> Unit = DjCheck::stopNow,
    sets: (Context) -> List<DjSet> = DjSets::all,
    pause: (Context, Boolean) -> Unit = DjCheck::pause,
    dj: StateFlow<net.prototux.aare.dj.DjState> = net.prototux.aare.dj.Dj.state,
    choose: (String) -> Unit = net.prototux.aare.dj.Dj::choose,
    notThis: (String) -> Unit = net.prototux.aare.dj.Dj::notThis,
) {
    val playing by dj.collectAsState()
    val nav = LocalNextNavigator.current
    val ctx = LocalContext.current
    val io = LocalDjIo.current
    val settings = remember { Settings(ctx) }
    val phone = remember(songs) { songs ?: PhoneSongs(ctx.applicationContext) }
    val source by rememberSetting("myplay_dj_source") { djSource }
    val order by rememberSetting("myplay_dj_order") { djOrder }
    val style by rememberSetting("myplay_dj_style") { djStyle }
    val onHome by rememberSetting(KEY_DJ_HOME) { djHome }
    val folders by rememberSetting("myplay_dj_folders") { djFolders }
    val ticks = rememberResumeTicks()
    val musicOk = remember(ticks) { phone.allowed() }
    val askMusic = rememberPermission(MUSIC_PERMISSION)
    val state by check.collectAsState()
    val sources by produceState<List<DjSource>?>(null, folders, musicOk) {
        value = withContext(io) {
            runCatching { phone.sources(folders) }.getOrNull()?.plus(runCatching { sets(ctx) }.getOrDefault(emptyList()).map { DjSource(it.playId, it.name, it.songs.size) })
        }
    }
    LaunchedEffect(source, folders, musicOk) { refresh(ctx) }

    val allMusic = stringResource(R.string.next_dj_all_music_label)
    val pickedWord = stringResource(R.string.next_dj_picked_folder_label)
    val setWord = stringResource(R.string.next_dj_a_set_label)
    fun nameOf(s: DjSource) = when {
        s.id.startsWith(DjSource.SET) -> ctx.getString(R.string.next_dj_set_source_label, s.name ?: setWord)
        else -> s.name ?: if (s.id.startsWith(DjSource.PICKED)) pickedWord else allMusic
    }
    val known = sources.orEmpty().let { l -> if (l.any { it.id == source }) l else l + djFallbackSource(source) }
    val sourceChoices = known.map { s ->
        // Without the music permission the phone's own songs can't be counted: no "(0)" then.
        val counted = s.songs >= 0 && (musicOk || !djNeedsMusicPermission(s.id) || s.id.startsWith(DjSource.SET))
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
            if (playing.on) {
                DjNextUp(playing, choose, notThis)
                Spacer(Modifier.height(12.dp))
            }
            DjStatusCard(state, { checkNow(ctx) }, { stopNow(ctx) }, { pause(ctx, it) })
            Spacer(Modifier.height(12.dp))
            NextCard {
                NextValueRow(stringResource(R.string.next_dj_songs_label), if (state.known) java.text.NumberFormat.getIntegerInstance().format(state.total) else null, Icons.AutoMirrored.Outlined.QueueMusic,
                    note = RowNote.Help(if (state.cantMix > 0) pluralStringResource(R.plurals.next_dj_songs_why_help, state.cantMix, state.cantMix)
                        else stringResource(R.string.next_dj_songs_help))) { nav.open("apps/dj/songs") }
                NextDivider()
                NextValueRow(stringResource(R.string.next_dj_sets_label), null, Icons.Outlined.Album,
                    note = RowNote.Help(stringResource(R.string.next_dj_sets_row_help))) { nav.open("apps/dj/sets") }
                NextDivider()
                NextValueRow(stringResource(R.string.next_dj_history_label), null, Icons.Outlined.History,
                    note = RowNote.Help(stringResource(R.string.next_dj_history_help))) { nav.open("apps/dj/history") }
                NextDivider()
                NextValueRow(stringResource(R.string.next_dj_stats_label), null, Icons.Outlined.BarChart) { nav.open("apps/dj/stats") }
                NextDivider()
                NextValueRow(stringResource(R.string.next_dj_learned_label), null, Icons.Outlined.Psychology,
                    note = RowNote.Help(stringResource(R.string.next_dj_learned_help))) { nav.open("apps/dj/learned") }
            }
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
                {
                    // DJ-5: the coming mix on the car's home, in the lyrics' place.
                    NextPickerRow(stringResource(R.string.next_dj_home_label), listOf(
                        Choice(DjHome.NEAR, stringResource(R.string.next_dj_home_near_label)),
                        Choice(DjHome.ALWAYS, stringResource(R.string.next_dj_home_always_label)),
                        Choice(DjHome.OFF, stringResource(R.string.next_dj_home_off_label)),
                    ), onHome, { settings.djHome = it }, default = DjHome.NEAR, icon = Icons.Outlined.Home,
                        note = RowNote.Help(stringResource(R.string.next_dj_home_help)), info = stringResource(R.string.next_dj_home_info))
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

/** The text under "212 of 257 checked". Pure, for its test. [ago] words [DjCheckState.lastChecked]. */
internal fun djStatusParts(s: DjCheckState, words: DjStatusWords, ago: String?): List<String> = buildList {
    if (s.improving) add(words.improved(s.improved, s.ready))
    if (s.cantMix > 0) add(words.cantMix(s.cantMix))
    when {
        s.toCheck == 0 && !s.improving -> add(words.allChecked)
        s.running -> add(s.secondsLeft?.let { words.left(djDuration(it, words)) } ?: words.checkingNow)
        s.paused -> add(words.paused)
        else -> add(words.whileCharging)
    }
    if (ago != null && !s.running) add(words.lastChecked(ago))
}

/** "2 h", "1 h 20 min", "15 min", or "under a minute". Pure but for the words. */
internal fun djDuration(seconds: Int, words: DjStatusWords): String {
    val min = (seconds + 59) / 60
    return when {
        seconds < 60 -> words.underAMinute
        min < 60 -> words.minutes(min)
        min % 60 == 0 || min >= 600 -> words.hours(Math.round(min / 60.0).toInt())
        else -> words.hoursMinutes(min / 60, min % 60)
    }
}

internal class DjStatusWords(
    val cantMix: (Int) -> String, val allChecked: String, val checkingNow: String, val whileCharging: String, val lastChecked: (String) -> String,
    val paused: String = "paused", val left: (String) -> String = { "about $it left" }, val underAMinute: String = "under a minute",
    val minutes: (Int) -> String = { "$it min" }, val hours: (Int) -> String = { "$it h" }, val hoursMinutes: (Int, Int) -> String = { h, m -> "$h h $m min" },
    val improved: (Int, Int) -> String = { a, b -> "$a of $b" },
)

/** "212 of 257 checked", what can't be mixed and when it was last looked at; Check now, or Stop while it runs because asked. */
@Composable
private fun DjStatusCard(s: DjCheckState, checkNow: () -> Unit, stopNow: () -> Unit, pause: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    NextCard(Modifier.testTag("dj-status")) {
        when {
            !s.known -> NextRow(stringResource(R.string.next_dj_counting_label), icon = Icons.Outlined.TaskAlt)
            s.total == 0 -> NextRow(stringResource(R.string.next_dj_no_songs_label), icon = Icons.Outlined.TaskAlt,
                note = RowNote.Help(stringResource(R.string.next_dj_no_songs_help)))
            else -> {
                val res = ctx.resources
                val words = DjStatusWords(
                    cantMix = { n -> res.getQuantityString(R.plurals.next_dj_cant_mix_help, n, n) },
                    allChecked = stringResource(R.string.next_dj_all_checked_help),
                    checkingNow = stringResource(R.string.next_dj_checking_help),
                    whileCharging = stringResource(R.string.next_dj_charging_help),
                    lastChecked = { t -> res.getString(R.string.next_dj_last_checked_help, t) },
                    paused = stringResource(R.string.next_dj_check_paused_help),
                    left = { t -> res.getString(R.string.next_dj_time_left_help, t) },
                    underAMinute = stringResource(R.string.next_dj_under_a_minute_help),
                    minutes = { m -> res.getString(R.string.next_dj_set_minutes_help, m) },
                    hours = { h -> res.getString(R.string.next_dj_hours_help, h) },
                    hoursMinutes = { h, m -> res.getString(R.string.next_dj_hours_minutes_help, h, m) },
                    improved = { a, b -> res.getString(R.string.next_dj_improved_help, java.text.NumberFormat.getIntegerInstance().format(a), java.text.NumberFormat.getIntegerInstance().format(b)) },
                )
                val now = System.currentTimeMillis()
                val ago = s.lastChecked?.let {
                    android.text.format.DateUtils.getRelativeTimeSpanString(minOf(it, now), now, android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
                }
                val checked = s.ready + s.cantMix
                NextRow(if (s.improving) stringResource(R.string.next_dj_improving_label) else stringResource(R.string.next_dj_checked_label, java.text.NumberFormat.getIntegerInstance().format(checked), java.text.NumberFormat.getIntegerInstance().format(s.total)), icon = Icons.Outlined.TaskAlt,
                    note = RowNote.Help(djStatusParts(s, words, ago).joinToString(" · "))) {
                    when {
                        // Any check, asked for or because the phone charges.
                        s.running -> NextButton(stringResource(R.string.next_dj_stop_button_label), stopNow, kind = ButtonKind.GHOST, small = true)
                        !s.running && (s.toCheck > 0 || s.improving) -> NextButton(stringResource(R.string.next_dj_check_now_button_label), checkNow, small = true)
                    }
                }
                if (s.toCheck > 0 || s.improving) {
                    // While improving: how many of the ready songs were listened to again.
                    val done = if (s.improving) s.improved / s.ready.coerceAtLeast(1).toFloat() else checked / s.total.toFloat()
                    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp).height(6.dp).clip(RoundedCornerShape(3.dp))
                        .background(NextColors.Track).testTag("dj-progress")) {
                        Box(Modifier.fillMaxWidth(done.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(NextColors.Ok))
                    }
                }
            }
        }
    }
    if (s.known && s.improving) NextNote(stringResource(R.string.next_dj_improving_help))
    if (s.known && (s.toCheck > 0 || s.improving) && !s.running && !s.paused) NextNote(stringResource(R.string.next_dj_battery_help), Icons.Outlined.BatteryChargingFull)
    if (s.known && s.total > 0) {
        Spacer(Modifier.height(12.dp))
        NextCard {
            NextSwitchRow(stringResource(R.string.next_dj_pause_label), s.paused, pause, Icons.Outlined.PauseCircle,
                note = RowNote.Help(stringResource(R.string.next_dj_pause_help)))
        }
    }
}

/** "Drop swap · 8A", "Simple mix · 9A", "not checked yet". */
internal fun djUpNextLine(ctx: Context, u: net.prototux.aare.dj.UpNext): String = listOfNotNull(
    when (u.move) {
        null -> ctx.getString(R.string.next_dj_up_not_checked_help)
        net.prototux.aare.dj.Move.FADE -> ctx.getString(R.string.next_dj_up_simple_help)
        else -> ctx.getString(djMoveRes(u.move))
    },
    net.prototux.aare.dj.Keys.camelot(u.key),
).joinToString(" · ")

/** While Auto DJ plays: the song now and the ones that could come next, best first; tap one to have it next, or not this one. */
@Composable
private fun DjNextUp(s: net.prototux.aare.dj.DjState, choose: (String) -> Unit, notThis: (String) -> Unit) {
    val ctx = LocalContext.current
    val notWord = stringResource(R.string.next_dj_not_this_label)
    NextCard(Modifier.testTag("dj-next-up")) {
        s.now?.let { NextRow(it.song.title, icon = Icons.Outlined.GraphicEq, note = RowNote.Help(stringResource(R.string.next_dj_now_playing_help))) }
        if (s.upNext.isEmpty()) {
            NextDivider()
            NextRow(stringResource(R.string.next_dj_up_looking_help))
        }
        s.upNext.forEachIndexed { i, u ->
            NextDivider()
            NextRow(u.song.title, note = RowNote.Help(djUpNextLine(ctx, u)), onClick = { choose(u.song.id) },
                tag = if (u.planned) ({ NextTag(stringResource(R.string.next_dj_planned_label), TagKind.CAUTION) }) else null,
                lead = { Box(Modifier.size(NextSpace.IconDisc), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    Text("${i + 1}", style = NextType.Label, color = NextColors.Text2)
                } }) {
                androidx.compose.material3.IconButton({ notThis(u.song.id) }, Modifier.testTag("dj-not-${u.song.id}")) {
                    Icon(Icons.Outlined.ThumbDown, notWord, tint = NextColors.Text3)
                }
            }
        }
        NextNote(stringResource(R.string.next_dj_up_help))
        Spacer(Modifier.height(10.dp))
    }
}

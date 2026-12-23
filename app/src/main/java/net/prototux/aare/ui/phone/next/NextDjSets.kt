package net.prototux.aare.ui.phone.next

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.dj.Dj
import net.prototux.aare.dj.DjEntry
import net.prototux.aare.dj.DjLibrary
import net.prototux.aare.dj.DjPlan
import net.prototux.aare.dj.DjPreview
import net.prototux.aare.dj.DjPreviewState
import net.prototux.aare.dj.DjProfile
import net.prototux.aare.dj.DjSet
import net.prototux.aare.dj.DjSets
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.Keys
import net.prototux.aare.dj.djSource

/** What the set pages need of the DJ: replaced only in tests. Everything but [preview], [hear] and [stopHearing] reads storage: off the main thread. */
internal interface DjSetsData {
    fun all(ctx: Context): List<DjSet>
    fun songs(ctx: Context, set: DjSet): List<DjSong>
    fun ready(ctx: Context): List<DjEntry>
    fun plan(ctx: Context, profile: DjProfile, minutes: Int, locked: Map<Int, String>, stop: () -> Boolean): DjPlan?
    fun again(ctx: Context, songs: List<DjSong>): DjPlan?
    fun save(ctx: Context, name: String, plan: DjPlan, id: String?): DjSet?
    fun delete(ctx: Context, set: DjSet)
    fun play(ctx: Context, set: DjSet)
    val preview: StateFlow<DjPreviewState>
    fun hear(ctx: Context, from: DjSong, to: DjSong)
    fun stopHearing()
}

internal object PhoneDjSets : DjSetsData {
    override fun all(ctx: Context) = DjSets.all(ctx)
    override fun songs(ctx: Context, set: DjSet) = DjSets.songs(ctx, set)
    override fun ready(ctx: Context) = DjLibrary.songs(ctx).filter { it.status == DjEntry.Status.READY }
    override fun plan(ctx: Context, profile: DjProfile, minutes: Int, locked: Map<Int, String>, stop: () -> Boolean) =
        DjSets.plan(ctx, Settings(ctx).djSource, profile, minutes, locked, stop)
    override fun again(ctx: Context, songs: List<DjSong>) = DjSets.again(ctx, songs)
    override fun save(ctx: Context, name: String, plan: DjPlan, id: String?) = DjSets.save(ctx, name, Settings(ctx).djSource, plan, id)
    override fun delete(ctx: Context, set: DjSet) = DjSets.delete(ctx, set)
    override fun play(ctx: Context, set: DjSet) = Dj.start(ctx, set.playId)
    override val preview get() = DjPreview.state
    override fun hear(ctx: Context, from: DjSong, to: DjSong) = DjPreview.play(ctx, from, to)
    override fun stopHearing() = DjPreview.stop()
}

/** The set the Sets page opened, or null for a new one. Only in memory. */
internal object DjOpenSet { @Volatile var set: DjSet? = null }

/** "14 songs · 58 min". */
internal fun djSetLine(ctx: Context, songs: Int, seconds: Double): String =
    ctx.resources.getQuantityString(R.plurals.next_dj_set_songs_help, songs, songs) + " · " +
        ctx.getString(R.string.next_dj_set_minutes_help, Math.round(seconds / 60).toInt())

/** [l] with the item at [from] moved to [to]; locks follow their songs. Pure. */
internal fun <T> djMoved(l: List<T>, from: Int, to: Int): List<T> {
    if (from !in l.indices || to !in l.indices || from == to) return l
    return l.toMutableList().apply { add(to, removeAt(from)) }
}

private fun profileRes(p: DjProfile): Int = when (p) {
    DjProfile.CHILL -> R.string.next_dj_profile_chill_label
    DjProfile.STEADY -> R.string.next_dj_profile_steady_label
    DjProfile.PARTY -> R.string.next_dj_profile_party_label
    DjProfile.BUILD_UP -> R.string.next_dj_profile_build_label
}

/** Apps › DJ › Sets (DJ-APP stage 4): the saved sets, each to play or open, and a new one. */
@Composable
internal fun NextDjSetsPage(data: DjSetsData = PhoneDjSets) {
    val ctx = LocalContext.current
    val io = LocalDjIo.current
    val nav = LocalNextNavigator.current
    val sets by produceState<List<DjSet>?>(null) { value = withContext(io) { runCatching { data.all(ctx) }.getOrDefault(emptyList()) } }
    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-apps/dj/sets"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
    ) {
        item {
            NextButton(stringResource(R.string.next_dj_new_set_label), { DjOpenSet.set = null; nav.open("apps/dj/set") }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
        }
        val l = sets
        when {
            l == null -> item { NextNote(stringResource(R.string.next_dj_songs_loading_help)) }
            l.isEmpty() -> item { NextEmpty(stringResource(R.string.next_dj_sets_empty_help)) }
            else -> item {
                NextCard {
                    l.forEachIndexed { i, s ->
                        if (i > 0) NextDivider()
                        NextRow(s.name, icon = Icons.Outlined.Album, note = RowNote.Help(djSetLine(ctx, s.songs.size, s.seconds)),
                            onClick = { DjOpenSet.set = s; nav.open("apps/dj/set") }) {
                            NextButton(stringResource(R.string.next_dj_play_button_label), { data.play(ctx, s) }, kind = ButtonKind.GHOST, small = true)
                        }
                    }
                }
                NextNote(stringResource(R.string.next_dj_sets_help))
            }
        }
    }
}

/**
 * Apps › DJ › one set: plan one (a first song, a mood, a length), see the order with each planned change,
 * move songs, lock them in place and plan again around them, hear a change on the phone, save, play
 * or delete. The real mix can differ a little from the planned one.
 */
@Composable
internal fun NextDjSetPage(data: DjSetsData = PhoneDjSets, open: DjSet? = DjOpenSet.set) {
    val ctx = LocalContext.current
    val io = LocalDjIo.current
    val nav = LocalNextNavigator.current
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf<DjPlan?>(null) }
    var saved by remember { mutableStateOf(open) }
    var locked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var profile by remember { mutableStateOf(DjProfile.STEADY) }
    var minutes by remember { mutableIntStateOf(60) }
    var first by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(open != null) }
    var naming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var nothing by remember { mutableStateOf(false) }
    val stop = remember { AtomicBoolean(false) }
    val heard by data.preview.collectAsState()
    val ready by produceState<List<DjEntry>>(emptyList()) { value = withContext(io) { runCatching { data.ready(ctx) }.getOrDefault(emptyList()) } }
    DisposableEffect(Unit) { onDispose { stop.set(true); data.stopHearing() } }
    // An open set: its songs as saved, and how each goes into the next now.
    androidx.compose.runtime.LaunchedEffect(open) {
        if (open != null) {
            plan = withContext(io) { runCatching { data.again(ctx, data.songs(ctx, open)) }.getOrNull() }
            busy = false
        }
    }
    fun replan() {
        val keep = plan?.songs.orEmpty().withIndex().filter { it.value.id in locked }.associate { it.index to it.value.id } +
            (first?.let { mapOf(0 to it) } ?: emptyMap())
        busy = true; nothing = false
        scope.launch {
            val p = withContext(io) { runCatching { data.plan(ctx, profile, minutes, keep) { stop.get() } }.getOrNull() }
            busy = false
            if (p == null) nothing = true else plan = p
        }
    }
    fun reorder(songs: List<DjSong>) {
        busy = true
        scope.launch {
            val p = withContext(io) { runCatching { data.again(ctx, songs) }.getOrNull() }
            busy = false
            if (p != null) plan = p
        }
    }
    val names = plan?.songs.orEmpty().associate { it.id to it.title } + ready.associate { it.song.id to it.song.title }
    val gone = stringResource(R.string.next_dj_song_gone_label)

    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-apps/dj/set"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
    ) {
        item { DjPreviewCard(heard, { id -> id?.let { names[it] } ?: gone }, data::stopHearing) }
        saved?.let { s -> item { Text(s.name, style = NextType.Hero, color = NextColors.Text, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)) } }
        item {
            val any = stringResource(R.string.next_dj_set_any_label)
            NextCard {
                NextPickerRow(stringResource(R.string.next_dj_set_first_label), listOf(Choice<String?>(null, any)) + ready.map { Choice<String?>(it.song.id, it.song.title) },
                    first, { first = it }, icon = Icons.Outlined.MusicNote)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DjProfile.entries.forEach { p -> NextChip(stringResource(profileRes(p)), p == profile) { profile = p } }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60, 120).forEach { m ->
                    NextChip(if (m < 60) stringResource(R.string.next_dj_set_minutes_help, m) else
                        ctx.resources.getQuantityString(R.plurals.next_dj_set_hours_label, m / 60, m / 60), m == minutes) { minutes = m }
                }
            }
            Spacer(Modifier.height(12.dp))
            NextButton(stringResource(if (plan == null) R.string.next_dj_plan_button_label else R.string.next_dj_plan_again_button_label),
                ::replan, Modifier.fillMaxWidth(), enabled = !busy)
            if (plan != null) NextNote(stringResource(R.string.next_dj_locks_help), Icons.Outlined.Lock)
            if (nothing) NextNote(stringResource(R.string.next_dj_plan_nothing_help))
        }
        val p = plan
        if (busy) item { NextNote(stringResource(R.string.next_dj_planning_help)) }
        if (p != null && p.songs.isNotEmpty()) {
            item { NextSection(djSetLine(ctx, p.songs.size, p.seconds)) }
            item {
                NextCard(Modifier.testTag("dj-plan")) {
                    val energy = ready.associate { it.song.id to it.facts?.energy }
                    DjEnergyCurve(p.songs.map { energy[it.id] })
                    NextDivider(0.dp)
                    p.songs.forEachIndexed { i, s ->
                        if (i > 0) {
                            val m = p.mixes.getOrNull(i - 1)?.takeIf { it.from == p.songs[i - 1].id && it.to == s.id }
                            DjPlannedMix(m?.let {
                                listOfNotNull(djMoveLine(ctx, it.move, it.beats),
                                    Keys.camelot(it.keyFrom)?.let { a -> Keys.camelot(it.keyTo)?.let { b -> "$a → $b" } }).joinToString(" · ")
                            }) { data.hear(ctx, p.songs[i - 1], s) }
                        }
                        DjSetSong(i, s, s.id in locked, canUp = i > 0, canDown = i < p.songs.lastIndex,
                            lock = { on -> locked = if (on) locked + s.id else locked - s.id },
                            move = { d -> reorder(djMoved(p.songs, i, i + d)) })
                    }
                }
            }
            item {
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NextButton(stringResource(R.string.next_dj_save_set_label), { naming = true }, Modifier.weight(1f), kind = ButtonKind.GHOST, enabled = !busy)
                    NextButton(stringResource(R.string.next_dj_play_button_label), {
                        val s = saved
                        if (s != null) data.play(ctx, s) else naming = true
                    }, Modifier.weight(1f), enabled = !busy)
                }
                NextNote(stringResource(R.string.next_dj_set_real_help))
                saved?.let {
                    Spacer(Modifier.height(12.dp))
                    NextButton(stringResource(R.string.next_dj_delete_set_label), { deleting = true }, kind = ButtonKind.DANGER)
                }
            }
        }
    }
    if (naming) {
        val p = plan
        // A new set is named after its mood and length; the owner can type another.
        val length = if (minutes < 60) stringResource(R.string.next_dj_set_minutes_help, minutes) else
            ctx.resources.getQuantityString(R.plurals.next_dj_set_hours_label, minutes / 60, minutes / 60)
        val suggested = saved?.name ?: "${stringResource(profileRes(profile))} · $length"
        NextTextDialog(stringResource(R.string.next_dj_save_set_label), suggested, stringResource(R.string.next_dj_set_name_label),
            stringResource(R.string.next_dj_save_button_label), onDismiss = { naming = false }, maxLength = 60) { name ->
            naming = false
            if (p != null && name.isNotBlank()) scope.launch {
                saved = withContext(io) { runCatching { data.save(ctx, name.trim(), p, saved?.id) }.getOrNull() } ?: saved
            }
        }
    }
    if (deleting) NextConfirm(
        stringResource(R.string.next_dj_delete_set_label), stringResource(R.string.next_dj_delete_set_help), stringResource(R.string.next_dj_delete_button_label),
        onConfirm = {
            deleting = false
            val s = saved ?: return@NextConfirm
            scope.launch { withContext(io) { runCatching { data.delete(ctx, s) } }; nav.back() }
        },
        onDismiss = { deleting = false }, danger = true,
    )
}

/** The set's energy from song to song, 1 to 10; unknown songs are skipped. Nothing with under two known. */
@Composable
internal fun DjEnergyCurve(energy: List<Int?>) {
    val known = energy.withIndex().filter { it.value != null && it.value in 1..10 }
    if (known.size < 2) return
    val line = NextColors.Ok
    val grid = NextColors.Edge2
    val words = stringResource(R.string.next_dj_energy_curve_help)
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(70.dp).padding(horizontal = 16.dp, vertical = 10.dp).testTag("dj-energy")
        .then(Modifier.semantics { contentDescription = words })) {
        drawLine(grid, androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1f)
        val path = androidx.compose.ui.graphics.Path()
        val last = (energy.size - 1).coerceAtLeast(1).toFloat()
        known.forEachIndexed { k, (i, e) ->
            val x = i / last * size.width
            val y = size.height - (e!! - 1) / 9f * size.height
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, line, style = androidx.compose.ui.graphics.drawscope.Stroke(4f))
    }
}

@Composable
private fun DjPlannedMix(text: String?, hear: () -> Unit) {
    val word = stringResource(R.string.next_dj_hear_label)
    Row(Modifier.fillMaxWidth().padding(start = 70.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(2.dp).height(18.dp).padding(end = 0.dp)) { androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawRect(androidx.compose.ui.graphics.Color(0x24FFFFFF)) } }
        Spacer(Modifier.width(8.dp))
        Text(text ?: stringResource(R.string.next_dj_mix_later_help), style = NextType.Help, color = NextColors.Text3, modifier = Modifier.weight(1f))
        IconButton(hear) { Icon(Icons.Outlined.Headphones, word, tint = NextColors.Text2, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun DjSetSong(i: Int, s: DjSong, locked: Boolean, canUp: Boolean, canDown: Boolean, lock: (Boolean) -> Unit, move: (Int) -> Unit) {
    val up = stringResource(R.string.next_dj_move_up_label)
    val down = stringResource(R.string.next_dj_move_down_label)
    val lockWord = stringResource(if (locked) R.string.next_dj_unlock_label else R.string.next_dj_lock_label)
    NextRow("${i + 1}. ${s.title}", note = s.artist?.takeIf { it.isNotBlank() }?.let { RowNote.Help(it) },
        lead = { Box(Modifier.size(NextSpace.IconDisc), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Outlined.QueueMusic, null, tint = NextColors.Text3) } }) {
        IconButton({ move(-1) }, enabled = canUp) { Icon(Icons.Rounded.KeyboardArrowUp, up, tint = if (canUp) NextColors.Text2 else NextColors.Disabled) }
        IconButton({ move(1) }, enabled = canDown) { Icon(Icons.Rounded.KeyboardArrowDown, down, tint = if (canDown) NextColors.Text2 else NextColors.Disabled) }
        IconButton({ lock(!locked) }, Modifier.testTag("dj-lock-$i")) {
            Icon(if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, lockWord, tint = if (locked) NextColors.Int else NextColors.Text3)
        }
    }
}

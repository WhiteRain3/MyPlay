package net.prototux.aare.ui.phone.next

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.host.CarRuntime
import net.prototux.aare.ui.car.myplay.Dial
import net.prototux.aare.ui.car.myplay.DialSlot
import net.prototux.aare.ui.car.myplay.DialTarget
import net.prototux.aare.ui.car.myplay.KEY_DIAL
import net.prototux.aare.ui.car.myplay.dialLabel
import net.prototux.aare.ui.car.myplay.myplayDial

/** DE-1: a slot's name on the phone and its icon (the pad's arrow; the push for the middle). */
private val SLOTS: List<Triple<DialSlot, Int, ImageVector>> = listOf(
    Triple(DialSlot.UP, R.string.next_dial_up_label, Icons.Rounded.KeyboardArrowUp),
    Triple(DialSlot.RIGHT, R.string.next_dial_right_label, Icons.AutoMirrored.Rounded.ArrowForward),
    Triple(DialSlot.DOWN, R.string.next_dial_down_label, Icons.Rounded.KeyboardArrowDown),
    Triple(DialSlot.LEFT, R.string.next_dial_left_label, Icons.AutoMirrored.Rounded.ArrowBack),
    Triple(DialSlot.CENTRE, R.string.next_dial_centre_label, Icons.Rounded.RadioButtonChecked),
)

/**
 * The apps a place can open, with the ids the car's app grid gives them (CarRuntime's carId, mediaId,
 * messagingId, standaloneId) and their labels. Hidden apps and MyPlay's own audiobooks (a target of
 * its own) are left out.
 */
internal fun dialApps(ctx: Context, l: Lists, hidden: Set<String>, standalone: Boolean, allowed: Set<String>): List<Pair<String, String>> {
    // hidden_apps holds package names (the built-ins aside), as CarRuntime.applyApps reads it: filter by package.
    val car = l.carApps.filter { it.packageName !in hidden }.map { CarRuntime.carId(it) to it.label }
    val media = l.media.filter { it.packageName != ctx.packageName && it.packageName !in hidden }.map { CarRuntime.mediaId(it.packageName) to it.label }
    val messaging = l.messaging.filter { it.packageName !in hidden }.map { CarRuntime.messagingId(it.packageName) to it.label }
    val phone = if (standalone) allowed.filter { it !in hidden }.sorted().map { CarRuntime.standaloneId(it) to appLabel(ctx, it) } else emptyList()
    return (car + media + messaging + phone).distinctBy { it.first }
}

/** A place's name: an app by its label once [apps] are known, [loading] until then (never "Missing app" early). */
internal fun dialTargetName(ctx: Context, t: DialTarget, apps: List<Pair<String, String>>?, loading: String): String = when {
    t !is DialTarget.App -> dialLabel(ctx, t)
    apps == null -> loading
    else -> dialLabel(ctx, t, apps.firstOrNull { it.first == t.appId }?.second)
}

/**
 * Car › Dial (DE-1): what each place of ORBIT's dial opens (up, right, down, left and the push): a
 * world, Audiobooks, the lyrics, home, an app or nothing. Two places can swap; Reset puts the dial
 * back as it was. Saved at once; the car follows (as its own Settings rows do).
 */
@Composable
fun NextDialPage() {
    val ctx = LocalContext.current
    val settings = remember { Settings(ctx) }
    val dial by rememberSetting(KEY_DIAL) { myplayDial }
    val hidden by rememberSetting("hidden_apps") { hiddenApps }
    val standalone by rememberSetting("standalone_apps") { standaloneApps }
    val allowed by rememberSetting("standalone_app_pkgs") { standaloneAppPackages }
    val lists by produceState<Lists?>(null) { value = loadLists(ctx) }
    val apps = remember(lists, hidden, standalone, allowed) { lists?.let { dialApps(ctx, it, hidden, standalone, allowed) }.orEmpty() }
    // Until the lists arrive an app can't be named: "Loading…", not dialLabel's "Missing app".
    val loading = stringResource(R.string.next_dial_loading_label)
    fun nameOf(t: DialTarget): String = dialTargetName(ctx, t, lists?.let { apps }, loading)
    var swapping by rememberSaveable { mutableStateOf(false) }
    var first by rememberSaveable { mutableStateOf<String?>(null) }
    var resetting by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-car/dial"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { NextNote(stringResource(R.string.next_dial_note_help)) }
        item {
            NextCard {
                SLOTS.forEachIndexed { i, (slot, name, icon) ->
                    if (i > 0) NextDivider()
                    val current = dial[slot] ?: DialTarget.Nothing
                    val label: (DialTarget) -> String = ::nameOf
                    val targets = Dial.choices(apps.map { it.first }).let { if (current in it) it else it + current }
                    NextPickerRow(
                        stringResource(name), targets.map { Choice(it.id, label(it)) }, current.id,
                        { id -> DialTarget.byId(id)?.let { settings.myplayDial = dial + (slot to it) } },
                        default = Dial.DEFAULT[slot]?.id, icon = icon,
                    )
                }
            }
        }
        item {
            NextCard {
                NextRow(stringResource(R.string.next_dial_swap_label), icon = Icons.Rounded.SwapVert,
                    note = RowNote.Help(stringResource(R.string.next_dial_swap_help)), onClick = { first = null; swapping = true }, role = Role.Button)
            }
        }
        item {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                NextButton(stringResource(R.string.next_dial_reset_label), { resetting = true }, kind = ButtonKind.GHOST, small = true,
                    enabled = !Dial.DEFAULT.all { (s, t) -> dial[s] == t })
            }
        }
    }
    if (swapping) NextSheet(stringResource(R.string.next_dial_swap_label), { swapping = false }, sub = stringResource(R.string.next_dial_swap_help)) {
        NextCard {
            SLOTS.forEachIndexed { i, (slot, name, icon) ->
                if (i > 0) NextDivider(16.dp)
                NextRow(
                    stringResource(name), icon = icon, role = Role.Button,
                    note = RowNote.Help(nameOf(dial[slot] ?: DialTarget.Nothing)),
                    onClick = {
                        val a = first?.let { id -> DialSlot.entries.firstOrNull { it.id == id } }
                        when {
                            a == null -> first = slot.id
                            a == slot -> first = null
                            else -> { settings.myplayDial = Dial.swap(dial, a, slot); first = null; swapping = false }
                        }
                    },
                ) { if (first == slot.id) Icon(Icons.Rounded.Check, null, tint = NextColors.Int) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    if (resetting) NextConfirm(
        stringResource(R.string.next_dial_reset_label), stringResource(R.string.next_dial_reset_info), stringResource(R.string.next_dial_reset_label),
        onConfirm = { settings.myplayDial = Dial.DEFAULT; resetting = false }, onDismiss = { resetting = false },
    )
}

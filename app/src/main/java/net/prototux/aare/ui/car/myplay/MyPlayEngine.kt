package net.prototux.aare.ui.car.myplay

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import net.prototux.aare.R
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import net.prototux.aare.dj.plays
import android.os.SystemClock
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.derivedStateOf
import net.prototux.aare.media.MediaLibrary
import net.prototux.aare.media.SEEK_PENDING_MS
import net.prototux.aare.media.SEEK_STEP_MS
import net.prototux.aare.media.nextSeek
import net.prototux.aare.media.seekConfirmed
import net.prototux.aare.car.SpeedFeed
import net.prototux.aare.car.SpeedReading
import net.prototux.aare.car.SpeedSourceMode
import net.prototux.aare.host.LocalSkinMapFilter
import net.prototux.aare.host.templates.LocalMapCovers
import net.prototux.aare.host.templates.MapCoverRegistry
import net.prototux.aare.host.templates.coversMap
import net.prototux.aare.ui.car.rememberCanEnd
import net.prototux.aare.ui.car.CarActions
import net.prototux.aare.ui.car.CarAppEntry
import net.prototux.aare.ui.car.CarAppKind
import net.prototux.aare.ui.car.CarFocusVisibility
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarNotice
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.car.LocalMapTapIsKnobStop
import net.prototux.aare.ui.car.GestureLineOverlay
import net.prototux.aare.ui.car.Wallpaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.prototux.aare.car.LimitWhy
import net.prototux.aare.car.LimitFile

/**
 * MyPlay (plan phase N): the engine of MyPlay's own car screen, drawn by a [MyPlaySkin].
 *
 * The home screen: the maps app's picture (or the wallpaper) behind, the skin's slots on top, the
 * world chooser over it. N2: the knob and the pad move a ring between the home's stops through
 * [FocusGraph] (the engine keeps which stop has the ring, not Compose's focus): the turn (a push
 * opens the maps app), the hub (opens the chooser) and the song (opens the music app). In the
 * chooser a turn or left and right move the choice, a push enters; Back goes up. The Apps world
 * opens the app grid until it draws its own (N6), so the knob always has a way out (N1-1).
 *
 * N3: the slots tell the maps app what they cover ([MyPlaySkin.coversMap]), so it keeps its
 * arrow in the free part, and the skin may suggest a map colour filter ([SkinTokens.mapFilter]).
 * A slot that is not drawn (no route yet) covers nothing until it appears.
 *
 * Every other screen is still the "map behind" layout's until the chunks after N2 replace them.
 * Shown while myplay_engine_preview is on: N10 made it the default (ORBIT), older layouts still choosable.
 */
@Composable
internal fun MyPlayEngineShell(
    state: CarUiState,
    actions: CarActions,
    appContent: @Composable (CarAppEntry, Modifier) -> Unit,
    navMap: @Composable (CarAppEntry, Modifier) -> Unit,
    overlay: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    skin: MyPlaySkin = net.prototux.aare.ui.car.myplay.orbit.OrbitSkin,
    sources: EngineSources = LocalEngineSources.current ?: LocalContext.current.let { c -> remember(state, actions) { EngineSources.of(state, actions, c) } },
) {
    // TH-1, TH-1a: ORBIT takes the owner's theme from this engine's own state (other skins and the default theme: its own).
    val themed = remember(state.theme, state.orbitThemed, skin.id) {
        if (skin.id == net.prototux.aare.ui.car.myplay.orbit.OrbitSkin.id && state.orbitThemed) net.prototux.aare.ui.car.myplay.orbit.Orbit.Themed.from(state.theme) else null
    }
    CompositionLocalProvider(net.prototux.aare.ui.car.myplay.orbit.LocalOrbitThemed provides themed) {
        EngineShellThemed(state, actions, appContent, navMap, overlay, modifier, skin, sources)
    }
}

@Composable
private fun EngineShellThemed(
    state: CarUiState,
    actions: CarActions,
    appContent: @Composable (CarAppEntry, Modifier) -> Unit,
    navMap: @Composable (CarAppEntry, Modifier) -> Unit,
    overlay: @Composable (Modifier) -> Unit,
    modifier: Modifier,
    skin: MyPlaySkin,
    sources: EngineSources,
) {
    // O3: kept while an app has the screen (the rest of the engine is not), so Back comes back to it.
    val memory = remember { EngineMemory() }
    if (state.screen != CarScreen.Dashboard) {
        // F1: a full-screen app (or the app grid) in MyPlay's own frame, not the old layout's.
        MyPlayAppFrame(state, actions, appContent, navMap, overlay, modifier, skin, sources, memory)
        return
    }
    // O3: a skin without a rail comes back from an app to where it was; Home asked for (the Menu
    // button, Back held) is the plain home; a new language, or a skin with a rail, starts afresh.
    val keeps = !skin.appRail
    remember(skin.id) { if (memory.skinId != skin.id || state.engineHomeAsked || !keeps) memory.reset(skin.id); true }
    // N13: a new language starts afresh (a hand has no dial to be in).
    val hand = skin.hand
    val model = remember(skin.id) { memory.model(hand, skin.dial, skin.dialCentre) }
    val tokens = skin.tokens(state.night)
    val context = LocalContext.current
    // ET-1: with a route, the minute ticks over (an arrival worked out as now plus the time left moves on).
    val minute by produceState(System.currentTimeMillis() / 60_000, state.trip != null) {
        while (state.trip != null) {
            delay(60_000 - System.currentTimeMillis() % 60_000)
            value = System.currentTimeMillis() / 60_000
        }
    }
    val nowMs = remember(minute, state.trip) { System.currentTimeMillis() }
    // KA-3 (#8): the arrival time as the phone writes times (AM/PM on 12 h), like the maps app's trip card.
    val plain = HomeSlots.from(state, { CarWords.arrival(context, it) }, nowMs)
    // N5: the trip's progress, from the longest distance left seen on this route. N5-4: a new
    // destination is a new route even when navigation never ended (compared only, never logged).
    val destination = state.trip?.destinations?.firstOrNull()?.let { it.name?.toString() to it.address?.toString() }
    var longest by remember(destination) { mutableStateOf<Double?>(null) }
    val left = state.trip?.destinationTravelEstimates?.firstOrNull()?.remainingDistance?.let { TripProgress.meters(it.displayDistance, it.displayUnit) }
    val routeOn = state.trip != null
    val (seen, progress) = TripProgress.update(longest.takeIf { routeOn }, left)
    LaunchedEffect(seen, routeOn) { longest = if (routeOn) seen else null }
    // Lanes (LN-1): those the maps app's turn card hands over (LocalLaneSink), else the trip's own.
    var templateLanes by remember { mutableStateOf(LaneSet.NONE) }
    val laneSink: (LaneSet) -> Unit = remember { { l -> templateLanes = l } }
    // Look C (18, 19): the maps app's message (arrived, recalculating) takes the turn's place.
    var navMessage by remember { mutableStateOf<NavMessage?>(null) }
    val messageSink: (NavMessage?) -> Unit = remember { { m -> navMessage = m } }
    val shownMessage = navMessage.takeIf { skin.drawsNavMessages }
    // LY-2: the line sung and the next by the song on the home, while parked (the same gate as the lyrics view).
    // DJ: its screen shows the songs itself: no song corner and no lyrics card under it.
    val djOpen = state.djOpen
    // The two decks (parked only) have the whole screen: no turn, hub, clock or speed over them.
    var decksUp by remember { mutableStateOf(false) }
    // Its list of songs needs the clock's corner; the turn and the speed stay.
    var djListUp by remember { mutableStateOf(false) }
    // DJ-5: Auto DJ's place at the top of the home, while it is what the player shows. Read here in whole seconds and
    // steps only: its state changes four times a second, and each change drawn is a frame for the car.
    val dj = djControls()
    val djNow = dj.state.collectAsState()
    val djHold = remember(dj) { DjHomeHold(dj) }
    val djPlays by remember(dj) { derivedStateOf { djNow.value.plays(sources.music.nowPlaying?.appId, context.packageName) } }
    val djOnHome = djPlays && state.djHome != net.prototux.aare.dj.DjHome.OFF
    val djView by remember(dj) {
        derivedStateOf {
            val s = djNow.value
            val turn = s.now?.number
            if (djHold.choosing) djHold.view(s)
            else DjStrip.of(s, state.djHome, parked = state.videoParked, fresh = turn != null && turn != djHold.seen, docked = djHold.docked)
        }
    }
    val djNext by remember(dj) { derivedStateOf { djNow.value.next?.song?.title } }
    val djMixAt by remember(dj) { derivedStateOf { DjView.markOf(djNow.value)?.let { (it * 400).roundToInt() / 400f } } }
    // A new song shows for a moment once the mix into it is over.
    val djTurn by remember(dj) { derivedStateOf { djNow.value.let { if (it.mixing) null else it.now?.number } } }
    LaunchedEffect(djTurn) { val n = djTurn ?: return@LaunchedEffect; if (n != djHold.seen) { delay(DJ_NEW_MS); djHold.seen = n } }
    LaunchedEffect(djHold.docked) { if (djHold.docked) { delay(DJ_NEW_MS); djHold.docked = false } }
    val homeLyricsOn = !djOpen && sources.lyrics.homeOn && sources.lyrics.allowed && plain.song != null
    val homeLyric = homeLyricOf(if (homeLyricsOn) sources.lyrics.state() else null, sources.music.nowPlaying)
    // LY-3: the lines go on a card of their own at the top; the song keeps its title and artist.
    val lyricCard = homeLyric?.let { l -> plain.song?.let { s -> HomeLyricCard(l, s.art, s.title + "\u0000" + s.subtitle) } }
    val slots = plain.copy(
        song = plain.song?.takeIf { !djOpen },
        trip = plain.trip?.copy(progress = progress),
        turn = shownMessage?.asTurn()
            ?: plain.turn?.let { t ->
                LaneHints.pick(LaneSet(t.lanes, t.lanesImage), templateLanes).let { l ->
                    if (l.hints == t.lanes && l.image == t.lanesImage) t else t.copy(lanes = l.hints, lanesImage = l.image)
                }
            },
    )
    // The home's stops and where they are, as the slots report them.
    val boxes = remember { mutableStateMapOf<String, FocusGraph.Box>() }
    var chosen by memory.chosen
    // N8: a call. While it rings it takes the knob and the pad; in a call its strip is on the home.
    val call = sources.calls.call
    val canEnd = rememberCanEnd()
    val ringing = call?.ringing == true
    val callBoxes = remember { mutableStateMapOf<String, FocusGraph.Box>() }
    var callChosen by remember(call?.sinceMs) { mutableStateOf(CALL_ANSWER) }
    val callActions: Map<String, () -> Unit> = buildMap {
        if (ringing) {
            put(CALL_ANSWER, sources.calls::answer)
            if (canEnd) put(CALL_DECLINE, sources.calls::end)
        }
    }
    // R5: the ring starts on Answer, so a push answers.
    val callRing = callChosen.takeIf { it in callActions } ?: CALL_ANSWER
    // N8: the newest notice, for a few seconds; on the home its actions and Dismiss are stops.
    val notice = sources.notifications.notices.firstOrNull()
    LaunchedEffect(notice?.key) {
        if (notice != null) {
            delay(NOTICE_SHOW_MS)
            sources.notifications.dismiss(notice)
        }
    }
    // AL-1: the maps app's alert on the home, drawn by the skin in its own place (when it draws them).
    var mapAlert by remember { mutableStateOf<MapAlert?>(null) }
    // SH-1: where the clock and status column is, for the shade that hugs it.
    var statusBox by remember { mutableStateOf<FocusGraph.Box?>(null) }
    val alertSink: (MapAlert?) -> Unit = remember { { a -> mapAlert = a } }
    val homeAlert = mapAlert.takeIf { skin.drawsMapAlerts && model.place == Place.Home }
    // A new alert with buttons takes the ring onto its last one (usually Close), so a push meant for
    // something else only answers the alert.
    // AL-2: and when it goes, the ring is back where it was (as after a call, R5-2).
    // Polish #4: a notice with buttons on the home takes the ring as an alert does: onto its first
    // button when the driver just asked for it (Call back), else onto Dismiss, so a push meant for
    // something else only closes it.
    // NR-1: one shared memory of where the ring was before either took it; when one goes while the
    // other is still up, the ring goes to the one still up, and only when both are gone is it back
    // where it was.
    var beforeHold by remember { mutableStateOf<String?>(null) }
    val alertHold = homeAlert?.actions?.lastIndex?.takeIf { it >= 0 }?.let(::mapAlertStop)
    val homeNotice = notice?.takeIf { it.actions.isNotEmpty() && model.place == Place.Home }
    val noticeHold = homeNotice?.let(::noticeRing)
    fun takeRing(stop: String) { if (beforeHold == null) beforeHold = chosen; chosen = stop }
    fun giveRingBack(stillUp: String?) {
        if (stillUp != null) { chosen = stillUp; return }
        beforeHold?.let { chosen = it }
        beforeHold = null
    }
    LaunchedEffect(homeAlert?.key) {
        if (alertHold != null) takeRing(alertHold) else if (homeAlert == null) giveRingBack(noticeHold)
    }
    LaunchedEffect(homeNotice?.key) {
        if (noticeHold != null) takeRing(noticeHold) else giveRingBack(alertHold)
    }
    // N8: the bell (while there are unseen notifications) opens the list over the home.
    val notes = sources.notifications
    var listOpen by remember { mutableStateOf(false) }
    var listChosen by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(model.place) { if (model.place != Place.Home) listOpen = false }
    // N13: the hand's push; set further down, once the worlds' state it resets is declared.
    var openFront: () -> Unit = {}
    // F3: the maps app, or the music app; with none known, the Apps world with those apps (set further down).
    var openMaps: () -> Unit = {}
    var openMusic: () -> Unit = {}
    // F4: the in-call strip opens the Calls world (set further down).
    var openCalls: () -> Unit = {}
    // O1: the music panel over the home, opened by a push on the song (never the music app itself).
    // O1-1: keyed on the skin, so a new language (DECK has no song slot to draw it) starts closed.
    var panelOpen by remember(skin.id) { mutableStateOf(false) }
    var panelChosen by remember(skin.id) { mutableStateOf(PANEL_OPENS_ON) }
    // SB-1: the Sub sheet over the home (the glyph, the dial, a button), while AudiSub reports a sub.
    val sub = state.sub
    var subOpen by remember { mutableStateOf(false) }
    var subChosen by remember { mutableStateOf(SubUi.ARC) }
    // Full bass (or a preset that turns it on) with AudiSub's hold-to-enable: armed by a first push
    // (a 3 s ring draining, a second push applies it), or held by touch (a 1.5 s ring filling).
    var subArmed by remember { mutableStateOf<String?>(null) }
    var subArmLeft by remember { mutableStateOf(0f) }
    var subHold by remember { mutableStateOf<String?>(null) }
    var subHoldProgress by remember { mutableStateOf(0f) }
    var subProblem by remember { mutableStateOf<Int?>(null) }
    var subInputs by remember { mutableIntStateOf(0) }
    val subAccel = remember { SubUi.Accel { android.os.SystemClock.uptimeMillis() } }
    // G-4: the car side takes the knob's push as a plain press while the panel or an alert holds it.
    val knobBusy = panelOpen || homeAlert != null || subOpen || djHold.choosing
    // G-5: cleared when the engine leaves the screen (an app opened over an alert), so the knob's
    // double and triple work in the app.
    DisposableEffect(knobBusy) {
        state.knobBusy = knobBusy
        onDispose { state.knobBusy = false }
    }
    // FP-2: in a list a push selects at once; home, Navigate and Music keep the double and triple.
    val pushSelects = pushSelectsAt(model.place)
    DisposableEffect(pushSelects) {
        state.pushSelects = pushSelects
        onDispose { state.pushSelects = false }
    }
    // O6: the home pad opens things directly while the knob's ring is hidden; a turn shows the ring.
    val padMap = state.homePad
    val padHome = hand == null && HomePad.active(padMap)
    var ringAwake by remember(skin.id) { mutableStateOf(false) }
    // FC-1: Back or Menu hid the home's ring (nothing else open); the next turn or pad key shows it again where it was.
    var ringCleared by remember(skin.id) { mutableStateOf(false) }
    // O11, IH-2: the info-only home only while a pad key opens the dial or the Apps world, so the
    // car's worlds (and Settings, with this switch) are always reachable from the car.
    val infoHome = padHome && state.infoHome && padMap.values.any { it == HomePadAction.DIAL || it == HomePadAction.APPS }
    // IH-1: a ring woken before the info-only home was turned on goes back to sleep.
    LaunchedEffect(infoHome) { if (infoHome) ringAwake = false }
    // DJ-5: Auto DJ has the lyrics' place, and it is there: not on a look without one, nor under a notice or a call.
    val djTop = djOnHome && !djOpen && !decksUp && notice == null && call == null && (skin.lyricsInTopRow && skin.statusInSong && hand == null || skin.lyricsBesideStatus)
    var djRoomy by remember { mutableStateOf(true) }
    val actionsOf: Map<String, () -> Unit> = buildMap {
        if (notes.unseen > 0 && model.place == Place.Home && !listOpen) put(STOP_BELL) { listOpen = true; listChosen = null; notes.markSeen() }
        if (notice != null && model.place == Place.Home) {
            // At most two actions: two fit in the room at the top (a phone's notice can carry more; the
            // rest stay on the phone, and in the notifications list).
            notice.actions.take(2).forEachIndexed { i, (_, run) -> put(noticeActionStop(i)) { run(); sources.notifications.dismiss(notice) } }
            put(NOTICE_DISMISS) { sources.notifications.dismiss(notice) }
        }
        // AL-1: the alert's buttons are home stops, as a notice's are.
        homeAlert?.actions?.forEachIndexed { i, (_, run) -> put(mapAlertStop(i), run) }
        if (call != null && !ringing) {
            put(STOP_CALL) { openCalls() }
            if (canEnd) put(STOP_HANG_UP, sources.calls::end)
        }
        if (slots.turn != null) put(STOP_TURN) { memory.origin = boxes[STOP_TURN]; openMaps() }
        if (hand != null) put(STOP_HUB) { openFront() } else put(STOP_HUB) { model.push() }
        if (slots.song != null && hand == null) put(STOP_SONG) { panelOpen = true; panelChosen = PANEL_OPENS_ON }
        // SB-1: the glyph by the clock opens the Sub sheet.
        // DJ-5: Auto DJ's strip or button opens for the knob; where there is no room for the strip, its page does.
        if (djTop && model.place == Place.Home && !listOpen && !infoHome) put(STOP_DJ) { if (djRoomy) djHold.open() else state.djOpen = true }
        if (sub != null && state.subIndicator && model.place == Place.Home && !listOpen) put(STOP_SUB) { subOpen = true; subChosen = SubUi.ARC }
    }
    // A stop that went away (the song ended) leaves the graph; the ring goes back to the hub.
    val live = boxes.filterKeys { it in actionsOf }
    val ring = chosen.takeIf { it in actionsOf } ?: STOP_HUB
    fun move(to: String?) { if (to != null) chosen = to }
    /**
     * N13: a knob click or a pad left/right on the hand: the next card; past the end, on to the
     * other home stops (as a knob or pad move from the hand), or round to the other end of the
     * hand when there is none (a knob only: the pad just stops).
     */
    fun swing(step: Int, knob: Boolean) {
        val h = hand ?: return
        HandMoves.turn(h, model.front, step)?.let { model.front = it; return }
        val to = if (knob) FocusGraph.knob(live, ring, step)
        else FocusGraph.pad(live, ring, if (step > 0) FocusGraph.Direction.RIGHT else FocusGraph.Direction.LEFT)
        if (to != null && to != STOP_HUB) move(to) else if (knob) model.front = HandMoves.wrap(h, step)
    }
    // N7: the Music world: its stops, which holds the ring, and a pad seek not yet confirmed.
    val music = sources.music
    // LY-1: the Lyrics stop only while parked (the car's word) and with a song.
    val musicPage = MusicPage(slots.song, music.transport, lyrics = sources.lyrics.allowed && slots.song != null)
    var lyricsWanted by remember { mutableStateOf(false) }
    // The Reviewer's low 2: shown only while the gate is open, in the same frame driving starts.
    val lyricsOpen = lyricsWanted && musicPage.lyrics
    // LY-1 (privacy): LRCLIB is asked only while the lyrics are shown, also when the song changes
    // meanwhile; LY-2: the home's lines count as shown, while the home is up with them.
    val lyricsShown = lyricsOpen || (homeLyricsOn && model.place == Place.Home)
    DisposableEffect(lyricsShown) {
        sources.lyrics.viewing(lyricsShown)
        onDispose { sources.lyrics.viewing(false) }
    }
    val lyricsKnob = remember { net.prototux.aare.lyrics.LyricsKnob() }
    var lyricsNudgedAt by remember { mutableStateOf(0L) }
    // LS-1: the ring on the lyrics' Sync button; the Sync mode (a turn moves this route's correction).
    var lyricsOnSync by remember { mutableStateOf(false) }
    var lyricsSyncing by remember { mutableStateOf(false) }
    // LS-1 part 2: the ring on Measure; a measurement running (its cancel); what it found, shown a moment.
    var lyricsOnMeasure by remember { mutableStateOf(false) }
    var measureCancel by remember { mutableStateOf<(() -> Unit)?>(null) }
    var measureRun by remember { mutableStateOf(0) }
    var measureShown by remember { mutableStateOf<net.prototux.aare.lyrics.MeasureShown?>(null) }
    var pausedForMeasure by remember { mutableStateOf(false) }
    val lyricsState = sources.lyrics.state()
    // N7: the music app's library, while it is open inside the Music world.
    var library by remember { mutableStateOf<MediaLibrary?>(null) }
    var libraryRing by remember { mutableStateOf(0) }
    val lib = library
    val libraryKey = lib?.key
    LaunchedEffect(libraryKey) { libraryRing = 0 }
    // Leaving the Music world closes the library.
    LaunchedEffect(model.place) { if (model.place != Place.InWorld(World.MUSIC)) library = null }
    if (lib != null) {
        DisposableEffect(lib) {
            lib.start()
            onDispose { lib.stop() }
        }
        val rowCount = lib.rows.size
        // Near the end of what is loaded: the next page.
        LaunchedEffect(libraryKey, rowCount, libraryRing, lib.loading, lib.end) {
            if (!lib.end && !lib.loading && lib.error == null && libraryRing >= rowCount - 3) lib.loadMore()
        }
    }
    fun openRow(i: Int) {
        val l = library ?: return
        val row = l.rows.getOrNull(i) ?: return
        libraryRing = i
        // A song starts playing: back to now playing, as the app's own screen does.
        if (l.open(row)) library = null
    }
    // N7-1: keyed on the next songs, so boxes of songs that left the queue do not pile up.
    val musicBoxes = remember(music.transport.upNext) { mutableStateMapOf<String, FocusGraph.Box>() }
    var musicChosen by remember { mutableStateOf(MUSIC_OPENS_ON) }
    val musicActions: Map<String, () -> Unit> = buildMap {
        if (musicPage.song != null) {
            put(MUSIC_ART, music::playPause)
            put(MUSIC_PREV, music::previous)
            put(MUSIC_PLAY, music::playPause)
            put(MUSIC_NEXT, music::next)
        }
        // N7: the library drawn by the skin when the app offers one, else the app's own screen.
        put(MUSIC_LIBRARY) { music.library()?.let { library = it } ?: run { memory.origin = musicBoxes[MUSIC_LIBRARY]; openMusic() } }
        if (musicPage.lyrics) put(MUSIC_LYRICS) { lyricsWanted = true }
        for (u in musicPage.transport.upNext) put(upNextStop(u.queueId)) { music.skipTo(u.queueId) }
    }
    val musicRing = musicChosen.takeIf { it in musicActions } ?: if (musicPage.song != null) MUSIC_OPENS_ON else MUSIC_LIBRARY
    // LY-1: driving starts (or the song ends, or the Music world is left): the lyrics close, the music goes on.
    LaunchedEffect(musicPage.lyrics, model.place) { if (!musicPage.lyrics || model.place != Place.InWorld(World.MUSIC)) lyricsWanted = false }
    // LS-1: the lyrics closed: they open again on the lines, not syncing.
    /** LS-1 part 2: the measurement ends (or is stopped): the mic is let go; the song plays on if it was paused for it, unless the car is gone. */
    fun endMeasure(resume: Boolean) {
        measureCancel?.invoke()
        measureCancel = null
        measureRun++
        if (pausedForMeasure && resume && music.nowPlaying?.playing == false) music.playPause()
        pausedForMeasure = false
    }
    fun startMeasure() {
        if (measureCancel != null) return
        val run = ++measureRun
        measureShown = net.prototux.aare.lyrics.MeasureShown.Listening
        // The dispatcher: the song paused meanwhile, so the beeps aren't fighting it; it plays on after.
        if (music.nowPlaying?.playing == true) { music.playPause(); pausedForMeasure = true }
        val cancel = sources.lyrics.measure { r ->
            if (run != measureRun) return@measure
            measureCancel = null
            // Every stop (Back, driving off, the car gone) plays on or not itself (endMeasure, onDispose): a
            // Cancelled never does.
            if (r != net.prototux.aare.lyrics.SyncMeasure.Result.Cancelled && pausedForMeasure && music.nowPlaying?.playing == false) music.playPause()
            pausedForMeasure = false
            measureShown = when (r) {
                is net.prototux.aare.lyrics.SyncMeasure.Result.Measured ->
                    net.prototux.aare.lyrics.MeasureShown.Measured(net.prototux.aare.lyrics.LyricsSync.measured(r.ms, SystemClock.elapsedRealtime()))
                net.prototux.aare.lyrics.SyncMeasure.Result.NotHeard -> net.prototux.aare.lyrics.MeasureShown.NotHeard
                net.prototux.aare.lyrics.SyncMeasure.Result.NoMic -> net.prototux.aare.lyrics.MeasureShown.NoMic
                net.prototux.aare.lyrics.SyncMeasure.Result.Failed -> net.prototux.aare.lyrics.MeasureShown.Failed
                net.prototux.aare.lyrics.SyncMeasure.Result.Cancelled -> null
            }
        }
        if (cancel == null) { endMeasure(resume = true); measureShown = net.prototux.aare.lyrics.MeasureShown.Failed; return }
        measureCancel = cancel
    }
    // LS-1: the lyrics closed (Back, driving off, the song gone): they open again on the lines, not syncing,
    // and a measurement stops (the mic let go), the song playing on.
    LaunchedEffect(lyricsOpen) { if (!lyricsOpen) { lyricsOnSync = false; lyricsSyncing = false; lyricsOnMeasure = false; measureShown = null; endMeasure(resume = true) } }
    // LS-1 part 2: the car gone (the engine leaves): the mic let go; the song isn't started again on the phone.
    // The Reviewer: the run token moves on too, so the stopped run's late result (Cancelled) can't play the song.
    DisposableEffect(Unit) { onDispose { measureCancel?.invoke(); measureCancel = null; measureRun++; pausedForMeasure = false } }
    // A result shows for a while, then the Sync row is back.
    LaunchedEffect(measureShown) { if (measureShown != null && measureShown != net.prototux.aare.lyrics.MeasureShown.Listening) { delay(MEASURE_SHOWN_MS); measureShown = null } }
    /** LY-1: the lyrics and the line sung now, for the knob. */
    fun lyricsNow(): Pair<net.prototux.aare.lyrics.LyricsState.Found?, Int> {
        val f = lyricsState as? net.prototux.aare.lyrics.LyricsState.Found ?: return null to -1
        val p = music.nowPlaying ?: return f to -1
        val pos = net.prototux.aare.lyrics.LyricsClock(p.positionMs, p.updatedAtMs, if (p.playing) 1f else 0f, p.playing, p.durationMs)
            .at(SystemClock.elapsedRealtime())
        // LS-1: the sound is heard later than the player's position by the route's delay.
        val i = if (f.lyrics.synced) net.prototux.aare.lyrics.Lrc.current(f.lyrics, pos, f.offsetMs + net.prototux.aare.lyrics.LyricsSync.offsetMs(SystemClock.elapsedRealtime()))
            else net.prototux.aare.lyrics.Lrc.proportional(f.lyrics, pos, p.durationMs)
        return f to i
    }
    fun lyricsTurn(dir: Int) {
        val (f, i) = lyricsNow()
        // LS-1 part 2: while measuring, the knob waits (Back stops it).
        if (measureCancel != null) return
        // LS-1: syncing, a detent moves the lyrics 25 ms later (clockwise) or earlier, on this route.
        if (lyricsSyncing) { net.prototux.aare.lyrics.LyricsSync.nudge(dir); return }
        // LS-1: Sync, then Measure, are before the first line: turning back reaches them, turning on leaves them.
        if (lyricsOnMeasure) { if (dir > 0) { lyricsOnMeasure = false; lyricsOnSync = true }; return }
        if (lyricsOnSync) { if (dir > 0) lyricsOnSync = false else { lyricsOnSync = false; lyricsOnMeasure = true }; return }
        if (dir < 0 && f?.lyrics?.synced == true && (lyricsKnob.browse ?: i) <= 0 && !lyricsKnob.held) { lyricsOnSync = true; return }
        when (val a = lyricsKnob.turn(dir, SystemClock.uptimeMillis(), f?.lyrics?.lines?.size ?: 0, i)) {
            is net.prototux.aare.lyrics.LyricsKnob.Action.Nudge -> { sources.lyrics.nudge(a.deltaMs); lyricsNudgedAt = SystemClock.uptimeMillis() }
            else -> Unit
        }
    }
    fun lyricsPushUp() {
        val (f, i) = lyricsNow()
        // LS-1 (the Reviewer): only the song's own offset (the file against the recording); the route's delay is
        // after the player, so seeking by it would cut the line's start. The lines wait for it as they show.
        val a = lyricsKnob.pushUp(f?.lyrics, i, f?.offsetMs ?: 0)
        if (a is net.prototux.aare.lyrics.LyricsKnob.Action.Seek && music.transport.canSeek) music.seekTo(a.ms)
    }
    var pendingSeek by remember { mutableStateOf<Long?>(null) }
    val np = music.nowPlaying
    // R5-9: the player's report confirms the seek; R5-4: or it stops counting after a while.
    LaunchedEffect(np?.positionMs, np?.updatedAtMs) { if (np != null && seekConfirmed(pendingSeek, np.positionMs)) pendingSeek = null }
    LaunchedEffect(pendingSeek) { if (pendingSeek != null) { delay(SEEK_PENDING_MS); pendingSeek = null } }
    fun seek(forward: Boolean) {
        val p = music.nowPlaying ?: return
        val now = if (p.playing) p.positionMs + (SystemClock.elapsedRealtime() - p.updatedAtMs).coerceAtLeast(0) else p.positionMs
        val target = nextSeek(pendingSeek, now, p.durationMs, if (forward) SEEK_STEP_MS else -SEEK_STEP_MS)
        pendingSeek = target
        music.seekTo(target)
    }
    // O1: the music panel's stops: the progress bar (left and right seek there, R5-5), previous,
    // play/pause, next, and the music app as one stop among them.
    // DJ-5: the song playing, when Auto DJ has it too; looked for only while the panel is open.
    val djAsk = music.nowPlaying?.takeIf { panelOpen && !djPlays && it.durationMs > 0 }
    val djSame by produceState<net.prototux.aare.dj.DjSong?>(null, dj, djAsk?.title, djAsk?.subtitle, djAsk?.durationMs) {
        value = null
        value = djAsk?.let { p -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { dj.find(p) }.getOrNull() } }
    }
    val panelBoxes = remember { mutableStateMapOf<String, FocusGraph.Box>() }
    val panelActions: Map<String, () -> Unit> = buildMap {
        if (musicPage.transport.canSeek) put(PANEL_SEEK, music::playPause)
        put(PANEL_APP) { panelOpen = false; memory.origin = panelBoxes[PANEL_APP]; openMusic() }
        put(PANEL_PREV, music::previous)
        put(PANEL_PLAY, music::playPause)
        put(PANEL_NEXT, music::next)
        // DJ-5: the same song at the same place, from its file; the other player stops for it.
        djSame?.let { s -> put(PANEL_DJ) { panelOpen = false; chosen = STOP_SONG; music.nowPlaying?.let { dj.goOnWith(s, it) } } }
    }
    val panelRing = panelChosen.takeIf { it in panelActions } ?: PANEL_OPENS_ON.takeIf { it in panelActions } ?: PANEL_PLAY
    // The song ended, or the home was left: the panel closes.
    LaunchedEffect(model.place, slots.song == null, hand) { if (model.place != Place.Home || slots.song == null || hand != null) panelOpen = false }
    // O2: a panel over the map (the music panel, the dial) closes by itself after the driver's
    // chosen time without a knob, pad or touch input; any input starts the time again. The ring
    // goes back to where it was on the home (the song, the hub). Real screens never close so.
    var inputs by remember { mutableIntStateOf(0) }
    val transient = panelOpen || model.place is Place.Chooser
    val idleMs = PanelTimeout.ms(state.panelTimeoutS)
    LaunchedEffect(transient, inputs, idleMs) {
        if (!transient || idleMs == null) return@LaunchedEffect
        delay(idleMs)
        if (panelOpen) { panelOpen = false; chosen = STOP_SONG }
        if (model.place is Place.Chooser) model.back()
    }
    // O6: the ring hides again after the panel time without input (8 s when panels never close).
    LaunchedEffect(ringAwake, inputs, idleMs) {
        if (!ringAwake) return@LaunchedEffect
        delay(idleMs ?: 8_000L)
        ringAwake = false
    }
    // HN-2 (the owner's hints C): the hints round the hub wake on any press, knob turn or touch and
    // fade after the panel time without input (8 s when panels never close), as the ring does.
    var hintsAwake by remember(skin.id) { mutableStateOf(false) }
    LaunchedEffect(inputs) { if (inputs > 0) hintsAwake = true }
    LaunchedEffect(hintsAwake, inputs, idleMs) {
        if (!hintsAwake) return@LaunchedEffect
        delay(idleMs ?: 8_000L)
        hintsAwake = false
    }
    fun padPanel(dir: FocusGraph.Direction) {
        val sideways = dir == FocusGraph.Direction.LEFT || dir == FocusGraph.Direction.RIGHT
        if (panelRing == PANEL_SEEK && sideways) seek(dir == FocusGraph.Direction.RIGHT)
        else FocusGraph.pad(panelBoxes.filterKeys { it in panelActions }, panelRing, dir)?.let { panelChosen = it }
    }
    fun padMusic(dir: FocusGraph.Direction) {
        val sideways = dir == FocusGraph.Direction.LEFT || dir == FocusGraph.Direction.RIGHT
        // R5-5: on the artwork (it carries the progress bar) left and right seek; up, down and the knob leave it.
        if (musicRing == MUSIC_ART && sideways && musicPage.transport.canSeek) seek(dir == FocusGraph.Direction.RIGHT)
        else FocusGraph.pad(musicBoxes.filterKeys { it in musicActions }, musicRing, dir)?.let { musicChosen = it }
    }
    // N8: the Calls world: recent calls, then favourites, then the phone app; loaded when entered,
    // and again after a call.
    val inCalls = model.place == Place.InWorld(World.CALLS)
    val phone = sources.phone
    val phoneData by produceState<Pair<List<PhoneEntry>, List<PhoneEntry>>?>(null, inCalls, call == null) {
        value = if (inCalls && phone.permitted) runCatching { phone.recents() to phone.favourites() }.getOrNull() ?: (emptyList<PhoneEntry>() to emptyList()) else null
    }
    val phoneEntries: List<PhoneEntry> = phoneData?.let { (r, f) -> r + f.filter { fav -> r.none { it.number == fav.number } } }.orEmpty()
    val phoneRecents = phoneData?.first?.size ?: 0
    val phoneRows: List<PhoneRow> = phoneEntries.mapIndexed { i, e ->
        PhoneRow(e.name.ifBlank { e.number }, e.detail, when { i >= phoneRecents -> PhoneRow.Kind.FAVOURITE; e.missed -> PhoneRow.Kind.MISSED; else -> PhoneRow.Kind.RECENT })
    } + PhoneRow(stringResource(R.string.myplay_phone_app), "", PhoneRow.Kind.PHONE_APP)
    // P-1: the ring stays on a person (their number), not a row number: the list reloads after a
    // call with the newest one on top, and a push must never call whoever moved into the row.
    val phoneKeys: List<String> = phoneEntries.map { "tel:${it.number}" } + PHONE_APP_KEY
    var phoneChosen by remember { mutableStateOf<String?>(null) }
    val phoneIndex = phoneKeys.indexOf(phoneChosen).takeIf { it >= 0 } ?: 0
    fun movePhone(to: Int) { phoneChosen = phoneKeys[to.coerceIn(0, phoneKeys.size - 1)] }
    val phoneIndexNow by rememberUpdatedState(phoneIndex)
    // OW-2: on a wheel (ORBIT), a tap on a row that is not ringed only brings it to the middle; a second tap runs it.
    val tapRingsFirst = skin.tapRingsFirst
    val currentPhoneKeys by rememberUpdatedState(phoneKeys)
    val currentPhoneEntries by rememberUpdatedState(phoneEntries)
    /** Calls the entry with [key] as the screen shows it now (or opens the phone app). */
    fun openPhone(key: String) {
        phoneChosen = key
        if (key == PHONE_APP_KEY) { phone.open(); return }
        currentPhoneEntries.firstOrNull { "tel:${it.number}" == key }?.let(phone::call)
    }
    // #5: the Navigate world's list: the maps app (row 0), then Home and the saved places.
    var placeRing by remember { mutableIntStateOf(0) }
    val placeCount = state.navPlaces.size + 1
    fun goToPlace(i: Int) {
        val dest = state.navPlaces.getOrNull(i - 1)
        // Like the maps app from the dial: Back from it comes home.
        model.place = Place.Home
        memory.origin = null
        if (dest == null) openMaps() else actions.navigateTo(dest.address)
    }
    // N9: the Car world: the car's data to read; the ring stays on a line (its label) as values change.
    var carChosen by remember { mutableStateOf<String?>(null) }
    val carLines = if (model.place == Place.InWorld(World.CAR)) sources.carLines() else emptyList()
    val carLabels = carLines.map { it.first }
    // N9: the Settings world: read again after each change; the ring stays on a setting (its id).
    var settingsVersion by remember { mutableStateOf(0) }
    val inSettings = model.place == Place.InWorld(World.SETTINGS)
    // S-3: also read again when the car starts or stops (passenger mode's note follows at once).
    // CR-1 (the dispatcher): a skin whose dial leaves Car out (ORBIT) offers it as Settings' first row.
    // KA-3 (#6): named for what it opens, so it doesn't read as the Car page itself.
    val carRowTitle = stringResource(R.string.myplay_setting_car_data)
    val carRow = skin.dial?.takeIf { World.CAR !in it }?.let { SettingItem.Open(SETTING_CAR, carRowTitle) { model.enterFrom(World.CAR); carChosen = null } }
    // KA-3 (#6): Blackout is an action, not a setting: it stays on the dial and the Buttons, not in this list.
    // KA-3 (#5): the rows in their parts (Screen, Driving, Sound and messages, Dial).
    val settingItems = remember(inSettings, settingsVersion, sources.settings, state.drivingRestricted, carRow != null) {
        if (inSettings) SettingLook.ordered(listOfNotNull(carRow) + sources.settings.items()) { it.id } else emptyList()
    }
    var settingChosen by remember { mutableStateOf<String?>(null) }
    val settingIndex = settingItems.indexOfFirst { it.id == settingChosen }.takeIf { it >= 0 } ?: 0
    val settingIndexNow by rememberUpdatedState(settingIndex)
    val currentSettings by rememberUpdatedState(settingItems)
    fun changeSetting(id: String) {
        settingChosen = id
        when (val item = currentSettings.firstOrNull { it.id == id }) {
            // S-1: a switch that cannot be turned on now (passenger mode while moving) stays off.
            is SettingItem.Toggle -> if (item.on || item.canTurnOn) item.set(!item.on) else return
            is SettingItem.Choice -> if (item.options.isNotEmpty()) item.select(item.next)
            is SettingItem.Open -> { item.open(); return }
            null -> return
        }
        settingsVersion++
    }
    // N6: the Apps world: which app holds the ring (over all pages), and where this page's discs are.
    // F2-1: the page on screen was opened from an Apps tile (Back returns to the Apps world). Any
    // other way out of it forgets that: home, the dial, another world.
    var fromApps by memory.fromApps
    // F3: the Apps world opened as a fallback shows only the kinds asked for (maps apps, music apps).
    var appsKinds by memory.appsKinds
    LaunchedEffect(model.place) { if (model.place != Place.InWorld(World.APPS)) appsKinds = null }
    LaunchedEffect(model.place, listOpen) {
        val p = model.place
        val onTilePage = (p is Place.InWorld && p.world in setOf(World.SETTINGS, World.CAR, World.CALLS)) || (p == Place.Home && listOpen)
        if (!onTilePage && p != Place.InWorld(World.APPS)) fromApps = false
    }
    val apps = sources.apps.apps.let { all -> appsKinds?.let { k -> all.filter { it.kind in k }.ifEmpty { null } } ?: all }
    val perPage = skin.appsPerPage
    var appRing by memory.appRing
    val appIndex = appRing.coerceIn(0, (apps.size - 1).coerceAtLeast(0))
    val page = AppsPages.pageOf(appIndex, perPage)
    val pageApps = apps.drop(page * perPage).take(perPage)
    val appBoxes = remember(page) { mutableStateMapOf<String, FocusGraph.Box>() }
    fun padApps(dir: FocusGraph.Direction) {
        // N6-3: before this page is laid out there is nothing to move to: wait rather than turn the page.
        if (appBoxes.isEmpty()) return
        val next = FocusGraph.pad(appBoxes, appIndex.toString(), dir)?.toIntOrNull()
        val pages = AppsPages.pages(apps.size, perPage)
        appRing = when {
            next != null -> next
            // Off the right or left edge: the next or the previous page.
            dir == FocusGraph.Direction.RIGHT && page + 1 < pages -> (page + 1) * perPage
            dir == FocusGraph.Direction.LEFT && page > 0 -> page * perPage - 1
            else -> appIndex
        }
    }
    // DE-1: the owner's dial: the ring's place (the middle when it opens), and what each place opens.
    var dialRing by remember { mutableStateOf(DialSlot.CENTRE) }
    LaunchedEffect(model.place is Place.Chooser) { if (model.place is Place.Chooser) dialRing = DialSlot.CENTRE }
    /** A world just entered starts with its ring on its first stop. */
    fun freshWorld(w: World) {
        when (w) {
            World.APPS -> appRing = 0
            World.MUSIC -> musicChosen = MUSIC_OPENS_ON
            World.CALLS -> phoneChosen = null
            World.SETTINGS -> settingChosen = null
            World.CAR -> carChosen = null
            World.NAVIGATE -> placeRing = 0
        }
    }
    /** DE-1: an app on the dial; one no longer on the car leaves the dial up and says so. */
    fun openDialApp(appId: String) {
        val app = state.app(appId)
        if (app == null) actions.say(context.getString(R.string.myplay_dial_not_installed))
        else { model.back(); actions.openApp(app) }
    }
    /** DE-1: what the dial's [slot] opens: a world (Navigate: the maps app), Audiobooks, the lyrics, home, an app, or nothing. */
    fun runDial(slot: DialSlot) {
        when (val t = state.dial[slot] ?: DialTarget.Nothing) {
            is DialTarget.Of -> if (t.world == World.NAVIGATE) { model.back(); memory.origin = null; openMaps() } else { model.choose(t.world); freshWorld(t.world) }
            // An app no longer there leaves the dial up and says so (the Reviewer: not a silent drop to home).
            DialTarget.Audiobooks -> openDialApp("media:${context.packageName}")
            // The lyrics open in the Music world while parked (their own gate); moving, the Music world.
            DialTarget.Lyrics -> { model.choose(World.MUSIC); freshWorld(World.MUSIC); lyricsWanted = true }
            DialTarget.Home -> model.back()
            is DialTarget.App -> openDialApp(t.appId)
            // BO-1: the dial closes, then the screen goes dark (the next input wakes it to the home).
            DialTarget.Blackout -> { model.back(); actions.blackout() }
            DialTarget.Sub -> { model.back(); if (state.sub != null) state.subSheetAsked = true else actions.say(context.getString(R.string.myplay_sub_none)) }
            DialTarget.SubToggle -> { model.back(); actions.toggleSub() }
            DialTarget.Dj -> { model.back(); state.djOpen = true }
            DialTarget.Nothing -> Unit
        }
    }
    // N13: the hand's push. Navigate is the maps app itself (as on the dial, N9); the others open their world.
    openFront = {
        val w = model.front
        if (w == World.NAVIGATE) openMaps() else { model.enter(w); freshWorld(w) }
    }
    // F4, the owner's first drive: in a call, the strip opens the Calls world (recent calls,
    // favourites, the phone app last), not the phone app itself.
    openCalls = { model.enter(World.CALLS); freshWorld(World.CALLS) }
    // F4: a world the car runtime asks for (a call placed from an app opens the Calls world).
    val openWorld = state.engineOpenWorld
    LaunchedEffect(openWorld) {
        val w = World.entries.firstOrNull { it.id == openWorld } ?: return@LaunchedEffect
        fromApps = false // F3-1: not opened from an Apps tile, whatever was on screen before
        state.engineOpenWorld = null
        // KA-3 (minor, #21): a Navigate page that would hold only the maps app (no saved places) costs a
        // push for nothing: the maps app opens straight away, as the dial and the home pad already do.
        if (w == World.NAVIGATE && state.navPlaces.isEmpty()) { memory.origin = null; openMaps(); return@LaunchedEffect }
        model.enter(w)
        freshWorld(w)
    }
    /** F3: the Apps world with only apps of [kinds] (all apps when there are none of them). */
    fun showApps(kinds: Set<CarAppKind>) {
        model.enter(World.APPS)
        freshWorld(World.APPS)
        appsKinds = kinds
    }
    // F3, the owner's first drive: with no maps app (or no music app) known, the old app grid opened;
    // now the Apps world does, with the maps apps (or the music apps) to choose from.
    openMaps = {
        if (!sources.picture && state.app(state.homeNavAppId ?: state.activeNavAppId) == null) showApps(setOf(CarAppKind.NAVIGATION))
        else sources.openMaps()
    }
    openMusic = open@{
        // VA-6: a video app playing (YouTube…) opens as the real app on the car, not its media player.
        if (actions.openPlayingOnCar()) return@open
        if (!sources.picture && state.app(state.nowPlaying?.appId ?: state.activeMediaAppId) == null) showApps(setOf(CarAppKind.MEDIA))
        else sources.music.open()
    }
    /**
     * F2, the owner's first drive: an Apps world tile. MyPlay's built-in screens that the engine has
     * its own page for open that page, not the old screen: Settings, the car's data, the phone (the
     * Calls world) and the notifications (the bell's list). Any other app opens full screen (in the
     * engine's frame, F1), the phone's screen and the browser among them.
     */
    fun openTile(app: CarAppEntry) {
        fromApps = app.kind in setOf(CarAppKind.SETTINGS, CarAppKind.CAR_DATA, CarAppKind.PHONE, CarAppKind.NOTIFICATIONS)
        val world = when (app.kind) {
            CarAppKind.SETTINGS -> World.SETTINGS
            CarAppKind.CAR_DATA -> World.CAR
            CarAppKind.PHONE -> World.CALLS
            else -> null
        }
        when {
            world != null -> { model.enter(world); freshWorld(world) }
            app.kind == CarAppKind.NOTIFICATIONS -> {
                model.place = Place.Home
                listOpen = true
                listChosen = null
                notes.markSeen()
            }
            else -> {
                memory.origin = appBoxes[apps.indexOfFirst { it.id == app.id }.toString()]
                sources.apps.open(app)
            }
        }
    }

    // O3-2: Home asked for, here or already on MyPlay's screen (the Menu button at home): the plain
    // home now, and the flag cleared at once, so a later Back from an app is not taken for Home.
    LaunchedEffect(state.engineHomeAsked) {
        if (!state.engineHomeAsked) return@LaunchedEffect
        state.engineHomeAsked = false
        if (!keeps) return@LaunchedEffect
        model.place = Place.Home
        chosen = STOP_HUB
        panelOpen = false
        listOpen = false
        fromApps = false
    }
    // N6-2: taps run what the screen shows now, not what it showed when the tap handler started.
    val currentActions by rememberUpdatedState(actionsOf)
    val currentApps by rememberUpdatedState(apps)
    val currentMusicActions by rememberUpdatedState(musicActions)
    val covers = remember { MapCoverRegistry() }
    // MC-1: the skin's free area, centred or the largest.
    androidx.compose.runtime.SideEffect { covers.centred = skin.mapAreaCentred }
    val focus = remember { FocusRequester() }
    // Not in the phone's picture of the car screen: it must not pull focus into the phone's own UI.
    LaunchedEffect(Unit) { if (!sources.picture) runCatching { focus.requestFocus() } }
    // F2-1: a page opened from an Apps tile goes back to the Apps world, the ring on that tile.
    fun backFromPlace() { if (fromApps && model.place != Place.InWorld(World.APPS)) { fromApps = false; model.enter(World.APPS) } else model.back() }
    // A world's page: Back goes back (not an overlay: Menu keeps its own job there). KA-4: the dial is an overlay.
    BackHandler(enabled = model.place is Place.InWorld) { backFromPlace() }
    net.prototux.aare.ui.car.OverlayBackHandler("dial", enabled = model.place is Place.Chooser) { backFromPlace() }
    net.prototux.aare.ui.car.OverlayBackHandler("notifications", enabled = listOpen) {
        listOpen = false
        if (fromApps) { fromApps = false; model.enter(World.APPS) }
    }
    // The list's rows: one per notification (keyed by it, so new ones arriving do not move the ring), then Clear all.
    val driving = state.drivingRestricted
    val listKeys: List<String> = notes.history.map { "n:${it.key}" } + CLEAR_ALL_KEY
    val listIndex = listKeys.indexOf(listChosen).takeIf { it >= 0 } ?: 0
    val listIndexNow by rememberUpdatedState(listIndex)
    fun runListRow(key: String) {
        listChosen = key
        if (key == CLEAR_ALL_KEY) { notes.clearAll(); listOpen = false; return }
        notes.history.firstOrNull { "n:${it.key}" == key }?.actions?.firstOrNull()?.second?.invoke()
    }
    // O1: Back closes the music panel, the ring back on the song.
    net.prototux.aare.ui.car.OverlayBackHandler("music panel", enabled = panelOpen) { panelOpen = false; chosen = STOP_SONG }
    // Declared later, so it comes first: Back goes up the library, then out of it.
    net.prototux.aare.ui.car.OverlayBackHandler("library", enabled = lib != null) { if (lib?.canGoBack == true) lib.back() else library = null }
    // LY-1: Back closes the lyrics, back to the music screen.
    net.prototux.aare.ui.car.OverlayBackHandler("lyrics", enabled = lyricsOpen) { lyricsWanted = false }
    // LS-1: Back (and a short Menu) leaves the Sync mode first, the lyrics stay; composed after, so it is asked first.
    net.prototux.aare.ui.car.OverlayBackHandler("lyrics sync", enabled = lyricsOpen && lyricsSyncing) { lyricsSyncing = false }
    // LS-1 part 2: Back (or a short Menu) stops a measurement: the mic let go at once, the song playing on.
    net.prototux.aare.ui.car.OverlayBackHandler("lyrics measure", enabled = lyricsOpen && measureCancel != null) { endMeasure(resume = true); measureShown = null }
    // KA-2 (#1, the knob audit): Back on a message card dismisses it, as its Dismiss button does;
    // a second Back goes back as usual. Declared last, so it comes first. (Not while a call rings:
    // that card is the call's.)
    net.prototux.aare.ui.car.OverlayBackHandler("notice", enabled = notice != null && !ringing) { notice?.let { sources.notifications.dismiss(it) } }

    // SB-1: the Sub sheet. A command's answer, if it was not done, shows in the hint line a while.
    fun subDone(r: net.prototux.aare.sub.SubResult) { subProblem = SubUi.problemWords(r) }
    /** Applies a chip: a preset, or Full bass on or off. */
    fun subRun(stop: String) {
        val c = actions.sub() ?: return
        val s = state.sub ?: return
        if (stop == SubUi.BYPASS) c.setBypass(s.bypass != true, ::subDone) else SubUi.presetOf(stop)?.let { c.applyPreset(it, ::subDone) }
    }
    /**
     * A push (or tap) on [stop]: the arc turns the sub on or off; a chip applies at once. Where
     * AudiSub asks for the long press (Full bass on, or a preset that turns it on), the car's keys
     * can't be held (its box sends every key as a quick down and up, G-1), so the dispatcher's
     * deliberate two steps stand in: the first push arms it ("Push again for Full bass", a 3 s ring
     * draining), a second push within the 3 s applies it; a turn, another key, Back or the time
     * running out disarms it. Turning Full bass off is one push. A touch holds for real (1.5 s).
     */
    fun subPush(stop: String) {
        val s = state.sub ?: return
        when {
            subArmed == stop -> { subArmed = null; subRun(stop) }
            stop == SubUi.ARC -> actions.sub()?.setSub(s.subOn != true, ::subDone)
            SubUi.needsHold(s, stop) -> subArmed = stop
            else -> subRun(stop)
        }
    }
    LaunchedEffect(subArmed) {
        if (subArmed == null) { subArmLeft = 0f; return@LaunchedEffect }
        androidx.compose.animation.core.Animatable(1f).animateTo(0f, androidx.compose.animation.core.tween(SubUi.ARM_MS.toInt(),
            easing = androidx.compose.animation.core.LinearEasing)) { subArmLeft = value }
        subArmed = null
    }
    LaunchedEffect(subHold) {
        val stop = subHold ?: run { subHoldProgress = 0f; return@LaunchedEffect }
        // The ring fills on the frame clock; cancelled (another key, Back) it stops where it is.
        androidx.compose.animation.core.Animatable(0f).animateTo(1f, androidx.compose.animation.core.tween(SubUi.HOLD_MS.toInt(),
            easing = androidx.compose.animation.core.LinearEasing)) { subHoldProgress = value }
        subRun(stop)
        subHold = null
    }
    // DJ: Auto DJ's screen over the home. A map alert, a notice with buttons and a call have the knob before it.
    val djHolds = djOpen && model.place == Place.Home && homeAlert == null && homeNotice == null && call == null && !subOpen
    LaunchedEffect(djOpen) { if (djOpen) { model.place = Place.Home; listOpen = false; panelOpen = false; subOpen = false } }
    LaunchedEffect(model.place, listOpen) { if (model.place != Place.Home || listOpen) state.djOpen = false }
    fun closeSub() { subOpen = false; subHold = null; subArmed = null; if (STOP_SUB in currentActions) chosen = STOP_SUB }
    LaunchedEffect(state.subSheetAsked) {
        if (!state.subSheetAsked) return@LaunchedEffect
        state.subSheetAsked = false
        if (state.sub == null) return@LaunchedEffect
        panelOpen = false; listOpen = false
        subOpen = true; subChosen = SubUi.ARC
    }
    // No sub any more (the car or AudiSub went), or a call rings: the sheet closes.
    LaunchedEffect(sub == null, ringing) { if (sub == null || ringing) { subOpen = false; subHold = null; subArmed = null } }
    // SB-2: it closes by itself 8 s after the last input; every detent, push and touch starts that again (not while armed or held).
    LaunchedEffect(subOpen, subInputs, subHold, subArmed) {
        if (!subOpen || subHold != null || subArmed != null) return@LaunchedEffect
        delay(SubUi.IDLE_CLOSE_MS)
        closeSub()
    }
    LaunchedEffect(subProblem) { if (subProblem != null) { delay(3_000); subProblem = null } }
    DisposableEffect(subOpen) {
        state.subSheetOpen = subOpen
        onDispose { state.subSheetOpen = false }
    }
    // DJ-5: an open strip. It closes by itself, for whatever has the screen or the knob before it, and when "next" is asked for.
    fun closeDj() { if (djHold.choosing) { djHold.close(); chosen = STOP_DJ } }
    LaunchedEffect(djHold.choosing, inputs) { if (djHold.choosing) { delay(DJ_CHOOSE_MS); closeDj() } }
    val djGone = !djOnHome || djOpen || model.place != Place.Home || listOpen || panelOpen || subOpen || call != null || homeNotice != null
    LaunchedEffect(djGone) { if (djGone) djHold.close() }
    val djAsked by remember(dj) { derivedStateOf { djNow.value.let { if (it.atOnce) 2 else if (it.asked) 1 else 0 } } }
    LaunchedEffect(djAsked) { if (djAsked > 0) closeDj() }
    val djMixing by remember(dj) { derivedStateOf { djNow.value.mixing } }
    LaunchedEffect(djMixing) { if (djHold.choosing) djHold.ask() }
    net.prototux.aare.ui.car.OverlayBackHandler("auto dj strip", enabled = djHold.choosing) { closeDj() }
    fun djTake() { chosen = STOP_DJ; if (djHold.take()) state.djOpen = true }
    /** Turn, or left and right: another song; push: that one; down: not that one, as in Next up. */
    fun djKey(key: Key, shift: Boolean) {
        when (key) {
            Key.Tab -> djHold.turn(if (shift) -1 else 1)
            Key.DirectionLeft -> djHold.turn(-1)
            Key.DirectionRight -> djHold.turn(1)
            Key.DirectionDown -> djHold.not()
            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> djTake()
            else -> Unit
        }
    }
    // The Full bass countdown ticks only while Full bass is on.
    var subNow by remember { androidx.compose.runtime.mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(sub?.bypass == true) {
        subNow = android.os.SystemClock.elapsedRealtime()
        while (state.sub?.bypass == true) { delay(500); subNow = android.os.SystemClock.elapsedRealtime() }
    }
    // Declared last, so it comes first: Back disarms (or stops a touch hold), else closes the sheet.
    net.prototux.aare.ui.car.OverlayBackHandler("sub sheet", enabled = subOpen) { if (subArmed != null || subHold != null) { subArmed = null; subHold = null } else closeSub() }
    /** The sheet's keys: on the arc, a turn is the bass and a push on or off; the pad goes to the chips. */
    fun subKey(key: Key, shift: Boolean) {
        subInputs++
        val s = state.sub ?: return
        if (subHold != null) { subHold = null; return }
        // Armed: only the second push goes on; anything else (a turn, the pad) disarms and does nothing more.
        if (subArmed != null && key !in SUB_PUSH_KEYS) { subArmed = null; return }
        val chips = SubUi.chipStops(s)
        val onArc = subChosen !in chips
        fun toChips() { if (chips.isNotEmpty()) subChosen = chips.getOrNull(s.activePreset) ?: chips.first() }
        when (key) {
            Key.Tab -> if (onArc) { if (s.hasBassKnob) actions.sub()?.nudgeBass(subAccel.step() * if (shift) -1 else 1, ::subDone) }
                else knobCycle(chips, subChosen, if (shift) -1 else 1)?.let { subChosen = it }
            Key.DirectionUp -> subChosen = SubUi.ARC
            Key.DirectionDown -> if (onArc) toChips()
            Key.DirectionLeft, Key.DirectionRight -> if (onArc) toChips()
                else knobCycle(chips, subChosen, if (key == Key.DirectionRight) 1 else -1)?.let { subChosen = it }
            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> subPush(if (onArc) SubUi.ARC else subChosen)
            else -> Unit
        }
    }

    /** O6: what a home pad key does while the ring is hidden. */
    fun runPad(action: HomePadAction) {
        when (action) {
            HomePadAction.MUSIC -> if (slots.song != null) { panelOpen = true; panelChosen = PANEL_OPENS_ON } else { model.enter(World.MUSIC); freshWorld(World.MUSIC) }
            HomePadAction.MAPS -> { memory.origin = null; openMaps() }
            HomePadAction.DIAL -> model.push()
            HomePadAction.APPS -> { model.enter(World.APPS); freshWorld(World.APPS) }
            HomePadAction.CALLS -> openCalls()
            HomePadAction.CALL_BACK -> actions.callBackLastMissed()
            HomePadAction.PLACES -> if (state.navPlaces.isEmpty()) { memory.origin = null; openMaps() } else { model.enter(World.NAVIGATE); freshWorld(World.NAVIGATE) }
            HomePadAction.NEXT_SONG -> sources.music.next()
            HomePadAction.NAVIGATE_HOME -> actions.navigateHome()
            HomePadAction.CAR_SCREENSHOT -> actions.carScreenshot()
            HomePadAction.NOTHING -> Unit
        }
    }

    fun onKey(key: Key, shift: Boolean): Boolean = if (ringing) {
        // R5-2: the engine's own ring is left where it was, so it is there again once the call is answered or declined.
        val live = callBoxes.filterKeys { it in callActions }
        when (key) {
            Key.Tab -> FocusGraph.knob(live, callRing, if (shift) -1 else 1)?.let { callChosen = it }
            Key.DirectionLeft -> FocusGraph.pad(live, callRing, FocusGraph.Direction.LEFT)?.let { callChosen = it }
            Key.DirectionRight -> FocusGraph.pad(live, callRing, FocusGraph.Direction.RIGHT)?.let { callChosen = it }
            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> callActions[callRing]?.invoke()
            else -> Unit
        }
        key in WORLD_KEYS
    } else if (net.prototux.aare.ui.car.ScreenKeys.top != null) {
        // DJ-1: a screen of its own (the DJ screens) has the knob and the pad first; what it leaves, nothing else takes.
        if (net.prototux.aare.ui.car.ScreenKeys.top?.toFocused == true) false
        else { net.prototux.aare.ui.car.ScreenKeys.key(key, shift); key in WORLD_KEYS }
    } else if (subOpen) {
        subKey(key, shift)
        key in WORLD_KEYS
    } else if (djHold.choosing && homeAlert == null && notice == null) {
        djKey(key, shift)
        key in WORLD_KEYS
    } else if (listOpen) {
        val n = listKeys.size
        when (key) {
            Key.Tab -> listChosen = listKeys[(listIndex + if (shift) -1 else 1).coerceIn(0, n - 1)]
            Key.DirectionUp -> listChosen = listKeys[(listIndex - 1).coerceAtLeast(0)]
            Key.DirectionDown -> listChosen = listKeys[(listIndex + 1).coerceAtMost(n - 1)]
            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> runListRow(listKeys[listIndex])
            else -> Unit
        }
        key in WORLD_KEYS
    } else if (panelOpen) {
        when (key) {
            // KA-2 (#3, #18): prev, play, next, library; the seek bar is the pad's (left and right seek there).
            Key.Tab -> knobCycle(panelKnobOrder(panelActions.keys), panelRing, if (shift) -1 else 1)?.let { panelChosen = it }
            Key.DirectionUp -> padPanel(FocusGraph.Direction.UP)
            Key.DirectionDown -> padPanel(FocusGraph.Direction.DOWN)
            Key.DirectionLeft -> padPanel(FocusGraph.Direction.LEFT)
            Key.DirectionRight -> padPanel(FocusGraph.Direction.RIGHT)
            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> panelActions[panelRing]?.invoke()
            else -> Unit
        }
        key in WORLD_KEYS
    } else when (val p = model.place) {
        Place.Home -> if (padHome && (!ringAwake || infoHome) && notice == null && homeAlert == null && call == null && padKeyOf(key)?.let { padMap[it] != HomePadAction.NOTHING } == true) {
            runPad(padMap.getValue(padKeyOf(key)!!))
            true
        } else if (infoHome && notice == null && homeAlert == null && call == null && (key == Key.Tab || padKeyOf(key) != null)) {
            // O11: the info-only home: no ring ever; a turn or a key set to nothing does nothing here.
            true
        } else if (ringCleared && notice == null && homeAlert == null && call == null &&
            (key == Key.Tab || padKeyOf(key) != null || key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter)) {
            // FC-1: the ring hidden by Back or Menu comes back where it was; this key (a turn, a pad key,
            // a push: never on the hidden focus) only shows it.
            ringCleared = false
            ringAwake = true
            if (padHome && key == Key.Tab && STOP_DJ in actionsOf) chosen = STOP_DJ
            true
        } else if (padHome && !ringAwake && notice == null && homeAlert == null && call == null && (key == Key.Tab || padKeyOf(key) != null)) {
            // The first turn only shows the ring, where it was. O6-1: so does a pad key set to
            // nothing: it never moves the ring while it is hidden.
            ringAwake = true
            // DJ-5: a turn, while Auto DJ plays, on its strip: it could be six more turns away.
            if (key == Key.Tab && STOP_DJ in actionsOf) chosen = STOP_DJ
            true
        } else when (key) {
            Key.Tab -> { if (hand != null && ring == STOP_HUB) swing(if (shift) -1 else 1, knob = true) else move(FocusGraph.knob(live, ring, if (shift) -1 else 1)); true }
            // N13: on the hand, left and right swing it; past its ends they move on as elsewhere.
            Key.DirectionLeft, Key.DirectionRight -> if (hand != null && ring == STOP_HUB) {
                swing(if (key == Key.DirectionRight) 1 else -1, knob = false)
                true
            } else if (key == Key.DirectionLeft) {
                move(FocusGraph.pad(live, ring, FocusGraph.Direction.LEFT))
                true
            } else {
                // N6, the ORBIT sheet: pad right is the next song. N6-1: it first moves the ring, as the
                // other directions do (else a car with a pad and no knob could never reach the song);
                // with nothing further right (the ring on the song) it plays the next song.
                val to = FocusGraph.pad(live, ring, FocusGraph.Direction.RIGHT)
                if (to != null) move(to) else if (slots.song != null && hand == null) sources.music.next()
                true
            }
            Key.DirectionUp -> { move(FocusGraph.pad(live, ring, FocusGraph.Direction.UP)); true }
            Key.DirectionDown -> { move(FocusGraph.pad(live, ring, FocusGraph.Direction.DOWN)); true }
            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> { actionsOf[ring]?.invoke(); true }
            else -> false
        }
        // O7, DE-1: the owner's dial: a pad direction opens what that place holds; the knob turns the
        // ring round it (from the middle, forward is up); a push opens the ringed place.
        is Place.Chooser -> if (skin.dial != null) {
            when (key) {
                Key.Tab -> { dialRing = Dial.turn(dialRing, if (shift) -1 else 1); true }
                Key.DirectionUp, Key.DirectionRight, Key.DirectionDown, Key.DirectionLeft -> { Dial.slotOfPad(dialIndex(key)!!)?.let(::runDial); true }
                Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> { runDial(dialRing); true }
                else -> false
            }
        } else when (key) {
            Key.Tab -> { model.turn(if (shift) -1 else 1); true }
            Key.DirectionLeft, Key.DirectionUp -> { model.turn(-1); true }
            Key.DirectionRight, Key.DirectionDown -> { model.turn(1); true }
            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> {
                if (p.selected == World.NAVIGATE) {
                    // N9, the dispatcher: Navigate is the maps app itself, full screen with its own search
                    // and destinations (the last used one); Back from it comes home. The dial closes.
                    model.back()
                    memory.origin = null
                    openMaps()
                } else {
                    model.push()
                    freshWorld(p.selected)
                }
                true
            }
            else -> false
        }
        // N2-1: until the worlds draw their own stops, a world keeps the knob and pad (only Back,
        // through the BackHandler, leaves), so a turn cannot carry focus off the engine.
        is Place.InWorld -> if (p.world == World.MUSIC && lyricsOpen) {
            // LY-1: turn browses the lines, a push jumps there (on its release), turning while pushed nudges the timing.
            when (key) {
                Key.Tab -> lyricsTurn(if (shift) -1 else 1)
                Key.DirectionUp -> lyricsTurn(-1)
                Key.DirectionDown -> lyricsTurn(1)
                // LS-1: the push on Sync enters the Sync mode; syncing, it leaves it (both on the press; the release is taken).
                Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> when {
                    measureCancel != null -> Unit
                    lyricsSyncing -> lyricsSyncing = false
                    lyricsOnSync -> lyricsSyncing = true
                    lyricsOnMeasure -> startMeasure()
                    else -> lyricsKnob.pushDown(SystemClock.uptimeMillis())
                }
                // LS-1: the pad's right reaches Sync (when the lyrics are synced), then Measure; its left goes back.
                Key.DirectionLeft -> if (measureCancel == null && !lyricsSyncing) {
                    if (lyricsOnMeasure) { lyricsOnMeasure = false; lyricsOnSync = true } else if (lyricsOnSync) lyricsOnSync = false
                }
                Key.DirectionRight -> if (measureCancel == null && !lyricsSyncing) {
                    if (lyricsOnSync) { lyricsOnSync = false; lyricsOnMeasure = true }
                    else if (!lyricsOnMeasure && (lyricsState as? net.prototux.aare.lyrics.LyricsState.Found)?.lyrics?.synced == true) lyricsOnSync = true
                }
                else -> Unit
            }
            key in WORLD_KEYS
        } else if (p.world == World.MUSIC && lib != null) {
            val n = lib.rows.size
            when (key) {
                Key.Tab -> if (n > 0) libraryRing = (libraryRing + if (shift) -1 else 1).coerceIn(0, n - 1)
                Key.DirectionUp -> libraryRing = (libraryRing - 1).coerceAtLeast(0)
                Key.DirectionDown -> if (n > 0) libraryRing = (libraryRing + 1).coerceAtMost(n - 1)
                Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> openRow(libraryRing)
                else -> Unit
            }
            key in WORLD_KEYS
        } else if (p.world == World.MUSIC) {
            when (key) {
                // KA-2 (#2, #18): prev, play, next, library, lyrics, then the next songs; the art (left and
                // right seek on it) is the pad's, not a turn's.
                Key.Tab -> knobCycle(musicKnobOrder(musicActions.keys, musicPage.transport.upNext.map { upNextStop(it.queueId) }), musicRing,
                    if (shift) -1 else 1)?.let { musicChosen = it }
                Key.DirectionUp -> padMusic(FocusGraph.Direction.UP)
                Key.DirectionDown -> padMusic(FocusGraph.Direction.DOWN)
                Key.DirectionLeft -> padMusic(FocusGraph.Direction.LEFT)
                Key.DirectionRight -> padMusic(FocusGraph.Direction.RIGHT)
                Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> musicActions[musicRing]?.invoke()
                else -> Unit
            }
            key in WORLD_KEYS
        } else if (p.world == World.CAR) {
            val labels = carLabels
            val n = labels.size
            val i = labels.indexOf(carChosen).takeIf { it >= 0 } ?: 0
            if (n > 0) when (key) {
                // KA-3 (#5): every list wraps round, as home, Apps and Music do.
                Key.Tab -> carChosen = labels[KnobList.step(i, if (shift) -1 else 1, n)]
                Key.DirectionUp -> carChosen = labels[KnobList.step(i, -1, n)]
                Key.DirectionDown -> carChosen = labels[KnobList.step(i, 1, n)]
                else -> Unit
            }
            key in WORLD_KEYS
        } else if (p.world == World.SETTINGS) {
            val n = settingItems.size
            if (n > 0) when (key) {
                Key.Tab -> settingChosen = settingItems[KnobList.step(settingIndex, if (shift) -1 else 1, n)].id
                Key.DirectionUp -> settingChosen = settingItems[KnobList.step(settingIndex, -1, n)].id
                Key.DirectionDown -> settingChosen = settingItems[KnobList.step(settingIndex, 1, n)].id
                Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> changeSetting(settingItems[settingIndex].id)
                else -> Unit
            }
            key in WORLD_KEYS
        } else if (p.world == World.NAVIGATE) {
            val n = placeCount
            when (key) {
                Key.Tab -> placeRing = KnobList.step(placeRing, if (shift) -1 else 1, n)
                Key.DirectionUp -> placeRing = KnobList.step(placeRing, -1, n)
                Key.DirectionDown -> placeRing = KnobList.step(placeRing, 1, n)
                Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> goToPlace(placeRing.coerceIn(0, n - 1))
                else -> Unit
            }
            key in WORLD_KEYS
        } else if (p.world == World.CALLS) {
            val n = phoneRows.size
            when (key) {
                Key.Tab -> movePhone(KnobList.step(phoneIndex, if (shift) -1 else 1, n))
                Key.DirectionUp -> movePhone(KnobList.step(phoneIndex, -1, n))
                Key.DirectionDown -> movePhone(KnobList.step(phoneIndex, 1, n))
                Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> openPhone(phoneKeys[phoneIndex.coerceAtMost(n - 1)])
                else -> Unit
            }
            key in WORLD_KEYS
        } else if (p.world == World.APPS) {
            when (key) {
                Key.Tab -> appRing = AppsPages.knob(appIndex, if (shift) -1 else 1, apps.size)
                Key.DirectionUp -> padApps(FocusGraph.Direction.UP)
                Key.DirectionDown -> padApps(FocusGraph.Direction.DOWN)
                Key.DirectionLeft -> padApps(FocusGraph.Direction.LEFT)
                Key.DirectionRight -> padApps(FocusGraph.Direction.RIGHT)
                Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> apps.getOrNull(appIndex)?.let(::openTile)
                else -> Unit
            }
            key in WORLD_KEYS
        } else {
            key in WORLD_KEYS
        }
    }

    CompositionLocalProvider(LocalSkinTokens provides tokens) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(tokens.background).then(modifier).testTag(ENGINE_TAG)
                .focusRequester(focus)
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown) inputs++
                    // LY-1: the lyrics act on the push's release (a turn while it is held nudges instead).
                    if (e.type == KeyEventType.KeyUp && lyricsOpen && e.key in LYRICS_PUSH_KEYS) { if (!lyricsOnSync && !lyricsSyncing && !lyricsOnMeasure && measureCancel == null) lyricsPushUp(); true }
                    else e.type == KeyEventType.KeyDown && onKey(e.key, e.isShiftPressed)
                }
                // O2: a touch anywhere is input too (only looked at, never taken).
                .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); inputs++ } } }
                .focusable(),
        ) {
            // N3: the maps app is told what the slots cover (as the spec layouts do, M2), and gets the
            // skin's colour filter while the look sets none.
            CompositionLocalProvider(LocalMapCovers provides covers) {
                val nav = state.app(state.homeNavAppId)
                // O9: while the skin shows the next turn itself, the maps app's turn card is left out on the
                // home. O9-1: only then: a maps app whose turn reaches MyPlay only through its card keeps it.
                CompositionLocalProvider(LocalMapTapIsKnobStop provides false, LocalSkinMapFilter provides tokens.mapFilter,
                    net.prototux.aare.host.templates.LocalOwnTurnShown provides (slots.turn != null),
                    LocalMapAlertSink provides (if (skin.drawsMapAlerts) alertSink else null),
                    LocalLaneSink provides laneSink,
                    LocalNavMessageSink provides (if (skin.drawsNavMessages) messageSink else null)) {
                    if (nav != null) navMap(nav, Modifier.fillMaxSize()) else Wallpaper(state, Modifier.fillMaxSize())
                }
                val edge = Modifier.padding(tokens.edge).widthIn(max = maxWidth * 0.4f)
                val showRing = !djHolds && model.place == Place.Home && CarFocusVisibility.keyInput && !panelOpen &&
                    (!padHome || ringAwake || notice != null || homeAlert != null || call != null) &&
                    // FC-1: hidden by Back or Menu until the next key; a notice, an alert or a call shows it again (their buttons).
                    !(ringCleared && notice == null && homeAlert == null && call == null)
                // FC-1: the car's Back and Menu hide the home's ring first, when it shows and nothing is open over it.
                // The Reviewer (FC-1): only a ring that Back/Menu can hide; while a notice, a map alert or a call
                // forces it, they keep their usual job (Menu still reaches Home or Apps during a call).
                androidx.compose.runtime.SideEffect { net.prototux.aare.ui.car.CarOverlays.focusShown =
                    showRing && notice == null && homeAlert == null && call == null }
                androidx.compose.runtime.DisposableEffect(Unit) {
                    // The Reviewer (FC-1): nothing captured from this first composition (the home pad and the skin
                    // change while the home is up): hidden is one flag, whatever the pad.
                    net.prototux.aare.ui.car.CarOverlays.clearFocus = { ringAwake = false; ringCleared = true }
                    onDispose { net.prototux.aare.ui.car.CarOverlays.focusShown = false; net.prototux.aare.ui.car.CarOverlays.clearFocus = null }
                }
                // O4: shades only behind the parts shown (DECK, frozen, keeps both).
                val turnShown = slots.turn != null && model.place !is Place.InWorld
                val songShown = slots.song != null && model.place !is Place.InWorld && !listOpen
                skin.Backdrop(if (hand != null) BackdropParts(turn = true, song = true)
                    else BackdropParts(turn = turnShown, song = songShown,
                        turnBox = boxes[STOP_TURN].takeIf { turnShown }, songBox = boxes[STOP_SONG].takeIf { songShown },
                        // Look C (35): with the status in the song's corner, the song's plate is the status's too.
                        statusBox = statusBox.takeIf { !(skin.statusInSong && songShown && hand == null) }, soft = state.orbitShadeSoft),
                    Modifier.fillMaxSize())
                @Composable
                fun Modifier.slot(slot: Slot): Modifier = if (skin.coversMap(slot)) coversMap() else this
                fun Modifier.stop(id: String): Modifier = this
                    // A tap does what a push does. Not clickable(): that would make the slot a
                    // Compose focus stop, and a knob turn could then leave the engine (N2-1).
                    .pointerInput(id) { detectTapGestures { chosen = id; currentActions[id]?.invoke() } }
                    .onGloballyPositioned { c -> c.boundsInRoot().let { boxes.putIfChanged(id, FocusGraph.Box(it.left, it.top, it.right, it.bottom)) } }
                    .semantics { selected = ring == id }
                    .let { if (showRing && ring == id && !skin.drawsFocus) it.border(3.dp, tokens.accent, RoundedCornerShape(tokens.corner)) else it }
                    .testTag(id)
                fun Modifier.djPlace(): Modifier = this
                    .onGloballyPositioned { c -> c.boundsInRoot().let { boxes.putIfChanged(STOP_DJ, FocusGraph.Box(it.left, it.top, it.right, it.bottom)) } }
                    .semantics { selected = ring == STOP_DJ }
                    .testTag(STOP_DJ)
                /** DJ-5: while Auto DJ plays, the lyrics are its stop: a push on them opens the strip. */
                @Composable
                fun Modifier.djStop(): Modifier = if (STOP_DJ !in actionsOf) this else with(skin) { stop(STOP_DJ).djLyricsFocus(showRing && ring == STOP_DJ) }
                @Composable
                fun ringed(id: String, content: @Composable () -> Unit) =
                    CompositionLocalProvider(LocalStopRinged provides (showRing && ring == id), content = content)
                // DJ-5: the song's corner names the next song, and marks on its ring where the mix into it starts.
                val cornerSong = slots.song?.let { s -> if (!djOnHome) s else s.copy(subtitle = djNext?.let { stringResource(R.string.myplay_dj_home_corner, it) } ?: s.subtitle, mixAt = djMixAt) }
                // Inside a world only the status corner stays: the world's page has the screen.
                // (and over the notifications list, likewise)
                val home = model.place !is Place.InWorld && !listOpen
                if (decksUp) Unit
                else if (home && hand != null) {
                    // N13: with a hand, the trip goes under the turn read-out (there is no hub to carry it).
                    Column(edge.align(Alignment.TopStart)) {
                        slots.turn?.let { ringed(STOP_TURN) { skin.Turn(it, Modifier.slot(Slot.TURN).stop(STOP_TURN)) } }
                        slots.trip?.let { skin.Trip(it, Modifier.slot(Slot.TURN).testTag(SLOT_TRIP)) }
                    }
                } else if (home) slots.turn?.let { ringed(STOP_TURN) { skin.Turn(it, edge.align(Alignment.TopStart).slot(Slot.TURN).stop(STOP_TURN)) } }
                // Drive warnings: the skin's ice sign beside the clock.
                val carNow by net.prototux.aare.car.CarData.state.collectAsState()
                val outside = OutsideTemp.of(state.driveWarnings && !sources.picture,
                    carNow.has(aap_protobuf.service.sensorsource.message.SensorTypeOuterClass.SensorType.SENSOR_ENVIRONMENT_DATA),
                    carNow.environment?.value?.temperatureC)
                val roadIce = state.driveWarnings && state.iceRisk
                // Look C (35): on the home the status is in the song's corner; the top corner is the map's.
                val statusInSong = skin.statusInSong && home && hand == null
                // LY-3: the lyrics card at the top corner, on the plain home only, and not while a notice or
                // a call has the top (it comes back after). Not a stop, and not a part that covers the map.
                val cardShown = lyricCard != null && home && model.place == Place.Home && notice == null && call == null
                val cardWidth = (maxWidth * 0.32f).coerceIn(300.dp, 410.dp)
                // The last lines stay while the card fades out (a notice, a call, leaving the home). A plain
                // holder, not state: nothing is written to state while composing.
                val lastCard = remember { arrayOfNulls<HomeLyricCard>(1) }
                // The Reviewer (LY-3): driving off, the card goes at once, with no fade showing its words
                // while moving; the last lines are forgotten too.
                val lyricsAllowed = sources.lyrics.allowed
                if (!lyricsAllowed) lastCard[0] = null else if (lyricCard != null) lastCard[0] = lyricCard
                val drawnCard = lyricCard ?: lastCard[0]
                // DJ-5: Auto DJ in that place: its button gives way to the lyrics, and they to its strip.
                val djShown = djView?.takeIf { djTop && home }
                val djStrip = djShown != null && djShown.kind != DjStrip.Kind.BUTTON
                val djLyrics = cardShown && !djStrip
                // Under the dial neither of them shows, rather than the button for a moment.
                val lyricsFirst = lyricCard != null && lyricsAllowed && !djStrip
                @Composable
                fun LyricsSlot(modifier: Modifier) {
                    if (!lyricsAllowed || drawnCard == null) return
                    androidx.compose.animation.AnimatedVisibility(djLyrics, modifier,
                        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(300)),
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(250))) {
                        skin.HomeLyrics(drawnCard, cardWidth, if (djLyrics) Modifier.djStop() else Modifier)
                    }
                }
                // LY-2: ORBIT's home (the status in the song's corner): a top row, [strip][bell][sub], its right
                // edge fixed at the glyphs' height; glyphs coming and going only move the strip's left edge.
                // Its room: what the turn (top left) leaves, at most LYRICS_STRIP_MAX.
                @Composable
                fun DjPlace(room: Dp, lyricsFit: Boolean = true) {
                    androidx.compose.runtime.SideEffect { djRoomy = room >= LYRICS_STRIP_MIN }
                    val v = djShown?.takeIf { !(lyricsFirst && lyricsFit) } ?: return
                    ringed(STOP_DJ) {
                        val on = LocalStopRinged.current && !infoHome
                        val face = if (room < LYRICS_STRIP_MIN) DjStrip(DjStrip.Kind.BUTTON) else if (on) v.onIt ?: v else v
                        skin.DjHomeStrip(face, room, on, { side ->
                            chosen = STOP_DJ
                            // The information-only home has no knob ring to choose with: a touch opens the page there.
                            if (infoHome) state.djOpen = true else if (!djHold.choosing) currentActions[STOP_DJ]?.invoke() else if (side != 0) djHold.turn(side) else djTake()
                        }, Modifier.djPlace())
                    }
                }
                val topRow = skin.lyricsInTopRow && statusInSong
                if (topRow && !decksUp) {
                    val turnRoom = if (home && slots.turn != null) maxWidth * 0.4f + 24.dp else 0.dp
                    val overMap = state.homeNavAppId != null && state.app(state.homeNavAppId) != null
                    Row(Modifier.align(Alignment.TopEnd).zIndex(1f).padding(tokens.edge).widthIn(max = (maxWidth - turnRoom - tokens.edge * 2).coerceAtLeast(0.dp)),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (lyricsAllowed && drawnCard != null || djShown != null) BoxWithConstraints(Modifier.weight(1f, fill = false), contentAlignment = Alignment.CenterEnd) {
                            val room = minOf(maxWidth, LYRICS_STRIP_MAX)
                            if (lyricsAllowed && drawnCard != null) androidx.compose.animation.AnimatedVisibility(djLyrics && room >= LYRICS_STRIP_MIN,
                                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(300)),
                                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(250))) {
                                skin.HomeLyricsStrip(drawnCard, room, LYRICS_STRIP_HEIGHT, overMap, if (djLyrics) Modifier.djStop() else Modifier)
                            }
                            DjPlace(room, lyricsFit = room >= LYRICS_STRIP_MIN)
                        }
                        if (STOP_BELL in actionsOf) {
                            ringed(STOP_BELL) { skin.Bell(notes.unseen, LocalStopRinged.current, Modifier.slot(Slot.STATUS).stop(STOP_BELL)) }
                        }
                        if (sub != null && state.subIndicator) {
                            if (STOP_SUB in actionsOf) ringed(STOP_SUB) { skin.SubGlyph(sub, subNow, LocalStopRinged.current, Modifier.slot(Slot.STATUS).stop(STOP_SUB)) }
                            else skin.SubGlyph(sub, subNow, false, Modifier.slot(Slot.STATUS))
                        }
                    }
                }
                // DECK: beside the clock and speed (outside the corner's width cap: the card and the column),
                // once the clock's place is known (not over it on the first frame).
                if (skin.lyricsBesideStatus && !decksUp) statusBox?.let { b ->
                    LyricsSlot(Modifier.align(Alignment.TopEnd).padding(tokens.edge)
                        .padding(end = with(LocalDensity.current) { (b.right - b.left).toDp() } + 16.dp))
                    if (djShown != null) {
                        val beside = with(LocalDensity.current) { (b.right - b.left).toDp() } + 16.dp
                        val room = maxWidth - tokens.edge * 2 - beside - if (slots.turn != null) maxWidth * 0.4f + 24.dp else 0.dp
                        Box(Modifier.align(Alignment.TopEnd).zIndex(1f).padding(tokens.edge).padding(end = beside)) { DjPlace(minOf(cardWidth, room)) }
                    }
                }
                // KA-3 (#7): above the world pages, whose wash otherwise dims the clock on every page but Apps.
                if (!decksUp) Column(edge.align(Alignment.TopEnd).zIndex(1f).onGloballyPositioned { c -> if (!statusInSong) c.boundsInRoot().let { statusBox = FocusGraph.Box(it.left, it.top, it.right, it.bottom) } },
                    horizontalAlignment = Alignment.End) {
                    if (!statusInSong) CompositionLocalProvider(LocalRoadIce provides roadIce, LocalOutsideTemp provides outside) {
                        skin.Status(Modifier.slot(Slot.STATUS).testTag(SLOT_STATUS))
                    }
                    if (STOP_BELL in actionsOf && !topRow) {
                        ringed(STOP_BELL) { skin.Bell(notes.unseen, LocalStopRinged.current, Modifier.slot(Slot.STATUS).stop(STOP_BELL)) }
                    }
                    // SB-1: the sub's glyph, a stop on the home (it opens the sheet), shown on the other pages too.
                    if (sub != null && state.subIndicator && !topRow) {
                        if (STOP_SUB in actionsOf) ringed(STOP_SUB) { skin.SubGlyph(sub, subNow, LocalStopRinged.current, Modifier.slot(Slot.STATUS).stop(STOP_SUB)) }
                        else skin.SubGlyph(sub, subNow, false, Modifier.slot(Slot.STATUS))
                    }
                    if (skin.showsSpeed && !(skin.speedInHub && hand == null) && state.speedSource != SpeedSourceMode.OFF) {
                        EngineSpeed(state, sources.speed) { skin.Speed(it, Modifier.slot(Slot.SPEED).testTag(SLOT_SPEED)) }
                    }
                    // ORBIT: under the bell (or at the top when there is none).
                    if (!skin.lyricsBesideStatus && !topRow) LyricsSlot(Modifier.padding(top = if (STOP_BELL in actionsOf) 12.dp else 0.dp))
                }
                // SB-1: the Sub sheet over everything on the home, the map dimmed under it.
                if (subOpen) state.sub?.let { s ->
                    val chips = SubUi.chipStops(s)
                    skin.SubSheet(s, SubSheetView(subChosen.takeIf { it in chips } ?: SubUi.ARC,
                        subHold ?: subArmed, if (subHold != null) subHoldProgress else subArmLeft, subProblem, armed = subHold == null && subArmed != null), subNow,
                        onTapArc = { subInputs++; subChosen = SubUi.ARC; subPush(SubUi.ARC) },
                        onTapChip = { stop -> subInputs++; subChosen = stop; subPush(stop) },
                        onHold = { stop, down -> subInputs++; if (down) { subChosen = stop; subArmed = null; subHold = stop } else if (subHold == stop) subHold = null },
                        Modifier.fillMaxSize().zIndex(5f).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f)))
                }
                // DJ-5: Back moves its page up into its place on the home; whatever else closes it just takes it away.
                androidx.compose.animation.AnimatedVisibility(djOpen && home, Modifier.fillMaxSize(), enter = androidx.compose.animation.EnterTransition.None,
                    exit = if (!djHold.docked) androidx.compose.animation.ExitTransition.None
                        else androidx.compose.animation.scaleOut(androidx.compose.animation.core.tween(300), 0.3f, androidx.compose.ui.graphics.TransformOrigin(0.8f, 0.12f)) +
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(300))) {
                    AutoDjLayer(skin, holds = djHolds, picture = sources.picture, parked = state.videoParked, onDecks = { decksUp = it }, onList = { djListUp = it },
                        refocus = { runCatching { focus.requestFocus() } }, onClose = { state.djOpen = false }, Modifier.fillMaxSize(), onBack = { djHold.docked = djOnHome; state.djOpen = false })
                }
                if (home && hand != null && !djOpen) {
                    // N13: the hand, bottom right; it is the hub's stop (a push opens the front card).
                    ringed(STOP_HUB) {
                        skin.Hand(model.front, cornerSong, LocalStopRinged.current, { w -> chosen = STOP_HUB; if (w == model.front) openFront() else model.front = w },
                            edge.align(Alignment.BottomEnd).slot(Slot.HUB).stop(STOP_HUB))
                    }
                } else if (home) {
                    // HN-2: what the pad's directions (while they open things: the ring hidden, or the
                    // info-only home) and the taught buttons do, round the hub; only on the plain home.
                    val hubSpeed = skin.speedInHub && skin.showsSpeed && state.speedSource != SpeedSourceMode.OFF
                    val padNow = padHome && (!ringAwake || infoHome)
                    val hints = PadHints.of(if (padNow) padMap else null).copy(speedShown = hubSpeed)
                    val hintsShown = !djOpen && hintsAwake && !hints.isEmpty && model.place == Place.Home && !panelOpen &&
                        homeAlert == null && call == null && notice == null
                    androidx.compose.animation.AnimatedVisibility(hintsShown, edge.align(Alignment.BottomStart),
                        enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
                        skin.PadHints(hints, Modifier.testTag(SLOT_HINTS))
                    }
                }
                if (home && hand == null && !decksUp) ringed(STOP_HUB) {
                    val hubMod = edge.align(Alignment.BottomStart).slot(Slot.HUB).stop(STOP_HUB)
                    // O8: the speed and its limit in the hub (ORBIT), read only while shown.
                    if (skin.speedInHub && skin.showsSpeed && state.speedSource != SpeedSourceMode.OFF) {
                        EngineSpeed(state, sources.speed) { skin.HubSpeed(slots.trip ?: LocalDriveSoFar.current?.let { d -> TripSlot(null, null, thisDrive = d) }, it, hubMod) }
                    } else skin.Hub(slots.trip, hubMod)
                }
                // N8: at the top of the home: in a call its strip, and a notice under it; their parts are home stops.
                // Look C (design 31): a skin may put the call's pill at the bottom (the alert's place) instead.
                val callBelow = skin.callAtBottom && homeAlert == null
                Column(Modifier.align(Alignment.TopCenter).padding(top = tokens.edge), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (model.place == Place.Home && call != null && !ringing && !callBelow) {
                        skin.InCall(call, canEnd, ring.takeIf { showRing }, { id -> Modifier.stop(id) }, Modifier)
                    }
                    if (notice != null && !ringing) {
                        val atHome = model.place == Place.Home
                        // Away from the home the notice only shows (its stops are the home's).
                        skin.Notice(notice, hideText = state.drivingRestricted && notice.message, ring.takeIf { showRing && atHome },
                            { id -> if (atHome) Modifier.stop(id) else Modifier.testTag(id) }, Modifier.padding(top = 12.dp))
                    }
                    // The gesture line (R6), under the call's strip and the notice (R6-3: never on top of them).
                    if (model.place == Place.Home) CompositionLocalProvider(net.prototux.aare.ui.car.LocalGestureLineDraw provides skin.gestureLine) { GestureLineOverlay(state, Modifier) }
                }
                // AL-1: the maps app's alert, in the skin's own place (never over the turn, the hub or the song).
                if (home && callBelow && model.place == Place.Home && call != null && !ringing) {
                    val density = LocalDensity.current
                    val place = with(density) {
                        alertPlace(maxWidth.toPx(), maxHeight.toPx(), boxes[STOP_HUB], boxes[STOP_SONG],
                            net.prototux.aare.host.templates.MapGeometry.CENTRED_MIN_GUTTER_DP.dp.toPx())
                    }
                    skin.InCall(call, canEnd, ring.takeIf { showRing }, { id -> Modifier.stop(id) },
                        Modifier.align(Alignment.BottomCenter).padding(bottom = with(density) { place.bottom.toDp() })
                            .widthIn(max = with(density) { place.maxWidth.toDp() }).testTag(SLOT_IN_CALL_BELOW))
                }
                if (home && homeAlert != null) {
                    // MC-2: at the bottom of the free area, between the hub and the song, clear of the middle.
                    val density = LocalDensity.current
                    val place = with(density) {
                        alertPlace(maxWidth.toPx(), maxHeight.toPx(), boxes[STOP_HUB], boxes[STOP_SONG],
                            net.prototux.aare.host.templates.MapGeometry.CENTRED_MIN_GUTTER_DP.dp.toPx())
                    }
                    skin.MapAlertCard(homeAlert, ring.takeIf { showRing }, { id -> Modifier.stop(id) },
                        Modifier.align(Alignment.BottomCenter).padding(bottom = with(density) { place.bottom.toDp() })
                            .widthIn(max = with(density) { place.maxWidth.toDp() }).slot(Slot.SONG).testTag(SLOT_MAP_ALERT))
                }
                if (statusInSong && slots.song == null && !decksUp && !djListUp) {
                    // Look C (35): nothing playing: the song's corner holds the status alone.
                    CompositionLocalProvider(LocalRoadIce provides roadIce, LocalOutsideTemp provides outside) {
                        skin.NoSong(edge.align(Alignment.BottomEnd)
                            .onGloballyPositioned { c -> c.boundsInRoot().let { statusBox = FocusGraph.Box(it.left, it.top, it.right, it.bottom) } }
                            .slot(Slot.STATUS).testTag(SLOT_STATUS))
                    }
                }
                if (home && hand == null) slots.song?.let { song ->
                    // O1: the music panel opens above the song, in the same corner.
                    Column(edge.align(Alignment.BottomEnd), horizontalAlignment = Alignment.End) {
                        if (panelOpen) {
                            val currentPanel by rememberUpdatedState(panelActions)
                            skin.MusicPanel(musicPage.copy(dj = djSame != null), panelRing, { id ->
                                Modifier
                                    .pointerInput(id) { detectTapGestures { panelChosen = id; currentPanel[id]?.invoke() } }
                                    .onGloballyPositioned { c -> c.boundsInRoot().let { panelBoxes.putIfChanged(id, FocusGraph.Box(it.left, it.top, it.right, it.bottom)) } }
                                    .semantics { selected = id == panelRing }
                                    .testTag(id)
                            }, Modifier.slot(Slot.SONG).testTag(SLOT_MUSIC_PANEL))
                        }
                        CompositionLocalProvider(LocalRoadIce provides roadIce, LocalOutsideTemp provides outside) {
                            ringed(STOP_SONG) { skin.Song(cornerSong ?: song, Modifier.slot(Slot.SONG).stop(STOP_SONG)) }
                        }
                    }
                }
                when (val p = model.place) {
                    is Place.Chooser -> if (skin.dial != null) {
                        skin.Dial(dialEntries(state, context), dialRing, Modifier.align(Alignment.Center).slot(Slot.CHOOSER).testTag(SLOT_CHOOSER))
                    } else skin.Chooser(p.selected, Modifier.align(Alignment.Center).slot(Slot.CHOOSER).testTag(SLOT_CHOOSER))
                    is Place.InWorld -> if (p.world == World.MUSIC && lib != null) {
                        val currentLib by rememberUpdatedState(lib)
                        skin.Library(
                            LibraryPage(lib.title, lib.rows, lib.loading, lib.error),
                            libraryRing.coerceIn(0, (lib.rows.size - 1).coerceAtLeast(0)),
                            { row, px -> currentLib.art(row, px) },
                            { i ->
                                Modifier
                                    .pointerInput(lib.key, i) { detectTapGestures { openRow(i) } }
                                    .semantics { selected = i == libraryRing }
                                    .testTag(libraryRowTag(i))
                            },
                            Modifier.fillMaxSize().testTag(SLOT_LIBRARY),
                        )
                    } else if (p.world == World.MUSIC && lyricsOpen) {
                        net.prototux.aare.lyrics.LyricsView(
                            lyricsState,
                            music.nowPlaying?.let { np -> net.prototux.aare.lyrics.LyricsClock(np.positionMs, np.updatedAtMs, if (np.playing) 1f else 0f, np.playing, np.durationMs) },
                            lyricsKnob, tokens.accent, tokens.onSurface,
                            Modifier.fillMaxSize().background(tokens.background).testTag(SLOT_MUSIC), nudgeShownAt = lyricsNudgedAt,
                            syncRinged = lyricsOnSync && !lyricsSyncing, syncing = lyricsSyncing,
                            syncButton = Modifier
                                .pointerInput(Unit) { detectTapGestures { lyricsOnSync = true; lyricsSyncing = !lyricsSyncing } }
                                .semantics { selected = lyricsOnSync },
                            measureRinged = lyricsOnMeasure && measureCancel == null, measureShown = measureShown,
                            measureButton = Modifier
                                .pointerInput(Unit) { detectTapGestures { lyricsOnSync = false; lyricsSyncing = false; lyricsOnMeasure = true; startMeasure() } }
                                .semantics { selected = lyricsOnMeasure },
                        )
                    } else if (p.world == World.MUSIC) {
                        skin.MusicWorld(
                            musicPage, musicRing,
                            { id ->
                                Modifier
                                    .pointerInput(id) { detectTapGestures { musicChosen = id; currentMusicActions[id]?.invoke() } }
                                    .onGloballyPositioned { c -> c.boundsInRoot().let { musicBoxes.putIfChanged(id, FocusGraph.Box(it.left, it.top, it.right, it.bottom)) } }
                                    .semantics { selected = id == musicRing }
                                    .testTag(id)
                            },
                            Modifier.fillMaxSize().testTag(SLOT_MUSIC),
                        )
                    } else if (p.world == World.CAR) {
                        val i = carLines.indexOfFirst { it.first == carChosen }.takeIf { it >= 0 } ?: 0
                        skin.CarWorld(carLines, i, { r ->
                            Modifier.semantics { selected = r == i }.testTag(carLineTag(r))
                        }, Modifier.fillMaxSize().testTag(SLOT_CAR))
                    } else if (p.world == World.SETTINGS) {
                        val on = stringResource(R.string.myplay_on)
                        val off = stringResource(R.string.myplay_off)
                        val sectionNames = SettingSection.entries.associateWith { stringResource(it.label) }
                        val rows = settingItems.map {
                            val section = sectionNames[SettingLook.section(it.id)]
                            val icon = SettingLook.icon(it.id)
                            when (it) {
                                is SettingItem.Toggle -> SettingRow(it.title, if (it.on) on else off, switch = true, on = it.on, note = it.note, section = section, icon = icon)
                                is SettingItem.Choice -> SettingRow(it.title, it.label, switch = false, on = false, section = section, icon = icon)
                                is SettingItem.Open -> SettingRow(it.title, it.value.orEmpty(), switch = false, on = false, section = section, icon = icon)
                            }
                        }
                        skin.SettingsWorld(SettingsPage(rows), settingIndex, { i ->
                            val id = settingItems[i].id
                            Modifier
                                .pointerInput(id, i) { detectTapGestures { if (tapRingsFirst && i != settingIndexNow) settingChosen = id else changeSetting(id) } }
                                .semantics { selected = i == settingIndex }
                                .testTag(settingRowTag(id))
                        }, Modifier.fillMaxSize().testTag(SLOT_SETTINGS))
                    } else if (p.world == World.NAVIGATE) {
                        val mapsName = state.app(state.homeNavAppId ?: state.activeNavAppId)?.label ?: stringResource(R.string.myplay_places_maps)
                        val rows = listOf(SettingRow(mapsName, "", switch = false, on = false)) +
                            state.navPlaces.map { SettingRow(it.name, "", switch = false, on = false) }
                        val ringed = placeRing.coerceIn(0, rows.size - 1)
                        skin.PlacesWorld(SettingsPage(rows), ringed, { i ->
                            Modifier
                                .pointerInput(i) { detectTapGestures { if (tapRingsFirst && i != placeRing) placeRing = i else goToPlace(i) } }
                                .semantics { selected = i == ringed }
                                .testTag(placeRowTag(i))
                        }, Modifier.fillMaxSize().testTag(SLOT_PLACES))
                    } else if (p.world == World.CALLS) {
                        skin.PhoneWorld(
                            PhonePage(phoneRows, loading = phoneData == null && phone.permitted, permitted = phone.permitted),
                            phoneIndex,
                            { i ->
                                Modifier
                                    // P-2: keyed on the entry, and resolved by it when tapped.
                                    .let { m ->
                                        val key = phoneKeys[i]
                                        m.pointerInput(key, i) {
                                            detectTapGestures {
                                                if (key !in currentPhoneKeys) return@detectTapGestures
                                                if (tapRingsFirst && i != phoneIndexNow) phoneChosen = key else openPhone(key)
                                            }
                                        }
                                    }
                                    .semantics { selected = i == phoneIndex }
                                    .testTag(phoneRowTag(i))
                            },
                            Modifier.fillMaxSize().testTag(SLOT_PHONE),
                        )
                    } else if (p.world == World.APPS) {
                        val first = page * perPage
                        skin.AppsWorld(
                            pageApps, appIndex - first, page, AppsPages.pages(apps.size, perPage),
                            { i ->
                                val global = first + i
                                Modifier
                                    // N6-2: keyed on the app, and opening the app shown now, should the list change.
                                    .let { m ->
                                        val id = apps[global].id
                                        m.pointerInput(id) {
                                            detectTapGestures { currentApps.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { appRing = it; openTile(currentApps[it]) } }
                                        }
                                    }
                                    .onGloballyPositioned { c -> c.boundsInRoot().let { appBoxes.putIfChanged(global.toString(), FocusGraph.Box(it.left, it.top, it.right, it.bottom)) } }
                                    .semantics { selected = global == appIndex }
                                    .testTag(appTag(apps[global]))
                            },
                            Modifier.fillMaxSize().testTag(SLOT_APPS),
                        )
                    } else {
                        skin.WorldPlaceholder(p.world, Modifier.align(Alignment.Center).slot(Slot.WORLD).testTag(SLOT_WORLD))
                    }
                    Place.Home -> Unit
                }
            }
            overlay(Modifier.align(Alignment.BottomCenter))
            // O3: the app shrinking back into the stop it came from.
            if (keeps) ShrinkBack(memory, Modifier)
            // The gesture line (R6) over a world's page or the dial (at home it is under the notice, above).
            if (model.place != Place.Home) CompositionLocalProvider(net.prototux.aare.ui.car.LocalGestureLineDraw provides skin.gestureLine) { GestureLineOverlay(state, Modifier.align(Alignment.TopCenter)) }
            // N8: the notifications list, over the home.
            if (listOpen && !ringing) {
                val currentKeys by rememberUpdatedState(listKeys)
                val time = { t: Long -> CarWords.ago(t) } // KA-3 (#8): as the calls say it
                val hidden = stringResource(R.string.notif_new_message_placeholder)
                val rows = notes.history.map { NoticeRow(it, if (driving) hidden else it.text, time(it.timeMs), it.actions.firstOrNull()?.first) } +
                    NoticeRow(null, "", "", null)
                skin.NoticeList(NoticeListPage(rows), listIndex, { i ->
                    val key = listKeys[i]
                    Modifier
                        .pointerInput(key, i) {
                            detectTapGestures {
                                if (key !in currentKeys) return@detectTapGestures
                                if (tapRingsFirst && i != listIndexNow) listChosen = key else runListRow(key)
                            }
                        }
                        .semantics { selected = i == listIndex }
                        .testTag(noticeRowTag(i))
                }, Modifier.fillMaxSize().testTag(SLOT_NOTICES)
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
            }
            // N8: a ringing call, drawn by the skin over everything.
            if (ringing) {
                val currentCall by rememberUpdatedState(callActions)
                skin.Ringing(call!!, canEnd, callRing, { id ->
                    Modifier
                        .pointerInput(id) { detectTapGestures { callChosen = id; currentCall[id]?.invoke() } }
                        .onGloballyPositioned { c -> c.boundsInRoot().let { callBoxes.putIfChanged(id, FocusGraph.Box(it.left, it.top, it.right, it.bottom)) } }
                        .semantics { selected = id == callRing }
                        .testTag(id)
                }, Modifier.fillMaxSize().testTag(SLOT_CALL)
                    // C-1: the call covers the screen: a touch anywhere else on it stops here and never
                    // reaches the home's stops underneath (its own buttons see their touches first).
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
            }
        }
    }
}

/**
 * N3: the speed, read only while this is composed (the skin draws a speed): the car's, else the
 * phone's passive fixes under the battery rules ([SpeedFeed]); everything stops when it leaves.
 */
@Composable
private fun EngineSpeed(state: CarUiState, source: SpeedSource, content: @Composable (SpeedReading?) -> Unit) {
    // The phone's picture shows a fixed speed and never listens to anything; SP-1: it shows the
    // source marker, as the car does with the map-area check on.
    source.fixed?.let { CompositionLocalProvider(LocalSpeedSourceMark provides true) { content(it) }; return }
    val limits = remember(source) { source.limits() }
    val feed = remember(source) { SpeedFeed(source.fixes(), limits) }
    val car by source.car.collectAsState()
    // N20: whether the phone keeps a speed limit file (looked at off the main thread, now and then:
    // the phone may download one while the car is connected).
    val limitFile by produceState(LimitFile.NO_FILE, limits, state.speedSource) {
        value = LimitFile.NO_FILE
        if (limits == null || state.speedSource != SpeedSourceMode.AUTO) return@produceState
        while (true) {
            val (file, line) = withContext(Dispatchers.IO) { limits.file() to limits.describe() }
            value = file
            // SL-13: what the car side sees, in the connection log when it changes (and once per connection).
            if (line != null && line != SpeedLimitDiag.fileLine) { SpeedLimitDiag.fileLine = line; net.prototux.aare.DiagLog.add(line) }
            // SL-15: after an error, look again soon rather than in a minute.
            delay(if (file == LimitFile.READ_ERROR) LIMITS_RETRY_MS else LIMITS_RECHECK_MS)
        }
    }
    val inputs = SpeedFeed.Inputs(state.speedSource, shown = true, mapsRunning = state.activeNavAppId != null, car = car,
        limitsOn = limitFile == LimitFile.READY, limitFile = limitFile)
    // The owner's drive: why the limit shows or not goes in the connection log (the Car check) when it
    // changes, and into the Car world. Never a position, only the reason.
    val why = feed.why
    LaunchedEffect(why) {
        SpeedLimitDiag.why = why
        // WD-1: only a reason that held a while goes in the log, so a limit flickering at a junction
        // does not push the rest of the drive's lines out (the log keeps 1000).
        delay(WHY_LOG_AFTER_MS)
        if (why != null) net.prototux.aare.DiagLog.add("Speed limit: ${why.line}")
    }
    // LB-11: this drive so far, for the speed hub when there is no route.
    var soFar by remember { mutableStateOf<String?>(null) }
    // Again each second, so a speed the car stopped sending goes away.
    LaunchedEffect(feed, inputs) {
        while (true) {
            feed.update(inputs.copy(margin = source.margin()))
            net.prototux.aare.car.DriveSummary.sample(feed.reading, System.currentTimeMillis()) // MyPlay: the drive's summary line
            soFar = net.prototux.aare.car.DriveSummary.soFar(System.currentTimeMillis())
            delay(SPEED_TICK_MS)
        }
    }
    DisposableEffect(feed) { onDispose { feed.release(); limits?.close(); SpeedLimitDiag.why = null; net.prototux.aare.car.DriveSummary.pause() } }
    // #7: the limit sign's one pulse when the limit changes (LP-1: its own switch).
    CompositionLocalProvider(LocalLimitPulse provides state.limitPulse, LocalDriveSoFar provides soFar,
        LocalSpeedSourceMark provides net.prototux.aare.host.templates.MapAreaDebug.show) { content(feed.reading) }
}

private const val SPEED_TICK_MS = 1_000L

/** N20: the speed limit's last reason (while a speed is on the screen), for the Car world's line. */
internal object SpeedLimitDiag {
    var why by mutableStateOf<LimitWhy?>(null)
    /** SL-13: the last line logged about the file the car side sees. */
    var fileLine: String? = null
}
private const val LIMITS_RECHECK_MS = 60_000L
private const val LIMITS_RETRY_MS = 10_000L
private const val WHY_LOG_AFTER_MS = 10_000L

/** How long a notice shows (as the car's notice overlay). */
internal const val NOTICE_SHOW_MS = 8_000L

/** The keys a world not drawn yet takes for itself (N2-1). */
private val WORLD_KEYS = setOf(
    Key.Tab, Key.Enter, Key.DirectionCenter, Key.NumPadEnter,
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
)

internal const val ENGINE_TAG = "engine_root"
/** The home's stops; also their test tags. */
internal const val STOP_TURN = "stop_turn"
internal const val STOP_HUB = "stop_hub"
internal const val STOP_SONG = "stop_song"
/** N8: in a call, the strip (opens the phone) and Hang up. */
const val STOP_CALL = "stop_call"
const val STOP_HANG_UP = "stop_hang_up"
/** N8: the bell under the clock (while there are unseen notifications). */
const val STOP_BELL = "stop_bell"
/** SB-1: the keys that push in the Sub sheet (the second push of an armed Full bass). */
private val SUB_PUSH_KEYS = setOf(Key.Enter, Key.DirectionCenter, Key.NumPadEnter)

/** SB-1: the sub's glyph by the clock (it opens the Sub sheet). */
const val STOP_SUB = "stop_sub"
internal const val SLOT_STATUS = "slot_status"
internal const val SLOT_SPEED = "slot_speed"
/** N13: the trip under the turn read-out (a skin with a hand; the hand itself is [STOP_HUB]). */
internal const val SLOT_TRIP = "slot_trip"
internal const val SLOT_CHOOSER = "slot_chooser"
internal const val SLOT_WORLD = "slot_world"
internal const val SLOT_APPS = "slot_apps"
internal const val SLOT_MUSIC = "slot_music"
/** CR-1: the Car row's id in the Settings world. */
internal const val SETTING_CAR = "open_car"
/** BO-1: Settings' Blackout row. */
internal const val SETTING_BLACKOUT = "blackout"
/** O1: the music panel over the home. */
internal const val SLOT_MUSIC_PANEL = "slot_music_panel"
/** AL-1: the maps app's alert on the home. */
internal const val SLOT_MAP_ALERT = "slot_map_alert"
internal const val SLOT_CALL = "slot_call"
/** Look C (design 31): the call's pill at the bottom of the free area. */
internal const val SLOT_IN_CALL_BELOW = "slot_in_call_below"
internal const val SLOT_PHONE = "slot_phone"
internal const val SLOT_NOTICES = "slot_notices"
internal const val SLOT_SETTINGS = "slot_settings"
internal const val SLOT_CAR = "slot_car"

/** A line of the Car world (its test tag). */
internal fun carLineTag(i: Int) = "car_line_$i"

/** A setting's row (its test tag). */
internal fun settingRowTag(id: String) = "setting_$id"
private const val CLEAR_ALL_KEY = "clear_all"

/** A row of the notifications list (its test tag). */
internal fun noticeRowTag(i: Int) = "notice_row_$i"
private const val PHONE_APP_KEY = "phone_app"

/** A row of the Calls world (its test tag). */
internal fun phoneRowTag(i: Int) = "phone_row_$i"
internal const val SLOT_LIBRARY = "slot_library"

/** A row of the library (its test tag). */
internal fun libraryRowTag(i: Int) = "library_row_$i"

/** An app's disc in the Apps world (its test tag). */
internal fun appTag(app: CarAppEntry) = "app_${app.id}"

/** O6: the home pad key a key is, or null. */
/**
 * KA-2 (#2, #3, the knob audit, which the owner approved; it replaces NX-1's Next): the music panel
 * and the Music world open with the knob's highlight on Play/Pause, so a push meant as "pause"
 * never skips the song.
 */
internal const val PANEL_OPENS_ON = PANEL_PLAY
internal const val MUSIC_OPENS_ON = MUSIC_PLAY

/** KA-2 (#2, #18): the Music world's knob order: previous, play, next, library, the lyrics, then the next songs. */
internal fun musicKnobOrder(stops: Set<String>, upNext: List<String>): List<String> =
    (listOf(MUSIC_PREV, MUSIC_PLAY, MUSIC_NEXT, MUSIC_LIBRARY, MUSIC_LYRICS) + upNext).filter { it in stops }

/** KA-2 (#3, #18): the music panel's knob order: previous, play, next, then the music app (its library), then Auto DJ. */
internal fun panelKnobOrder(stops: Set<String>): List<String> =
    listOf(PANEL_PREV, PANEL_PLAY, PANEL_NEXT, PANEL_APP, PANEL_DJ).filter { it in stops }

/** KA-2: [steps] on from [current] round [order]; from a stop not in it (the art, the seek bar), the first. Null when empty. */
internal fun knobCycle(order: List<String>, current: String?, steps: Int): String? {
    if (order.isEmpty()) return null
    val i = order.indexOf(current)
    return if (i < 0) order.first() else order[KnobList.step(i, steps, order.size)]
}

/**
 * LY-2: the line sung now and the next of [state]'s synced lyrics, for the home, ticking with the
 * song; null for anything else (plain lyrics, none, off): the title and artist then stay.
 */
@Composable
internal fun homeLyricOf(state: net.prototux.aare.lyrics.LyricsState?, np: net.prototux.aare.ui.car.NowPlaying?): HomeLyric? {
    val f = state as? net.prototux.aare.lyrics.LyricsState.Found ?: return null
    if (!f.lyrics.synced || np == null) return null
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    // The Reviewer's low: ticks only while playing (paused, the line can't change).
    LaunchedEffect(np.playing, np.updatedAtMs) {
        now = SystemClock.elapsedRealtime()
        while (np.playing) { delay(250); now = SystemClock.elapsedRealtime() }
    }
    val clock = net.prototux.aare.lyrics.LyricsClock(np.positionMs, np.updatedAtMs, if (np.playing) 1f else 0f, np.playing, np.durationMs)
    // `now` is read only inside the derived state, so the home (this function's caller) is
    // composed again only when the lines change, not on every tick.
    // LS-1: later by the route's delay (glided; its version read here, so a new estimate redraws).
    val lines by remember(f, clock) { derivedStateOf {
        net.prototux.aare.lyrics.LyricsSync.version
        HomeLyrics.lines(f.lyrics, clock.at(now), f.offsetMs + net.prototux.aare.lyrics.LyricsSync.offsetMs(now))
    } }
    return lines
}

/**
 * LY-2, LY-3, pure: the home card's lines at [positionMs]. The line sung and the next line with
 * words (blank lines skipped). Before the first line and in a blank (instrumental) line, a gap:
 * no line sung, the next one coming, and how far the wait has gone in [HomeLyric.GAP_DOTS] steps.
 */
object HomeLyrics {
    fun lines(lyrics: net.prototux.aare.lyrics.Lrc.Lyrics, positionMs: Long, offsetMs: Long): HomeLyric? {
        if (!lyrics.synced || lyrics.lines.isEmpty()) return null
        val all = lyrics.lines
        val i = net.prototux.aare.lyrics.Lrc.current(lyrics, positionMs, offsetMs)
        val nextAt = (i + 1 until all.size).firstOrNull { all[it].text.isNotBlank() }
        val next = nextAt?.let { all[it].text }.orEmpty()
        val cur = all.getOrNull(i)?.text.orEmpty()
        if (i >= 0 && cur.isNotBlank()) return HomeLyric(cur, next)
        // A gap: the dots fill from where it began (the song's start, or the blank line) to the next line.
        val from = if (i < 0) 0L else all[i].timeMs
        val to = nextAt?.let { all[it].timeMs }
        val at = positionMs - offsetMs
        val dots = if (to == null || to <= from) HomeLyric.GAP_DOTS
            else (1 + ((at - from).coerceAtLeast(0) * HomeLyric.GAP_DOTS / (to - from)).toInt()).coerceIn(1, HomeLyric.GAP_DOTS)
        return HomeLyric("", next, gap = true, dots = dots)
    }
}

/** DE-1: the dial's places as drawn, with their names (an app's from the car's list) and icons. */
@Composable
internal fun dialEntries(state: CarUiState, context: android.content.Context): List<DialEntry> =
    DialSlot.entries.map { slot ->
        val t = state.dial[slot] ?: DialTarget.Nothing
        val app = (t as? DialTarget.App)?.let { state.app(it.appId) }
        DialEntry(slot, t, dialLabel(t, app?.label), app?.icon)
    }

/** DE-1: a dial target's name, as the car and the phone show it; [appLabel] for an app ("Missing app" when it's gone). */
@Composable
fun dialLabel(t: DialTarget, appLabel: String? = null): String = when (t) {
    is DialTarget.Of -> androidx.compose.ui.res.stringResource(worldNameRes(t.world))
    DialTarget.Audiobooks -> androidx.compose.ui.res.stringResource(R.string.myplay_books_name)
    DialTarget.Lyrics -> androidx.compose.ui.res.stringResource(R.string.myplay_lyrics)
    DialTarget.Home -> androidx.compose.ui.res.stringResource(R.string.myplay_dial_home)
    DialTarget.Nothing -> androidx.compose.ui.res.stringResource(R.string.myplay_dial_nothing)
    DialTarget.Blackout -> androidx.compose.ui.res.stringResource(R.string.myplay_blackout)
    DialTarget.Sub -> androidx.compose.ui.res.stringResource(R.string.myplay_sub)
    DialTarget.SubToggle -> androidx.compose.ui.res.stringResource(R.string.myplay_sub_toggle)
    DialTarget.Dj -> androidx.compose.ui.res.stringResource(R.string.myplay_dj)
    is DialTarget.App -> appLabel ?: androidx.compose.ui.res.stringResource(R.string.myplay_dial_missing_app)
}

/** DE-1: the same, outside composition (the car's settings rows, the phone's page). */
fun dialLabel(context: android.content.Context, t: DialTarget, appLabel: String? = null): String = when (t) {
    is DialTarget.Of -> context.getString(worldNameRes(t.world))
    DialTarget.Audiobooks -> context.getString(R.string.myplay_books_name)
    DialTarget.Lyrics -> context.getString(R.string.myplay_lyrics)
    DialTarget.Home -> context.getString(R.string.myplay_dial_home)
    DialTarget.Nothing -> context.getString(R.string.myplay_dial_nothing)
    DialTarget.Blackout -> context.getString(R.string.myplay_blackout)
    DialTarget.Sub -> context.getString(R.string.myplay_sub)
    DialTarget.SubToggle -> context.getString(R.string.myplay_sub_toggle)
    DialTarget.Dj -> context.getString(R.string.myplay_dj)
    is DialTarget.App -> appLabel ?: context.getString(R.string.myplay_dial_missing_app)
}

fun worldNameRes(w: World): Int = when (w) {
    World.NAVIGATE -> R.string.myplay_world_navigate
    World.MUSIC -> R.string.myplay_world_music
    World.CALLS -> R.string.myplay_world_calls
    World.APPS -> R.string.myplay_world_apps
    World.CAR -> R.string.myplay_world_car
    World.SETTINGS -> R.string.myplay_world_settings
}

/** LY-1: the push keys whose release the lyrics view acts on. */
/** LY-2: the top row's lyrics strip: at most this wide (the owner's choice), not drawn narrower than the min; the glyphs' height. */
private val LYRICS_STRIP_MAX = 560.dp
private val LYRICS_STRIP_MIN = 240.dp
private val LYRICS_STRIP_HEIGHT = 72.dp

/** LS-1 part 2: how long a measurement's result stays up. */
private const val MEASURE_SHOWN_MS = 6_000L
private val LYRICS_PUSH_KEYS = setOf(Key.Enter, Key.DirectionCenter, Key.NumPadEnter)

/** SP-1: whether the speed shows where it comes from (CAR or GPS): the phone's picture, and the Developer check. */
val LocalSpeedSourceMark = androidx.compose.runtime.staticCompositionLocalOf { false }

/** LB-11: this drive so far ("12.3 km · 18 min"), from the car session's tally; null before a minute or outside one. */
val LocalDriveSoFar = androidx.compose.runtime.compositionLocalOf<String?> { null }

/** HN-2: the hints round the hub (their layer). */
internal const val SLOT_HINTS = "slot_hints"

internal fun padKeyOf(key: Key): HomePadKey? = when (key) {
    Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> HomePadKey.CENTER
    Key.DirectionUp -> HomePadKey.UP
    Key.DirectionDown -> HomePadKey.DOWN
    Key.DirectionLeft -> HomePadKey.LEFT
    Key.DirectionRight -> HomePadKey.RIGHT
    else -> null
}

/** Polish #4: where a notice with buttons puts the ring on the home. */
internal fun noticeRing(notice: CarNotice): String = if (notice.asked) noticeActionStop(0) else NOTICE_DISMISS

/** #5: the Navigate world's list and its rows (also test tags). */
internal const val SLOT_PLACES = "slot_places"
internal fun placeRowTag(i: Int) = "place_row_$i"

/** O7: the dial's world index for a pad direction: up, right, down, left (clockwise from the top). */
internal fun dialIndex(key: Key): Int? = when (key) {
    Key.DirectionUp -> 0
    Key.DirectionRight -> 1
    Key.DirectionDown -> 2
    Key.DirectionLeft -> 3
    else -> null
}

/**
 * SM-4: a stop's box, written only when it changed. The home reads the boxes while it is composed
 * (which stops are live, the shades' places), and a state map write, even of an equal box, composed
 * the whole home again after every layout of a stop (a turn's distance, a song's title).
 */
internal fun androidx.compose.runtime.snapshots.SnapshotStateMap<String, FocusGraph.Box>.putIfChanged(id: String, box: FocusGraph.Box) {
    if (this[id] != box) this[id] = box
}

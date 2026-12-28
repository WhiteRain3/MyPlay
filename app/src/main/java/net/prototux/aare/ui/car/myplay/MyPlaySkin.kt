package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.prototux.aare.car.SpeedReading
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Maneuver
import net.prototux.aare.host.templates.CarFormat
import net.prototux.aare.media.LibraryRow
import net.prototux.aare.media.MediaTransport
import net.prototux.aare.ui.car.CarAppEntry
import net.prototux.aare.ui.car.CarCall
import net.prototux.aare.ui.car.CarNotice
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.theme.MapColourFilter

/**
 * MyPlay (plan phase N, N1): a skin draws MyPlay's car screen in one design language (ORBIT, DECK,
 * RACE). It gets its colours and sizes ([SkinTokens]) and one composable per slot, a place the
 * engine offers; it never decides what a push does. The engine gives each slot its data ready to
 * show ([HomeSlots]), so a skin is drawing only.
 */
data class SkinTokens(
    val background: Color,
    val surface: Color,
    val onSurface: Color,
    val dim: Color,
    val accent: Color,
    val onAccent: Color,
    val corner: Dp,
    /** Room between a slot and the screen's edge. */
    val edge: Dp = 16.dp,
    /**
     * The map colour filter this skin suggests (N3), used only while the chosen look sets none;
     * null leaves the map as the app draws it.
     */
    val mapFilter: MapColourFilter? = null,
    /** N5: whether these are the night colours, for skins that draw more than the tokens. */
    val night: Boolean = true,
)

/**
 * N5: whether the slot being drawn holds the knob's ring, for a skin that draws its own focus ring
 * ([MyPlaySkin.drawsFocus]) on the part it chooses (ORBIT: the round part only).
 */
val LocalStopRinged = staticCompositionLocalOf { false }

/** The places the engine offers a skin. */
enum class Slot { TURN, STATUS, SPEED, HUB, SONG, CHOOSER, WORLD }

/**
 * HN-2: the hints round the hub: what the pad's directions open on the home (null: nothing, not
 * drawn; PL-R: left and right each their own). HN-3: no hints for taught buttons any more (the
 * owner's corner buttons send pad up and down, so the pad's own hints already show them).
 */
data class PadHints(
    val up: HomePadAction? = null,
    val down: HomePadAction? = null,
    val left: HomePadAction? = null,
    val right: HomePadAction? = null,
    /** The hub shows the speed (its box then holds the limit sign too: the disc sits lower in it). */
    val speedShown: Boolean = false,
) {
    val isEmpty get() = up == null && down == null && left == null && right == null

    companion object {
        /** From the home pad's mapping (when the home pad is on). */
        fun of(pad: Map<HomePadKey, HomePadAction>?): PadHints {
            fun at(k: HomePadKey) = pad?.get(k)?.takeIf { it != HomePadAction.NOTHING }
            return PadHints(at(HomePadKey.UP), at(HomePadKey.DOWN), at(HomePadKey.LEFT), at(HomePadKey.RIGHT))
        }
    }
}

/**
 * The next turn: the distance, then the road or instruction. Null fields are not known. [arrow] is
 * the maps app's own arrow picture when it sends one (phone guidance); else [direction], from the
 * route step's manoeuvre, when it is one MyPlay can draw; else neither (draw no direction at all).
 */
data class TurnSlot(val distance: String?, val road: String?, val arrow: Bitmap? = null, val direction: TurnDirection? = null,
    /** The lanes for this turn, when the maps app sends them (MyPlayLanes.kt); empty: none shown. */
    val lanes: List<LaneHint> = emptyList(),
    /** LN-1: the maps app's own picture of the lanes; when set it is drawn as it is, in place of [lanes]. */
    val lanesImage: androidx.compose.ui.graphics.ImageBitmap? = null,
    /**
     * Look C (18, 19): set when the maps app shows a message in the turn's place (arrived,
     * recalculating); [distance] is then its title and [road] its text.
     */
    val message: NavMessage? = null)

/** The turns a skin can draw an arrow for; anything else gets no arrow (never a guessed one). */
enum class TurnDirection { STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, U_TURN_LEFT, U_TURN_RIGHT;
    companion object {
        /** From androidx.car.app.navigation.model.Maneuver's type. */
        fun of(type: Int?): TurnDirection? = when (type) {
            Maneuver.TYPE_STRAIGHT, Maneuver.TYPE_DEPART -> STRAIGHT
            Maneuver.TYPE_TURN_SLIGHT_LEFT, Maneuver.TYPE_KEEP_LEFT -> SLIGHT_LEFT
            Maneuver.TYPE_TURN_NORMAL_LEFT -> LEFT
            Maneuver.TYPE_TURN_SHARP_LEFT -> SHARP_LEFT
            Maneuver.TYPE_TURN_SLIGHT_RIGHT, Maneuver.TYPE_KEEP_RIGHT -> SLIGHT_RIGHT
            Maneuver.TYPE_TURN_NORMAL_RIGHT -> RIGHT
            Maneuver.TYPE_TURN_SHARP_RIGHT -> SHARP_RIGHT
            Maneuver.TYPE_U_TURN_LEFT -> U_TURN_LEFT
            Maneuver.TYPE_U_TURN_RIGHT -> U_TURN_RIGHT
            else -> null
        }
    }
}

/**
 * The trip: the arrival time, formatted by the engine in the phone's 12 or 24 hour style (N1-2),
 * the distance and time left, and how much of the route is behind (0..1; null until known).
 */
data class TripSlot(
    val arrival: String?, val distanceLeft: String?, val timeLeft: String? = null, val progress: Float? = null,
    /** LB-11: with no route, this drive so far ("12.3 km · 18 min"); arrival, distance and time left are null then. */
    val thisDrive: String? = null,
)

/**
 * The song; its position as the player last told it ([positionMs] at [updatedAtMs], moving while
 * [playing]). [updatedAtMs] is on SystemClock.elapsedRealtime(), as the player samples it.
 */
data class SongSlot(
    val title: String, val subtitle: String, val playing: Boolean, val art: Bitmap?,
    val positionMs: Long = 0, val durationMs: Long = 0, val updatedAtMs: Long = 0,
    /** DJ-5: how far into the song (0..1) Auto DJ's next mix starts; null: none. */
    val mixAt: Float? = null,
)

/** DE-1: one place of the dial as drawn: what it opens, its name, and its icon or the app's. */
data class DialEntry(val slot: DialSlot, val target: DialTarget, val label: String, val icon: Bitmap? = null) {
    /** The world it opens, for its colour and icon; null for the others. */
    val world: World? get() = (target as? DialTarget.Of)?.world
}

/** LY-2: the home's lyric line (also its test tag). */
const val HOME_LYRIC_TAG = "home_lyric"

/**
 * LY-2, LY-3: the home card's lines: the line sung and the next. In a [gap] (the intro, an
 * instrumental) no line is sung; [dots] of [GAP_DOTS] show how far the wait has gone.
 */
data class HomeLyric(val current: String, val next: String, val gap: Boolean = false, val dots: Int = 0) {
    companion object { const val GAP_DOTS = 3 }
}

/**
 * N5: a route's progress from its distance left: the longest distance left seen on this route is
 * its length (the engine starts again when the route ends). Pure.
 */
object TripProgress {
    /** The new longest distance and the progress. */
    fun update(longest: Double?, left: Double?): Pair<Double?, Float?> {
        if (left == null || left < 0) return longest to null
        val l = maxOf(longest ?: 0.0, left)
        return l to if (l <= 0.0) null else (1 - left / l).toFloat().coerceIn(0f, 1f)
    }

    /** A Distance's value in metres (androidx.car.app.model.Distance's units). */
    fun meters(value: Double, unit: Int): Double? = when (unit) {
        Distance.UNIT_METERS -> value
        Distance.UNIT_KILOMETERS, Distance.UNIT_KILOMETERS_P1 -> value * 1000
        Distance.UNIT_MILES, Distance.UNIT_MILES_P1 -> value * 1609.344
        Distance.UNIT_FEET -> value * 0.3048
        Distance.UNIT_YARDS -> value * 0.9144
        else -> null
    }
}

/** O4: which corner parts are on screen, so the backdrop shades only behind them. */
data class BackdropParts(
    val turn: Boolean,
    val song: Boolean,
    /** SH-1: where the parts are on screen (null: not shown or not laid out yet), for shades that hug them. */
    val turnBox: FocusGraph.Box? = null,
    val songBox: FocusGraph.Box? = null,
    val statusBox: FocusGraph.Box? = null,
    /** SH-1: the driver's choice: soft shades behind the parts (true), or none. */
    val soft: Boolean = true,
)

/** N7: what the Music world shows. */
data class MusicPage(
    val song: SongSlot?,
    val transport: MediaTransport,
    /** LY-1: offer the Lyrics stop (parked, a song playing). */
    val lyrics: Boolean = false,
    /** DJ-5: Auto DJ can go on with this song ([PANEL_DJ], in the music panel). */
    val dj: Boolean = false,
)

/** N7: one level of a music app's library, as the skin draws it. */
data class LibraryPage(val title: String, val rows: List<LibraryRow>, val loading: Boolean, val error: String?)

/** N8: one row of the Calls world. */
data class PhoneRow(val title: String, val subtitle: String, val kind: Kind) {
    enum class Kind { RECENT, MISSED, FAVOURITE, PHONE_APP }
}

/** N8: what the Calls world shows; [permitted] false: the phone's permissions are missing. */
data class PhonePage(val rows: List<PhoneRow>, val loading: Boolean, val permitted: Boolean)

/** N8: one row of the notifications list; [action] is the label a push runs, if any. Null [notice]: Clear all. */
data class NoticeRow(val notice: CarNotice?, val text: String, val time: String, val action: String?)

/** N8: what the notifications list shows. */
data class NoticeListPage(val rows: List<NoticeRow>)

/** N9: one row of the Settings world: its title, the value shown ("On", "Dark"), and whether it is a switch that is on. */
/** KA-3 (#5, #6): [section] the part of Settings the row is in (shown for the ringed row); [icon] its own icon. */
data class SettingRow(
    val title: String, val value: String, val switch: Boolean, val on: Boolean, val note: String? = null,
    val section: String? = null, val icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
)

data class SettingsPage(val rows: List<SettingRow>)

/** KA-3 (#5): the line under a list's title naming the part the ring is in (its test tag). */
const val SETTING_SECTION_TAG = "setting_section"

/** N8: a notice's stops (also their test tags). */
const val NOTICE_DISMISS = "notice_dismiss"
fun noticeActionStop(i: Int) = "notice_action_$i"

/** N8: the stops of a ringing call (also their test tags). */
const val CALL_ANSWER = "call_answer"
const val CALL_DECLINE = "call_decline"

/** N7: the Music world's stops (also their test tags). */
const val MUSIC_ART = "music_art"
const val MUSIC_PREV = "music_prev"
const val MUSIC_PLAY = "music_play"
const val MUSIC_NEXT = "music_next"
const val MUSIC_LIBRARY = "music_library"
/** LY-1: the music world's Lyrics stop. */
const val MUSIC_LYRICS = "music_lyrics"
fun upNextStop(queueId: Long) = "music_up_$queueId"

/** O1: the music panel's stops (and their test tags). */
const val PANEL_SEEK = "panel_seek"
const val PANEL_PREV = "panel_prev"
const val PANEL_PLAY = "panel_play"
const val PANEL_NEXT = "panel_next"
const val PANEL_APP = "panel_app"
const val PANEL_DJ = "panel_dj"

/** What the home screen's slots show; null where there is nothing (no route, no song). */
data class HomeSlots(val turn: TurnSlot?, val trip: TripSlot?, val song: SongSlot?) {
    companion object {
        /**
         * [time] formats an epoch time as the phone shows times (12 or 24 hours); [nowMs] is now, for
         * an arrival the maps app doesn't give (ET-1: now plus the time left).
         */
        fun from(state: CarUiState, time: (Long) -> String, nowMs: Long = System.currentTimeMillis()): HomeSlots {
            val trip = state.trip
            val turn = if (trip != null) {
                val step = trip.steps.firstOrNull()
                val distance = trip.stepTravelEstimates.firstOrNull()?.remainingDistance?.let { CarFormat.distance(it.displayDistance, it.displayUnit) }
                val road = (step?.road ?: step?.cue ?: trip.currentRoad)?.toString()?.takeIf { it.isNotBlank() }
                if (distance == null && road == null) null else LaneHints.of(step).let { l ->
                    TurnSlot(distance, road, direction = TurnDirection.of(step?.maneuver?.type), lanes = l.hints, lanesImage = l.image)
                }
            } else state.phoneGuidance?.let { g ->
                TurnSlot(g.primary.takeIf { it.isNotBlank() }, g.secondary.takeIf { it.isNotBlank() }, arrow = g.arrow)
            }
            val est = trip?.destinationTravelEstimates?.firstOrNull()
            val show = state.tripTime
            val tripSlot = est?.let { e ->
                // ET-1: the arrival is the app's own, else now plus the time left; none when the time left is unknown.
                val left = e.remainingTimeSeconds.takeIf { it >= 0 }
                val arrivalMs = TripTime.arrivalMs(e.arrivalTimeAtDestination?.timeSinceEpochMillis, left, nowMs)
                TripSlot(arrivalMs?.takeIf { show.showsArrival }?.let(time),
                    e.remainingDistance?.let { CarFormat.distance(it.displayDistance, it.displayUnit) },
                    left?.takeIf { show.showsLeft }?.let { CarFormat.duration(it) })
            }
            val song = state.nowPlaying?.let { SongSlot(it.title, it.subtitle, it.playing, it.art, it.positionMs, it.durationMs, it.updatedAtMs) }
            return HomeSlots(turn, tripSlot, song)
        }
    }
}

interface MyPlaySkin {
    /** Stored in the settings once languages can be chosen (N15): never change it once released. */
    val id: String

    @Composable fun tokens(night: Boolean): SkinTokens

    @Composable fun Turn(turn: TurnSlot, modifier: Modifier)
    /**
     * N5: whether the skin draws the knob's ring itself (reading [LocalStopRinged] in each slot);
     * otherwise the engine draws a plain one around the whole slot.
     */
    val drawsFocus: Boolean get() = false

    /**
     * N5: drawn over the map and under the slots, e.g. a shade in the corners so their text reads.
     * O4: only behind the parts on screen ([parts]): no shade where nothing is drawn.
     */
    @Composable fun Backdrop(parts: BackdropParts, modifier: Modifier) = Unit

    /**
     * N13: a skin whose home is a hand of cards (DECK) instead of the hub and its dial (ORBIT): the
     * worlds it holds, in the order a knob turn walks them. At home a turn swings the hand (past
     * either end it goes on to the other home stops); a push opens the front card's world; Back
     * comes home with that card in front. Null: the hub and the dial.
     */
    val hand: List<World>? get() = null

    /**
     * N13: the hand at home, bottom right, with [front] in front; the music card carries [song].
     * Every card takes taps with [pick]: the front card opens, any other comes to the front (so a
     * tap is never caught by a card behind the one that was hit). Only for a skin with a [hand].
     */
    @Composable fun Hand(front: World, song: SongSlot?, ringed: Boolean, pick: (World) -> Unit, modifier: Modifier) = Unit

    /** N13: the trip under the turn read-out (a skin with a [hand]; ORBIT's hub shows it instead). */
    @Composable fun Trip(trip: TripSlot, modifier: Modifier) = Unit

    /**
     * F1: the narrow rail beside a full-screen app, on the driver's side, with the way home
     * ([home]). Its width is the skin's; the app takes the rest of the screen.
     */
    @Composable fun AppRail(home: () -> Unit, modifier: Modifier) = DefaultAppRail(home, modifier)

    /**
     * O3: whether an app has the rail beside it. Without it ([false], ORBIT) the app takes the
     * whole screen, grows out of the stop it was opened from, and Back shrinks it back there
     * ([EngineMemory]); the way home is Back, the car's Home (Menu) and holding Back.
     */
    val appRail: Boolean get() = true

    /** The hub: always there (the knob's way into the worlds), with the trip when there is a route. */
    @Composable fun Hub(trip: TripSlot?, modifier: Modifier)
    @Composable fun Song(song: SongSlot, modifier: Modifier)
    @Composable fun Status(modifier: Modifier)

    /**
     * Look C (18, 19): the skin draws the maps app's navigation messages (arrived, recalculating)
     * in the turn's place ([TurnSlot.message]); otherwise the app's own card shows them.
     */
    val drawsNavMessages: Boolean get() = false

    /**
     * Look C (23, 24): the colours a hosted maps app's screens take under this skin, from the car
     * theme's [base] scheme and [night] (the car's day or night); null: the car theme's own.
     */
    @Composable fun mapsAppScheme(base: androidx.compose.material3.ColorScheme, night: Boolean): androidx.compose.material3.ColorScheme? = null

    /**
     * Look C (35, the owner's option C): on the home the status (the clock, the outside temperature
     * and ice, the battery) is drawn with the song in its corner ([Song]), and with no song by
     * [NoSong]; the corner across the top is left to the map. Inside a world, [Status] as before.
     */
    val statusInSong: Boolean get() = false

    /** Look C (35): the song's corner with nothing playing, the status alone ([statusInSong] only). */
    @Composable fun NoSong(modifier: Modifier) = Unit

    /**
     * N3: whether this skin shows the speed (under the status). Only while it is drawn does the
     * engine read a speed at all; the phone's location is used only then (car/MyPlaySpeed.kt).
     */
    val showsSpeed: Boolean get() = false

    /**
     * O8: the speed is drawn in the hub ([HubSpeed]) rather than under the status. Only for a skin
     * with a hub (no [hand]).
     */
    val speedInHub: Boolean get() = false

    /** O8: the hub with the speed (null: none known yet, a dash) and its limit; by default the plain hub. */
    @Composable fun HubSpeed(trip: TripSlot?, speed: SpeedReading?, modifier: Modifier) = Hub(trip, modifier)

    /** The speed, or null when none is known (show a dash, never a guess). */
    @Composable fun Speed(reading: SpeedReading?, modifier: Modifier) = Unit
    /**
     * O7: the dial's worlds, clockwise from the top, one per pad direction (up, right, down, left):
     * a press of a direction opens that world. Null: all six worlds round the dial (a turn moves).
     */
    val dial: List<World>? get() = null

    /**
     * HN-3: the world in the dial's middle, not on a direction: the dial opens on it and a push
     * opens it (a knob turn moves onto the directions). Null: the dial opens on the last world.
     */
    val dialCentre: World? get() = null

    /**
     * Look C: the maps app's full-screen map draws no action strip or map buttons; the pad's centre
     * or Back opens them as a wheel (host/templates/ActionsWheel.kt).
     */
    val actionsWheel: Boolean get() = false

    /**
     * Look C (design 31): in a call, its pill sits at the bottom of the free area (the alert's place),
     * so the turn and lanes stay clear; at the top while a map alert takes that place.
     */
    val callAtBottom: Boolean get() = false

    /** OW-2: lists on a wheel: a tap on a row not ringed only brings it to the middle; a second tap runs it. */
    val tapRingsFirst: Boolean get() = false

    /** The dial's worlds ([dial], or all six), [selected] ringed. */
    @Composable fun Chooser(selected: World, modifier: Modifier)

    /**
     * DE-1: the owner's dial ([dial] skins): [entries] one per place, [ringed] the knob's. Skins
     * without their own draw the plain chooser.
     */
    @Composable fun Dial(entries: List<DialEntry>, ringed: DialSlot, modifier: Modifier) =
        Chooser(entries.firstNotNullOfOrNull { (it.target as? DialTarget.Of)?.world } ?: World.APPS, modifier)
    /** N6: how many apps one page of the Apps world holds. */
    val appsPerPage: Int get() = 10

    /**
     * N6: the Apps world, one page of [apps]; [ringed] is the one holding the ring (an index into
     * [apps]). Each app's part takes [tile] (its index), which the engine uses for the knob, the
     * pad and taps; the skin draws the ring on [ringed].
     */
    @Composable fun AppsWorld(apps: List<CarAppEntry>, ringed: Int, page: Int, pages: Int, tile: (Int) -> Modifier, modifier: Modifier)

    /**
     * N7: the Music world: the song (null when nothing plays), its buttons, the next songs, and the
     * way to the music app's library. Each stop takes `stop(id)` with its id ([MUSIC_ART],
     * [MUSIC_PREV], [MUSIC_PLAY], [MUSIC_NEXT], [MUSIC_LIBRARY], [upNextStop]); the skin draws
     * the ring on [ringed]. The artwork carries the progress bar: left and right seek there (R5-5).
     */
    @Composable fun MusicWorld(page: MusicPage, ringed: String, stop: (String) -> Modifier, modifier: Modifier)

    /** AL-1: whether this skin draws the maps app's alerts on the home itself ([MapAlertCard]). */
    val drawsMapAlerts: Boolean get() = false

    /**
     * AL-1: the maps app's alert on the home, compact, in the free lower middle (never over the
     * turn, the hub or the song): its icon, title, subtitle and up to two buttons ([mapAlertStop]),
     * each taking `stop(id)`; [ringed] as on the home.
     */
    @Composable fun MapAlertCard(alert: MapAlert, ringed: String?, stop: (String) -> Modifier, modifier: Modifier) = Unit

    /**
     * HN-2 (the owner's hints A, C, E and F): what each control does, round the hub, drawn at the
     * hub's own place ([modifier] is the hub's). Only what has an action is in [hints]. By default
     * none (DECK, the test skins).
     */
    @Composable fun PadHints(hints: PadHints, modifier: Modifier) = Unit

    /**
     * O1: the music panel, opened by a push on the home's song and drawn above it: the music app
     * ([PANEL_APP]), previous, play/pause and next ([PANEL_PREV], [PANEL_PLAY], [PANEL_NEXT]) and,
     * when the player can seek, the progress bar ([PANEL_SEEK], left and right seek there). Each
     * stop takes `stop(id)`; the skin draws the ring on [ringed]. Only a skin with a song slot
     * (no [hand]) is asked to draw it.
     */
    @Composable fun MusicPanel(page: MusicPage, ringed: String, stop: (String) -> Modifier, modifier: Modifier) = Unit

    /**
     * N7: a music app's library: one level's rows ([LibraryPage]); [ringed] holds the ring. Each row
     * takes `row(i)`; [art] loads a row's artwork. The skin keeps the ringed row in view.
     */
    @Composable fun Library(page: LibraryPage, ringed: Int, art: suspend (LibraryRow, Int) -> Bitmap?, row: (Int) -> Modifier, modifier: Modifier)

    /**
     * N8: a call ringing, over everything: Answer ([CALL_ANSWER]) and, when MyPlay may end calls
     * ([canEnd]), Decline ([CALL_DECLINE]); each takes `stop(id)`; the ring is on [ringed].
     */
    @Composable fun Ringing(call: CarCall, canEnd: Boolean, ringed: String, stop: (String) -> Modifier, modifier: Modifier)

    /**
     * N8: a call in progress: a strip at the top of the home with the caller and the time, which
     * opens the phone ([STOP_CALL]), and Hang up ([STOP_HANG_UP]) when [canEnd]; [ringed] as on the home.
     */
    @Composable fun InCall(call: CarCall, canEnd: Boolean, ringed: String?, stop: (String) -> Modifier, modifier: Modifier)

    /**
     * N8: the Calls world: recent calls, favourites and, last, the phone app (keypad, all contacts).
     * Each row takes `row(i)`; the ring is on [ringed]; the skin keeps it in view.
     */
    @Composable fun PhoneWorld(page: PhonePage, ringed: Int, row: (Int) -> Modifier, modifier: Modifier)

    /**
     * N8: a notice (a message, a reminder) at the top for a few seconds: its icon, title and text
     * ([hideText] while driving for a message), its actions ([noticeActionStop]) and Dismiss
     * ([NOTICE_DISMISS]); each takes `stop(id)`; [ringed] as on the home.
     */
    @Composable fun Notice(notice: CarNotice, hideText: Boolean, ringed: String?, stop: (String) -> Modifier, modifier: Modifier)

    /** N8: the bell under the clock with the number of unseen notifications ([count] > 0; the engine hides it at 0). */
    @Composable fun Bell(count: Int, ringed: Boolean, modifier: Modifier)

    /** SB-1: the colours the sub's glyph and sheet are drawn in; the default takes the tokens'. */
    @Composable fun subColours(): SubColours {
        val t = LocalSkinTokens.current
        return SubColours(t.onSurface, t.dim, t.dim.copy(alpha = 0.35f), t.accent, Color(0xFFFF8A3D), t.surface, t.onAccent)
    }

    /** SB-1: the sub's glyph under the clock (and the bell); [ringed] when the knob's ring is on it. */
    @Composable fun SubGlyph(sub: net.prototux.aare.sub.SubState, nowElapsedMs: Long, ringed: Boolean, modifier: Modifier) {
        val c = subColours()
        Box(modifier.padding(top = 8.dp).let { if (ringed) it.border(3.dp, c.accent, CircleShape) else it }.padding(4.dp)) {
            SubGlyphFace(sub, nowElapsedMs, c, 48.dp)
        }
    }

    /** SB-1: the Sub sheet in the middle of the screen ([SubSheetFace]). */
    @Composable fun SubSheet(
        sub: net.prototux.aare.sub.SubState, view: SubSheetView, nowElapsedMs: Long,
        onTapArc: () -> Unit, onTapChip: (String) -> Unit, onHold: (String, Boolean) -> Unit, modifier: Modifier,
    ) {
        Box(modifier, contentAlignment = Alignment.Center) { SubSheetFace(sub, view, nowElapsedMs, subColours(), onTapArc, onTapChip, onHold) }
    }

    /** DJ: Auto DJ's driving screen over the map, between the home's turn, hub and clock. */
    @Composable fun AutoDj(view: DjView, onPush: () -> Unit, onStyle: (net.prototux.aare.dj.MixStyle) -> Unit, modifier: Modifier) {
        Box(modifier) { DjScaled { AutoDjFace(view, djColours(), djCards, onPush, onStyle) } }
    }

    /** DJ: the colours of its screens (deck A or the song now, deck B or the next one). */
    @Composable fun djColours(): DjColours {
        val t = LocalSkinTokens.current
        return DjColours(t.onSurface, t.dim, t.dim.copy(alpha = 0.35f), t.surface, t.dim.copy(alpha = 0.3f), t.background, t.accent, Color(0xFFFFC24A), t.onAccent)
    }

    /** DJ: square parts in place of round ones. */
    val djCards: Boolean get() = true

    /** DJ: its screens are laid out at 1280x720 and brought to the car's size as the rest of the look is. */
    @Composable fun DjScaled(content: @Composable () -> Unit) = content()

    /**
     * DJ-5: Auto DJ's place on the home ([DjStripFace]): the strip, at most [room] wide, or its round button. [ringed]: the
     * knob's ring is on it; [tap] as there; [on] goes on the drawn shape. By default none is drawn, and the engine offers none.
     */
    @Composable fun DjHomeStrip(strip: DjStrip, room: Dp, ringed: Boolean, tap: (Int) -> Unit, on: Modifier) = Unit

    /** DJ-5: the outline the lyrics get in that place, while Auto DJ plays, when the knob's ring is on them. */
    @Composable fun Modifier.djLyricsFocus(ringed: Boolean): Modifier = this

    /** LY-3: the home's lyrics card, [width] wide; the default draws [LyricsCard] in the artwork's colours, else the tokens'. */
    @Composable fun HomeLyrics(card: HomeLyricCard, width: Dp, modifier: Modifier) {
        val t = LocalSkinTokens.current
        LyricsCard(card, LyricsTheme(t.surface, t.onSurface, t.accent), width, modifier)
    }

    /** LY-3: the card goes beside the top corner's column (DECK: the clock and speed), not under it (ORBIT: the bell). */
    val lyricsBesideStatus: Boolean get() = false

    /**
     * LY-2: on the home, with the status in the song's corner ([statusInSong]), the lyrics are a strip in the
     * top row, [strip][bell][sub], at the glyphs' height, its right edge fixed (ORBIT).
     */
    val lyricsInTopRow: Boolean get() = false

    /** LY-2: the strip, [width] wide, [height] high; [glass]: over a maps app's picture. */
    @Composable fun HomeLyricsStrip(card: HomeLyricCard, width: Dp, height: Dp, glass: Boolean, modifier: Modifier) {
        val t = LocalSkinTokens.current
        LyricsStrip(card, LyricsTheme(t.surface, t.onSurface, t.accent), width, height, glass, t.night, modifier)
    }

    /**
     * N8: the notifications list over the home: one row per notification and, last, Clear all.
     * Each row takes `row(i)`; the ring is on [ringed]; the skin keeps it in view.
     */
    @Composable fun NoticeList(page: NoticeListPage, ringed: Int, row: (Int) -> Modifier, modifier: Modifier)

    /** N9: the Car world: the car's data, one row per line, to read (nothing to push); the ring is on [ringed]. */
    @Composable fun CarWorld(lines: List<Pair<String, String>>, ringed: Int, row: (Int) -> Modifier, modifier: Modifier)

    /** N9: the Settings world: one row per setting, its value shown; each row takes `row(i)`; the ring is on [ringed]. */
    @Composable fun SettingsWorld(page: SettingsPage, ringed: Int, row: (Int) -> Modifier, modifier: Modifier)

    /**
     * MyPlay (#5): the Navigate world's list: the maps app first, then Home and the saved places
     * ([SettingRow.title] the name, [SettingRow.value] empty); each row takes `row(i)`. By default
     * drawn as the Settings world's list.
     */
    @Composable fun PlacesWorld(page: SettingsPage, ringed: Int, row: (Int) -> Modifier, modifier: Modifier) = SettingsWorld(page, ringed, row, modifier)

    /** A world not drawn yet by this skin (the chunks after N1 replace it world by world). */
    @Composable fun WorldPlaceholder(world: World, modifier: Modifier)

    /**
     * Polish #1: the short line at the top (a gesture's, the ice's, the phone's heat): null, the
     * plain pill (GestureLine.kt); a skin may draw it in its own style.
     */
    val gestureLine: (@Composable (String, Modifier) -> Unit)? get() = null

    /** Look C (design 10): how the skin draws parked search's letter ring; null: the plain keyboard. */
    val letterRing: (@Composable (LetterRingInput, Modifier) -> Unit)? get() = null

    /**
     * N3: whether [slot] covers the map, so the maps app keeps its arrow and its own signs out of
     * it. The corner slots do; the chooser and a world's page come and go over the middle, and
     * counting them would make the map jump each time, so by default they do not.
     */
    fun coversMap(slot: Slot): Boolean = slot != Slot.CHOOSER && slot != Slot.WORLD

    /**
     * MC-1: the map's free area is centred on the screen (MapGeometry.centred), so the app's arrow
     * is in the middle. Then only the hard parts count: the slots [coversMap] names, and what the
     * skin marks itself (a disc beside its text); text may lie over the map.
     */
    val mapAreaCentred: Boolean get() = false
}

internal val LocalSkinTokens = staticCompositionLocalOf<SkinTokens> { error("no MyPlay skin") }

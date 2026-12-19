package net.prototux.aare.ui.car.myplay

import net.prototux.aare.sub.myplaySubIndicator
import androidx.compose.material.icons.rounded.Speaker
import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.car.SpeedRules
import net.prototux.aare.car.SpeedSourceMode
import net.prototux.aare.car.myplaySpeedLimitMargin
import net.prototux.aare.car.myplayDriveWarnings
import net.prototux.aare.car.myplayLimitPulse
import net.prototux.aare.car.myplayGestureLine
import net.prototux.aare.car.myplaySpeedSource
import net.prototux.aare.ui.car.CarAppKind
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.car.HomeMaps
import net.prototux.aare.ui.car.myplayHomeMaps

/**
 * MyPlay (plan phase N, N9): the settings the Settings world offers in the car, as plain data, so
 * the skin draws them and tests walk them with a fake. Only what a driver changes from the car;
 * the rest stays in the phone app. A setting is a switch or a choice ([SettingItem]).
 */
sealed interface SettingItem {
    /** Stable: the ring stays on it across changes. */
    val id: String
    val title: String

    /** [note]: shown under the title; with [canTurnOn] false a push cannot turn it on (it can still be turned off). */
    data class Toggle(
        override val id: String, override val title: String, val on: Boolean,
        val canTurnOn: Boolean = true, val note: String? = null, val set: (Boolean) -> Unit,
    ) : SettingItem

    /** [options]: value to label; a push steps to the next one, round. */
    /** CR-1: a row that opens another page (Car data from Settings); [value] shown at its end, if any. */
    data class Open(override val id: String, override val title: String, val value: String? = null, val open: () -> Unit) : SettingItem

    data class Choice(
        override val id: String, override val title: String, val options: List<Pair<String, String>>, val selected: String,
        val select: (String) -> Unit,
    ) : SettingItem {
        val label: String get() = options.firstOrNull { it.first == selected }?.second ?: options.firstOrNull()?.second.orEmpty()
        val next: String get() {
            val i = options.indexOfFirst { it.first == selected }
            return options[(i + 1).mod(options.size)].first
        }
    }
}

interface SettingsSource {
    /** The settings as they are now (read again after each change). */
    fun items(): List<SettingItem>
}

/** The car's real settings (the phone's stored ones, applied at once by the car runtime's listener). */
internal class CarSettingsSource(private val context: Context, private val state: CarUiState) : SettingsSource {
    private val settings = Settings(context)
    private fun s(id: Int) = context.getString(id)

    override fun items(): List<SettingItem> = listOf(
        SettingItem.Choice(
            "colors", s(R.string.setup_choice_colors),
            listOf(Settings.THEME_AUTO to s(R.string.setup_choice_colors_auto), Settings.THEME_DARK to s(R.string.setup_choice_dark),
                Settings.THEME_LIGHT to s(R.string.setup_choice_light)),
            settings.carTheme,
        ) { settings.carTheme = it },
        SettingItem.Choice(
            "home_maps", s(R.string.myplay_home_maps_title),
            listOf(HomeMaps.LAST to s(R.string.myplay_home_maps_last)) +
                state.apps.filter { it.kind == CarAppKind.NAVIGATION }.map { HomeMaps.chosen(it.packageName) to it.label } +
                listOf(HomeMaps.ASK to s(R.string.myplay_home_maps_ask)),
            settings.myplayHomeMaps,
        ) { settings.myplayHomeMaps = it },
        SettingItem.Choice(
            "speed_source", s(R.string.myplay_setting_speed),
            listOf(SpeedSourceMode.AUTO.id to s(R.string.myplay_setting_speed_auto), SpeedSourceMode.CAR.id to s(R.string.myplay_setting_speed_car),
                SpeedSourceMode.OFF.id to s(R.string.myplay_off)),
            settings.myplaySpeedSource.id,
        ) { settings.myplaySpeedSource = SpeedSourceMode.byId(it) },
        // N20: how far over the map's limit before the speed turns amber (silent; Off: never).
        SettingItem.Choice(
            "speed_limit_margin", s(R.string.myplay_setting_speed_limit_margin),
            SpeedRules.MARGINS.map { m ->
                m.toString() to if (m == SpeedRules.MARGIN_OFF) s(R.string.myplay_off) else context.getString(R.string.myplay_setting_speed_limit_margin_by, m)
            },
            settings.myplaySpeedLimitMargin.toString(),
        ) { settings.myplaySpeedLimitMargin = it.toInt() },
        // ET-1: a route's time: the time left, the arrival time, or both.
        SettingItem.Choice(
            "trip_time", s(R.string.myplay_setting_trip_time),
            listOf(TripTimeShow.BOTH.id to s(R.string.myplay_setting_trip_time_both), TripTimeShow.LEFT.id to s(R.string.myplay_setting_trip_time_left),
                TripTimeShow.ARRIVAL.id to s(R.string.myplay_setting_trip_time_arrival)),
            settings.myplayTripTime.id,
        ) { settings.myplayTripTime = TripTimeShow.byId(it) },
        // O2: how long a panel over the map (the music panel, the dial) stays open untouched.
        SettingItem.Choice(
            "panel_timeout", s(R.string.myplay_setting_panel_timeout),
            PanelTimeout.CHOICES.map { t ->
                t.toString() to if (t == PanelTimeout.NEVER) s(R.string.myplay_setting_panel_timeout_never) else context.getString(R.string.myplay_setting_panel_timeout_after, t)
            },
            settings.myplayPanelTimeout.toString(),
        ) { settings.myplayPanelTimeout = it.toInt() },
        // O2b: a maps app full screen goes back home when untouched (off by default).
        SettingItem.Choice(
            "maps_idle_home", s(R.string.myplay_setting_maps_idle_home),
            MapsIdleHome.CHOICES.map { m ->
                m.toString() to if (m == MapsIdleHome.OFF) s(R.string.myplay_off) else context.getString(R.string.myplay_setting_maps_idle_home_after, m)
            },
            settings.myplayMapsIdleHome.toString(),
        ) { settings.myplayMapsIdleHome = it.toInt() },
        // SH-1: the shade behind ORBIT's parts.
        SettingItem.Choice(
            "orbit_shade", s(R.string.myplay_setting_orbit_shade),
            listOf(ORBIT_SHADE_SOFT to s(R.string.myplay_setting_orbit_shade_soft), ORBIT_SHADE_NONE to s(R.string.myplay_setting_orbit_shade_none)),
            settings.myplayOrbitShade,
        ) { settings.myplayOrbitShade = it },
        // O11: the info-only home (ORBIT, with the home pad on).
        SettingItem.Toggle("info_home", s(R.string.myplay_setting_info_home), settings.myplayInfoHome) { settings.myplayInfoHome = it },
        SettingItem.Toggle("gesture_line", s(R.string.myplay_setting_gesture_line), settings.myplayGestureLine) { settings.myplayGestureLine = it },
        SettingItem.Toggle("drive_warnings", s(R.string.myplay_setting_drive_warnings), settings.myplayDriveWarnings) { settings.myplayDriveWarnings = it },
        SettingItem.Toggle("limit_pulse", s(R.string.myplay_setting_limit_pulse), settings.myplayLimitPulse) { settings.myplayLimitPulse = it },
        SettingItem.Toggle("banners", s(R.string.setup_switch_message_notifications), settings.messageBanners) { settings.messageBanners = it },
        SettingItem.Toggle("read_aloud", s(R.string.msg_toggle_read_aloud_title), settings.readMessagesAloud) { settings.readMessagesAloud = it },
        SettingItem.Toggle("car_audio", s(R.string.setup_switch_audio_next_connection), settings.carAudio) { settings.carAudio = it },
        passenger(),
    ) + listOfNotNull(
        // SB-1: the sub's glyph, only while AudiSub reports a sub (the setting is kept either way).
        state.sub?.let { SettingItem.Toggle("sub_glyph", s(R.string.myplay_setting_sub_glyph), settings.myplaySubIndicator) { settings.myplaySubIndicator = it; state.subIndicator = it } },
    ) + dialRows()

    /**
     * DE-1: the dial's edit mode in the car: a row per place (up, right, down, left, the push); the
     * knob picks the row, a push steps it to the next choice (the worlds, Audiobooks, the lyrics,
     * home, nothing, then the car's apps). Saved at once, as the phone's Dial page saves.
     */
    private fun dialRows(): List<SettingItem> {
        val dial = settings.myplayDial
        val apps = state.apps
        val options = Dial.choices(apps.map { it.id }).map { t -> t.id to dialLabel(context, t, (t as? DialTarget.App)?.let { a -> apps.firstOrNull { it.id == a.appId }?.label }) }
        return listOf(
            DialSlot.UP to R.string.myplay_dial_up, DialSlot.RIGHT to R.string.myplay_dial_right, DialSlot.DOWN to R.string.myplay_dial_down,
            DialSlot.LEFT to R.string.myplay_dial_left, DialSlot.CENTRE to R.string.myplay_dial_centre,
        ).map { (slot, title) ->
            val current = dial.getValue(slot)
            // A target no longer offered (an app removed) is still shown as chosen.
            val opts = if (options.any { it.first == current.id }) options else options + (current.id to dialLabel(context, current))
            SettingItem.Choice("dial_${slot.id}", s(title), opts, current.id) { id ->
                DialTarget.byId(id)?.let { settings.myplayDial = settings.myplayDial + (slot to it) }
            }
        }
    }

    /**
     * S-1: passenger mode lifts every driving restriction. From the car it can always be turned off,
     * but turned on only while the car is stopped (the phone app is unchanged). While it is off, the
     * car's driving state is [CarUiState.drivingRestricted].
     */
    private fun passenger(): SettingItem.Toggle {
        val on = settings.ignoreDriving
        val moving = !on && state.drivingRestricted
        return SettingItem.Toggle(
            "passenger", s(R.string.setup_switch_passenger), on, canTurnOn = !moving,
            note = if (moving) s(R.string.myplay_setting_passenger_stopped) else null,
        ) { v -> if (!v || !(state.drivingRestricted && !settings.ignoreDriving)) settings.ignoreDriving = v }
    }
}

/** KA-3 (#5): one rule for every list the knob walks (Settings, Car, Navigate, Calls): it wraps round, as home, Apps and Music do. */
internal object KnobList {
    /** The index [by] steps from [i] in a list of [n], round past either end; [i] for an empty list. */
    fun step(i: Int, by: Int, n: Int): Int = if (n <= 0) i else (i + by).mod(n)
}

/**
 * KA-3 (#5, #6): the Settings world in a few parts, in this order, so a driver knows where they are
 * and the dial's rows (last) are a few turns back from the top (the list wraps round). Each setting
 * has an icon of its own. Ids not named here go with the screen.
 */
enum class SettingSection(val label: Int) {
    // Driving first: its first row is Car data, the page a driver opens most from here (CR-1).
    DRIVING(R.string.myplay_section_driving),
    SCREEN(R.string.myplay_section_screen),
    SOUND(R.string.myplay_section_sound),
    DIAL(R.string.myplay_section_dial),
}

internal object SettingLook {
    fun section(id: String): SettingSection = when {
        id.startsWith("dial_") -> SettingSection.DIAL
        id in setOf(SETTING_CAR, "speed_source", "speed_limit_margin", "limit_pulse", "drive_warnings", "maps_idle_home", "home_maps", "trip_time", "passenger") -> SettingSection.DRIVING
        id in setOf("car_audio", "banners", "read_aloud", "sub_glyph") -> SettingSection.SOUND
        else -> SettingSection.SCREEN
    }

    fun icon(id: String): ImageVector = when (id) {
        SETTING_CAR -> Icons.Rounded.DirectionsCar
        "colors" -> Icons.Rounded.Palette
        "orbit_shade" -> Icons.Rounded.Gradient
        "info_home" -> Icons.Rounded.Home
        "gesture_line" -> Icons.Rounded.Gesture
        "panel_timeout" -> Icons.Rounded.Timer
        "home_maps" -> Icons.Rounded.Navigation
        "trip_time" -> Icons.Rounded.Schedule // ET-1
        "maps_idle_home" -> Icons.Rounded.Map
        "speed_source" -> Icons.Rounded.Speed
        "speed_limit_margin" -> Icons.Rounded.Straighten
        "limit_pulse" -> Icons.Rounded.Animation
        "drive_warnings" -> Icons.Rounded.AcUnit
        "passenger" -> Icons.Rounded.People
        "car_audio" -> Icons.AutoMirrored.Rounded.VolumeUp
        "banners" -> Icons.Rounded.Notifications
        "read_aloud" -> Icons.Rounded.RecordVoiceOver
        "sub_glyph" -> Icons.Rounded.Speaker // SB-1
        else -> if (id.startsWith("dial_")) Icons.Rounded.Explore else Icons.Rounded.Tune
    }

    /** [items] in their parts' order, each part keeping its own order. */
    fun <T> ordered(items: List<T>, id: (T) -> String): List<T> = items.sortedBy { section(id(it)).ordinal }
}

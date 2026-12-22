package net.prototux.aare.ui.phone.next

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Gamepad
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.prototux.aare.R
import net.prototux.aare.SettingsBackup
import org.json.JSONObject

/**
 * SV-1: the parts of MyPlay a settings file can change, so the preview says what a load changes in
 * words the owner knows (the file's keys are internal). In the order the preview lists them.
 */
enum class BackupArea(val label: Int, val icon: ImageVector) {
    DIAL(R.string.next_backup_area_dial_label, Icons.Outlined.Explore),
    BUTTONS(R.string.next_backup_area_buttons_label, Icons.Outlined.Gamepad),
    LOOK(R.string.next_backup_area_look_label, Icons.Outlined.Palette),
    LYRICS(R.string.next_backup_area_lyrics_label, Icons.Outlined.Lyrics),
    DJ(R.string.next_backup_area_dj_label, Icons.Outlined.Album),
    APPS(R.string.next_backup_area_apps_label, Icons.Outlined.Apps),
    MAPS(R.string.next_backup_area_maps_label, Icons.Outlined.Speed),
    MESSAGES(R.string.next_backup_area_messages_label, Icons.Outlined.Chat),
    CONNECTION(R.string.next_backup_area_connection_label, Icons.Outlined.Usb),
    OTHER(R.string.next_backup_area_other_label, Icons.Outlined.Tune),
}

/** Which part a setting belongs to; anything not named here is "Other options". Pure. */
fun backupAreaOf(key: String): BackupArea = when {
    key == "myplay_dial" || key == "myplay_home_pad" -> BackupArea.DIAL
    key.startsWith("myplay_lyrics") -> BackupArea.LYRICS
    key.startsWith("myplay_dj_") -> BackupArea.DJ
    key in BUTTON_KEYS || key.startsWith("myplay_gesture_") -> BackupArea.BUTTONS
    key in LOOK_KEYS || LOOK_PREFIXES.any { key.startsWith(it) } -> BackupArea.LOOK
    key in APP_KEYS || key.startsWith("standalone_") || key.startsWith("browser") -> BackupArea.APPS
    key in MAPS_KEYS || key.startsWith("myplay_speed_") || key.startsWith("myplay_maps_") -> BackupArea.MAPS
    key in MESSAGE_KEYS || key.startsWith("auto_reply") -> BackupArea.MESSAGES
    key in CONNECTION_KEYS -> BackupArea.CONNECTION
    else -> BackupArea.OTHER
}

private val BUTTON_KEYS = setOf(
    "myplay_buttons", "myplay_button_codes", "myplay_learned_buttons", "myplay_mirror_turns",
    "myplay_hosted_seek_s", "myplay_video_wheel_jump", "log_car_input",
)
private val LOOK_KEYS = setOf(
    "car_theme", "car_style", "wallpaper", "dark_bar", "show_weather", "show_calendar", "car_density", "car_text_size",
    "car_control_size", "myplay_map_filter", "myplay_orbit_shade", "myplay_info_home", "myplay_looks", "call_bar_x", "call_bar_y",
)
private val LOOK_PREFIXES = listOf("style_", "rail_", "dashboard_", "myplay_look_", "myplay_layout_", "myplay_status_", "myplay_clock_", "myplay_engine_")
private val APP_KEYS = setOf("app_order", "hidden_apps", "phone_screen", "car_data_app", "assistant_pkg", "myplay_video_app", "last_media", "resume_media")
private val MAPS_KEYS = setOf("myplay_trip_time", "car_gps", "last_nav", "myplay_home_maps", "myplay_panel_timeout", "myplay_fill_standard_limits", "myplay_limit_pulse", "myplay_drive_warnings")
private val MESSAGE_KEYS = setOf("message_banners", "group_messages", "dnd_driving", "read_messages", "calls_on_phone_speaker")
private val CONNECTION_KEYS = setOf("wireless", "max_video_height", "prefer_60fps", "force_h264", "constant_bitrate_video", "car_audio", "verbose_protocol_log", "check_updates")

/** What loading a file would do: how many settings change in each part, and how many entries are left out. */
data class BackupPreview(val changes: Map<BackupArea, Int>, val leftOut: Int, /** Entries this MyPlay can load, changed or not. */ val loadable: Int = changes.values.sum()) {
    val total: Int get() = changes.values.sum()
}

/**
 * The preview of [imported] over the settings now ([current], a getAll() map): only values that differ
 * count (a file saved on this phone and loaded back changes nothing). Settings not in the file stay
 * as they are. Pure.
 */
fun backupPreview(current: Map<String, Any?>, imported: SettingsBackup.Imported): BackupPreview {
    val changed = imported.values.filter { (k, v) -> current[k] != v }.keys
    val byArea = changed.groupingBy(::backupAreaOf).eachCount()
    return BackupPreview(BackupArea.entries.mapNotNull { a -> byArea[a]?.let { a to it } }.toMap(), imported.skipped.size, imported.values.size)
}

/** What reading a chosen file gave: a preview to show, a file from a newer MyPlay, or one that can't be read. */
sealed interface BackupRead {
    data class Ready(val imported: SettingsBackup.Imported, val preview: BackupPreview) : BackupRead
    data class Newer(val version: Int) : BackupRead
    data object Broken : BackupRead
}

/** [text]: the file's contents. A newer format is told apart from a broken file; nothing is written here. Pure. */
fun readBackup(text: String, current: Map<String, Any?>): BackupRead {
    val json = runCatching { JSONObject(text) }.getOrNull() ?: return BackupRead.Broken
    val version = SettingsBackup.versionOf(json)
    if (version > SettingsBackup.FORMAT_VERSION) return BackupRead.Newer(version)
    val imported = runCatching { SettingsBackup.import(json) }.getOrNull() ?: return BackupRead.Broken
    return BackupRead.Ready(imported, backupPreview(current, imported))
}

/** The preview's line under its title: how many settings change, or that nothing does. */
@Composable
internal fun backupPreviewSub(preview: BackupPreview): String = when {
    preview.total > 0 -> stringResource(R.string.next_backup_changes_help, preview.total)
    // SV-1 review: every entry left out is not "they match this phone".
    preview.loadable == 0 && preview.leftOut > 0 -> stringResource(R.string.next_backup_none_usable_help)
    else -> stringResource(R.string.next_backup_nothing_help)
}

/** The preview sheet (SV-1): what changes, part by part, before anything is written. */
@Composable
fun NextBackupPreviewSheet(preview: BackupPreview, onLoad: () -> Unit, onCancel: () -> Unit) {
    NextSheet(stringResource(R.string.next_backup_preview_label), onCancel, sub = backupPreviewSub(preview)) {
        BackupPreviewBody(preview, onLoad, onCancel)
    }
}

/** The sheet's contents, apart from its frame (the screenshots draw them in a plain one). */
@Composable
internal fun BackupPreviewBody(preview: BackupPreview, onLoad: () -> Unit, onCancel: () -> Unit) {
    if (preview.changes.isNotEmpty()) NextCard(Modifier.testTag("backup-preview")) {
        preview.changes.entries.forEachIndexed { i, (area, n) ->
            if (i > 0) NextDivider(16.dp)
            NextRow(stringResource(area.label), icon = area.icon) { NextValue(n.toString()) }
        }
    }
    NextNote(stringResource(R.string.next_backup_rest_help))
    if (preview.leftOut > 0) NextNote(stringResource(R.string.next_more_left_out_help, preview.leftOut))
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NextButton(stringResource(R.string.common_cancel), onCancel, Modifier.weight(1f), ButtonKind.GHOST)
        NextButton(stringResource(R.string.next_more_load_button_label), onLoad, Modifier.weight(1f), enabled = preview.total > 0)
    }
}

/** A file from a newer MyPlay (SV-1): said plainly, nothing written. */
@Composable
fun NextBackupNewerSheet(onClose: () -> Unit) {
    NextSheet(stringResource(R.string.next_backup_newer_label), onClose) { BackupNewerBody(onClose) }
}

@Composable
internal fun BackupNewerBody(onClose: () -> Unit) {
    Text(stringResource(R.string.next_backup_newer_info), style = NextType.Value, color = NextColors.Text2)
    Spacer(Modifier.height(16.dp))
    NextButton(stringResource(R.string.common_close), onClose, Modifier.fillMaxWidth(), ButtonKind.GHOST)
}

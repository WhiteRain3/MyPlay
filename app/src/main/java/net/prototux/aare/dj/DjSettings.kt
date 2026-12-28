package net.prototux.aare.dj

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit
import net.prototux.aare.Settings

/** The DJ's settings. The order and the style move in a backup; the source and the picked folders belong to this phone. */
const val KEY_DJ_SOURCE = "myplay_dj_source"
const val KEY_DJ_ORDER = "myplay_dj_order"
const val KEY_DJ_STYLE = "myplay_dj_style"
/** Folders picked with Android's folder picker: they only mean something on this phone. */
const val KEY_DJ_FOLDERS = "myplay_dj_folders"

/** Songs are not looked at ahead of time, until this is turned off again. */
const val KEY_DJ_CHECK_PAUSED = "myplay_dj_check_paused"

var Settings.djCheckPaused: Boolean
    get() = prefs.getBoolean(KEY_DJ_CHECK_PAUSED, false)
    set(v) = prefs.edit { putBoolean(KEY_DJ_CHECK_PAUSED, v) }

/** What Auto DJ plays: a [DjSource.id]. */
var Settings.djSource: String
    get() = prefs.getString(KEY_DJ_SOURCE, null) ?: DjSource.ALL
    set(v) = prefs.edit { putString(KEY_DJ_SOURCE, v) }

var Settings.djOrder: SongOrder.Lead
    get() = SongOrder.Lead.entries.firstOrNull { it.name == prefs.getString(KEY_DJ_ORDER, null) } ?: SongOrder.Lead.SMART
    set(v) = prefs.edit { putString(KEY_DJ_ORDER, v.name) }

var Settings.djStyle: MixStyle
    get() = MixStyle.entries.firstOrNull { it.name == prefs.getString(KEY_DJ_STYLE, null) } ?: MixStyle.SMOOTH
    set(v) = prefs.edit { putString(KEY_DJ_STYLE, v.name) }

/** When Auto DJ shows itself on the car's home, in the lyrics' place. */
enum class DjHome(val id: String) { NEAR("near"), ALWAYS("always"), OFF("off") }
const val KEY_DJ_HOME = "myplay_dj_home"

var Settings.djHome: DjHome
    get() = DjHome.entries.firstOrNull { it.id == prefs.getString(KEY_DJ_HOME, null) } ?: DjHome.NEAR
    set(v) = prefs.edit { putString(KEY_DJ_HOME, v.id) }

/** The folders picked on the phone. Change them with [addDjFolder] and [removeDjFolder] only. */
val Settings.djFolders: List<Uri>
    get() = prefs.getStringSet(KEY_DJ_FOLDERS, null).orEmpty().sorted().map(Uri::parse)

/** Keeps the right to read a folder just picked, and adds it. False when the phone does not allow that. */
fun Settings.addDjFolder(context: Context, tree: Uri): Boolean {
    val kept = runCatching { context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
    if (kept) prefs.edit { putStringSet(KEY_DJ_FOLDERS, prefs.getStringSet(KEY_DJ_FOLDERS, null).orEmpty() + tree.toString()) }
    return kept
}

/** Forgets a folder and gives back the right to read it. If it was being played from, all music is instead. */
fun Settings.removeDjFolder(context: Context, tree: Uri) {
    runCatching { context.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    prefs.edit { putStringSet(KEY_DJ_FOLDERS, prefs.getStringSet(KEY_DJ_FOLDERS, null).orEmpty() - tree.toString()) }
    if (djSource == DjSource.PICKED + tree) djSource = DjSource.ALL
}
